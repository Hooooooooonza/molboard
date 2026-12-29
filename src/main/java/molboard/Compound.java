package molboard;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.zip.GZIPInputStream;

/** What the public databases PubChem and ChEBI know about one compound. They are asked with an InChIKey, a fingerprint of the structure. */
final class Compound {
    /** One record of a database; rich is the number of kinds of data it has. */
    record Hit(long cid, String title, String iupac, String formula, String mass, String key, String smiles, long rich, String found) {
        /** The same record with the name that fits what was searched for. */
        Hit found(String name) {
            return new Hit(cid, title, iupac, formula, mass, key, smiles, rich, name);
        }
    }

    /** A statement with its source; the label says what it is about when the heading is not enough. */
    record Entry(String label, String text, String source, String url) {}

    record Fact(String heading, List<Entry> entries) {}

    enum Part {
        ABOUT("About", "Use and Manufacturing", "Food Additives and Ingredients", "Agrochemical Information"),
        SAFETY("Safety", "Safety and Hazards"),
        TOXICITY("Toxicity", "Toxicity"),
        PROPERTIES("Properties", "Chemical and Physical Properties"),
        MEDICINE("Effects and Medicine", "Drug and Medication Information", "Pharmacology and Biochemistry");

        final String title;
        final List<String> roots;

        Part(String title, String... roots) {
            this.title = title;
            this.roots = List.of(roots);
        }
    }

    final Hit hit;
    final List<String> cas = new ArrayList<>(), names = new ArrayList<>(), roles = new ArrayList<>(), hazards = new ArrayList<>();
    private final Set<String> same = new HashSet<>();
    /** Codes of the GHS symbols such as GHS07, with their meaning. */
    final Map<String, String> symbols = new TreeMap<>();
    /** Danger, Warning or nothing. */
    String signal = "", chebi = "";
    final Map<Part, List<Fact>> facts = new EnumMap<>(Part.class);
    /** Databases that did not answer. */
    final List<String> missing = new ArrayList<>();

    Compound(Hit hit) {
        this.hit = hit;
        for (Part p : Part.values()) facts.put(p, new ArrayList<>());
    }

    String pubchemPage() {
        return hit.cid > 0 ? "https://pubchem.ncbi.nlm.nih.gov/compound/" + hit.cid : null;
    }

    String chebiPage() {
        return chebi.isEmpty() ? null : "https://www.ebi.ac.uk/chebi/" + chebi;
    }

    // ---- questions -----------------------------------------------------------------------------

    /** Fetches a page; null when the database says there is no such thing. */
    interface Web {
        String get(String url) throws IOException, InterruptedException;
    }

    private static final String PUG = "https://pubchem.ncbi.nlm.nih.gov/rest/", CHEBI = "https://www.ebi.ac.uk/chebi/backend/api/public/",
            WANTED = "/property/Title,IUPACName,MolecularFormula,MolecularWeight,InChIKey,SMILES,AnnotationTypeCount/JSON";
    private static final Pattern KEY = Pattern.compile("[A-Z]{14}-[A-Z]{10}-[A-Z]");

    /** Records of exactly this structure, the main one first. */
    static List<Hit> exact(Web web, String key) throws IOException, InterruptedException {
        if (!KEY.matcher(key).matches()) throw new IllegalArgumentException(key);
        List<Hit> l = hits(web.get(PUG + "pug/compound/inchikey/" + key + WANTED));
        if (!l.isEmpty()) return l;
        Object c = chebi(web, key);
        return c == null ? List.of() : List.of(chebiHit(c));
    }

    /** Records with the same atoms and bonds: other stereoisomers, isotopes and charges. The best known ones, at most 40. */
    static List<Hit> forms(Web web, String key) throws IOException, InterruptedException {
        if (!KEY.matcher(key).matches()) throw new IllegalArgumentException(key);
        String s = web.get(PUG + "pug/compound/inchikey/" + key.substring(0, 14) + "/cids/JSON");
        if (s == null) return List.of();
        // Common compounds were registered first and have low numbers.
        String ids = Json.list(read(s), "IdentifierList", "CID").stream().filter(Long.class::isInstance).map(Long.class::cast)
                .filter(n -> n > 0).sorted().limit(40).map(String::valueOf).collect(Collectors.joining(","));
        return ids.isEmpty() ? List.of() : hits(web.get(PUG + "pug/compound/cid/" + ids + WANTED));
    }

    private static List<Hit> hits(String json) throws IOException {
        List<Hit> l = new ArrayList<>();
        if (json != null) for (Object o : Json.list(read(json), "PropertyTable", "Properties")) {
            String title = Json.text(o, "Title"), name = Json.text(o, "IUPACName");
            long cid = Json.number(o, "CID");
            if (cid > 0) l.add(new Hit(cid, !title.isEmpty() ? title : !name.isEmpty() ? name : "CID " + cid, name, Json.text(o, "MolecularFormula"),
                    Json.text(o, "MolecularWeight"), Json.text(o, "InChIKey"), Json.text(o, "SMILES"), Json.number(o, "AnnotationTypeCount"), ""));
        }
        // The same compound may have several records and only one of them the data.
        l.sort(Comparator.comparingLong(Hit::rich).reversed().thenComparingLong(Hit::cid));
        return l;
    }

    private static Hit chebiHit(Object c) {
        return new Hit(0, clean(Json.text(c, "name")), "", Json.text(c, "formula"), Json.text(c, "mass"), Json.text(c, "inchikey"), Json.text(c, "smiles"), 0, "");
    }

    // ---- by name -------------------------------------------------------------------------------

    private static final int MANY = 15;

    /** Compounds whose names are the closest to the given one, which may be a trade name, a CAS number, in another language or misspelt. */
    static List<Hit> named(Web web, String name) throws IOException, InterruptedException {
        String q = name.strip(), flat = flat(q);
        if (q.isEmpty() || q.length() > 300) return List.of();
        if (KEY.matcher(q).matches()) return exact(web, q);
        var direct = ask(() -> web.get(PUG + "pug/compound/name" + WANTED + "?name=" + url(q)));
        var plain = ask(() -> flat.equals(q) ? null : web.get(PUG + "pug/compound/name" + WANTED + "?name=" + url(flat)));
        var similar = ask(() -> web.get(PUG + "autocomplete/compound/" + url(flat.replace('/', ' ')) + "/JSON?limit=5"));
        var chebi = ask(() -> web.get(CHEBI + "es_search/?term=" + url(q) + "&page=1&size=8"));
        Map<String, Hit> found = new LinkedHashMap<>();
        Set<String> sure = new HashSet<>(), keys = new LinkedHashSet<>();
        Map<String, Hit> spare = new LinkedHashMap<>();
        // Systematic names are understood without any database.
        try {
            keys.add(Chem.inchi(Chem.toCdk(Chem.fromName(q))).getInchiKey());
            sure.addAll(keys);
        } catch (Exception | LinkageError e) {
            // not a systematic name
        }
        int failed = 0;
        IOException last = null;
        for (int k = 0; k < 4; k++)
            try {
                String s = (k == 0 ? direct : k == 1 ? plain : k == 2 ? similar : chebi).join();
                if (s == null) continue;
                if (k < 2) for (Hit h : hits(s)) {
                    found.putIfAbsent(h.key, h);
                    sure.add(h.key);
                }
                else if (k == 2) lookUp(web, terms(s).filter(t -> !t.equalsIgnoreCase(q) && !t.equalsIgnoreCase(flat)).toList(), found);
                else for (Object o : Json.list(read(s), "results")) {
                    Hit h = chebiHit(Json.at(o, "_source"));
                    // Classes of compounds and proteins have no structure of their own.
                    if (KEY.matcher(h.key).matches() && !h.smiles.contains("*")) spare.putIfAbsent(h.key, h);
                }
            } catch (CompletionException | IOException e) {
                if (e.getCause() instanceof InterruptedException x) throw x;
                failed++;
                last = e instanceof IOException x ? x : e.getCause() instanceof IOException x ? x : new IOException(e.getCause());
            }
        if (sure.isEmpty())
            try {
                misspelt(web, flat, found);
            } catch (IOException e) {
                failed++;
                last = e;
            }
        keys.addAll(spare.keySet());
        // Names often lead to a poor record of a compound that also has a rich one.
        for (String k : found.keySet()) if (KEY.matcher(k).matches()) keys.add(k);
        if (!keys.isEmpty())
            try {
                Map<String, Hit> best = new HashMap<>();
                for (Hit h : hits(web.get(PUG + "pug/compound/inchikey/" + String.join(",", keys) + WANTED))) best.putIfAbsent(h.key, h);
                found.putAll(best);
            } catch (IOException e) {
                failed++;
                last = e;
            }
        spare.forEach(found::putIfAbsent);
        if (found.isEmpty() && failed > 0) throw last;
        return rank(web, q, List.copyOf(found.values()), sure);
    }

    private static java.util.stream.Stream<String> terms(String json) throws IOException {
        return json == null ? java.util.stream.Stream.empty() : Json.list(read(json), "dictionary_terms", "compound").stream().map(String::valueOf);
    }

    /** Adds the compounds with the given names. */
    private static void lookUp(Web web, List<String> names, Map<String, Hit> to) throws IOException, InterruptedException {
        List<CompletableFuture<String>> all = names.stream().map(t -> ask(() -> web.get(PUG + "pug/compound/name" + WANTED + "?name=" + url(t)))).toList();
        for (var a : all)
            try {
                hits(a.join()).stream().limit(2).forEach(h -> to.putIfAbsent(h.key, h));
            } catch (CompletionException e) {
                if (e.getCause() instanceof InterruptedException x) throw x;
                throw e.getCause() instanceof IOException x ? x : new IOException(e.getCause());
            }
    }

    /** Names that begin like the unknown one and differ from it in a few letters. */
    private static void misspelt(Web web, String q, Map<String, Hit> to) throws IOException, InterruptedException {
        String want = bare(q);
        if (want.length() < 4) return;
        Map<String, Double> close = new HashMap<>();
        for (int n : new TreeSet<>(List.of(Math.max(3, q.length() / 2), Math.max(3, q.length() * 3 / 4))))
            terms(web.get(PUG + "autocomplete/compound/" + url(q.substring(0, n).strip().replace('/', ' ')) + "/JSON?limit=60")).forEach(t -> {
                // "Ibuprofen sodium" also says that there is ibuprofen.
                List<String> l = new ArrayList<>(List.of(t.split("[^\\p{L}\\p{N}]+")));
                l.add(t);
                for (String w : l) {
                    double d = off(want, bare(w));
                    if (d < 0.34) close.putIfAbsent(w.toLowerCase(Locale.ROOT), d);
                }
            });
        lookUp(web, close.entrySet().stream().sorted(Map.Entry.<String, Double>comparingByValue().thenComparing(Map.Entry.comparingByKey())).limit(4).map(Map.Entry::getKey).toList(), to);
    }

    /** Orders the candidates by the name of each that is the closest to the question. */
    private static List<Hit> rank(Web web, String q, List<Hit> all, Set<String> sure) throws InterruptedException {
        Map<Long, List<String>> names = new HashMap<>();
        String ids = all.stream().filter(h -> h.cid > 0).map(h -> String.valueOf(h.cid)).collect(Collectors.joining(","));
        if (!ids.isEmpty())
            try {
                String s = web.get(PUG + "pug/compound/cid/" + ids + "/synonyms/JSON");
                if (s != null) for (Object o : Json.list(read(s), "InformationList", "Information"))
                    names.put(Json.number(o, "CID"), Json.list(o, "Synonym").stream().map(String::valueOf).toList());
            } catch (IOException e) {
                // the titles have to do
            }
        record Ranked(Hit hit, double off) {}
        List<Ranked> l = new ArrayList<>();
        String want = bare(q);
        for (Hit h : all) {
            double best = 2;
            String as = "";
            List<String> of = new ArrayList<>(List.of(h.title, h.iupac));
            of.addAll(names.getOrDefault(h.cid, List.of()));
            for (String n : of) {
                // The main name counts more than one of many others.
                double d = off(want, bare(n)) + (n.equals(h.title) ? 0 : 0.02);
                if (d < best) {
                    best = d;
                    as = n;
                }
            }
            if (sure.contains(h.key)) best = Math.min(best, 0.03);
            l.add(new Ranked(h.found(best < 0.6 && !as.equalsIgnoreCase(h.title) ? as : ""), best));
        }
        l.sort(Comparator.comparingDouble(Ranked::off).thenComparingLong(x -> -x.hit.rich).thenComparingLong(x -> x.hit.cid == 0 ? Long.MAX_VALUE : x.hit.cid));
        double first = l.isEmpty() ? 0 : l.get(0).off;
        // Far-fetched ones only when there is nothing better.
        return l.stream().filter(x -> x.off <= Math.max(0.6, first + 0.1)).limit(MANY).map(Ranked::hit).toList();
    }

    /** 0 for the same words, about 1 for unrelated ones. */
    static double off(String a, String b) {
        if (a.equals(b)) return 0;
        if (a.isEmpty() || b.isEmpty()) return 1;
        int longer = Math.max(a.length(), b.length()), shorter = Math.min(a.length(), b.length());
        double part = b.contains(a) && a.length() > 3 ? 0.25 + 0.5 * (1 - (double) a.length() / b.length()) : 1;
        if ((longer - shorter) / (double) longer >= part) return part;
        int[] row = new int[b.length() + 1];
        for (int j = 0; j < row.length; j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int corner = row[0];
            row[0] = i;
            for (int j = 1; j < row.length; j++) {
                int up = row[j];
                row[j] = Math.min(Math.min(up, row[j - 1]) + 1, corner + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                corner = up;
            }
        }
        return Math.min(part, row[b.length()] / (double) longer);
    }

    /** Without accents: databases keep "kyselina octova". */
    static String flat(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    }

    private static String bare(String s) {
        return flat(s).toLowerCase(Locale.ROOT).replaceAll("\\[[a-z:]+]$", "").replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private static String url(String s) {
        return java.net.URLEncoder.encode(s, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static Object chebi(Web web, String key) throws IOException, InterruptedException {
        String s = web.get(CHEBI + "es_search/?term=" + key + "&page=1&size=5");
        if (s != null) for (Object o : Json.list(read(s), "results")) if (key.equals(Json.text(o, "_source", "inchikey"))) return Json.at(o, "_source");
        return null;
    }

    private static Object read(String json) throws IOException {
        try {
            return Json.parse(json);
        } catch (IllegalArgumentException e) {
            throw new IOException("The database sent an answer that cannot be read", e);
        }
    }

    /** Everything about a record. A database that does not answer is noted and the rest is shown. */
    static Compound load(Web web, Hit h) throws IOException, InterruptedException {
        Compound c = new Compound(h);
        var view = ask(() -> h.cid == 0 ? null : web.get(PUG + "pug_view/data/compound/" + h.cid + "/JSON"));
        var names = ask(() -> h.cid == 0 ? null : web.get(PUG + "pug/compound/cid/" + h.cid + "/synonyms/JSON"));
        var chebi = ask(() -> {
            Object o = h.key.isEmpty() ? null : chebi(web, h.key);
            String id = Json.text(o, "chebi_accession");
            return id.matches("CHEBI:\\d+") ? web.get(CHEBI + "compound/" + id + "/") : null;
        });
        int failed = 0;
        IOException last = null;
        for (int k = 0; k < 3; k++)
            try {
                String s = (k == 0 ? chebi : k == 1 ? view : names).join();
                if (s == null) continue;
                Object o = read(s);
                if (k == 0) c.addChebi(o);
                else if (k == 1) c.addRecord(o);
                else for (Object n : Json.list(o, "InformationList", "Information", 0, "Synonym")) c.addName(String.valueOf(n));
            } catch (CompletionException | IOException e) {
                if (e.getCause() instanceof InterruptedException x) throw x;
                failed++;
                last = e instanceof IOException x ? x : e.getCause() instanceof IOException x ? x : new IOException(e.getCause());
                c.missing.add(k == 0 ? "ChEBI" : k == 1 ? "PubChem" : "the list of names in PubChem");
            }
        if (failed == 3 || h.cid == 0 && failed > 0) throw last;
        c.finish();
        return c;
    }

    private interface Question {
        String ask() throws IOException, InterruptedException;
    }

    private static CompletableFuture<String> ask(Question q) {
        CompletableFuture<String> f = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                f.complete(q.ask());
            } catch (Throwable e) {
                f.completeExceptionally(e);
            }
        });
        return f;
    }

    // ---- answers -------------------------------------------------------------------------------

    private void addName(String n) {
        n = n.strip();
        if (!n.isEmpty() && same.add(n.toLowerCase(Locale.ROOT))) names.add(n);
    }

    private void addChebi(Object o) {
        chebi = Json.text(o, "chebi_accession");
        String d = clean(Json.text(o, "definition"));
        if (!d.isEmpty()) facts.get(Part.ABOUT).add(new Fact("Description", new ArrayList<>(List.of(new Entry("", d, "ChEBI", chebiPage())))));
        for (Object r : Json.list(o, "roles_classification")) {
            String n = Json.text(r, "name");
            if (!n.isEmpty() && !roles.contains(n)) roles.add(n);
        }
        if (Json.at(o, "names") instanceof Map<?, ?> m) {
            addName(clean(Json.text(o, "name")));
            for (Object l : m.values()) for (Object n : Json.list(l)) if (!"IUPAC NAME".equals(Json.text(n, "type")) && Json.text(n, "language_code").matches("en|")) addName(clean(Json.text(n, "name")));
        }
    }

    private static String clean(String s) {
        return s.replaceAll("</?[a-zA-Z][^<>]*>", "").strip();
    }

    /** Headings about the record rather than the compound, or tables that are elsewhere. */
    private static final Set<String> SKIP = Set.of("Compound Is Canonicalized", "Covalently-Bonded Unit Count", "Heavy Atom Count", "Isotope Atom Count", "Defined Atom Stereocenter Count",
            "Undefined Atom Stereocenter Count", "Defined Bond Stereocenter Count", "Undefined Bond Stereocenter Count", "Formal Charge", "Complexity", "Exact Mass", "Monoisotopic Mass",
            "SpringerMaterials Properties", "GHS Classification", "Collision Cross Section", "Kovats Retention Index", "U.S. Production", "U.S. Imports", "U.S. Exports", "FDA National Drug Code Directory",
            "EU Clinical Trials Register", "ClinicalTrials.gov", "NIPH Clinical Trials Search of Japan", "FDA Pharmacological Classification", "Drug Labels", "Consumption Patterns", "Chemical Classes", "FDA Orange Book");
    /** What people look for first, in this order. */
    private static final List<String> FIRST = List.of("Description", "Uses", "Use Classification",
            "Toxicity Data", "Human Toxicity Values", "Non-Human Toxicity Values", "Toxicity Summary", "Carcinogen Classification", "Evidence for Carcinogenicity", "Health Effects", "Signs and Symptoms", "Exposure Routes", "Target Organs", "Ecotoxicity Values",
            "Hazards Summary", "Hazard Classes and Categories", "NFPA Hazard Classification", "Health Hazards", "Fire Hazards", "First Aid", "First Aid Measures", "Personal Protective Equipment (PPE)", "Storage Conditions", "Safe Storage",
            "Hazardous Reactivities and Incompatibilities", "Reactivity Profile", "Air and Water Reactions", "Permissible Exposure Limit (PEL)", "Threshold Limit Values (TLV)", "Immediately Dangerous to Life or Health (IDLH)",
            "Physical Description", "Color/Form", "Odor", "Taste", "Melting Point", "Boiling Point", "Flash Point", "Density", "Solubility", "Dissociation Constants", "LogP", "Vapor Pressure", "Refractive Index", "Optical Rotation", "Decomposition",
            "Drug Indication", "Therapeutic Uses", "Mechanism of Action", "Pharmacodynamics", "Absorption, Distribution and Excretion", "Biological Half-Life", "Metabolism/Metabolites", "Drug Warnings");

    private void addRecord(Object o) {
        Map<Long, Object> sources = new HashMap<>();
        for (Object r : Json.list(o, "Record", "Reference")) sources.put(Json.number(r, "ReferenceNumber"), r);
        for (Object s : Json.list(o, "Record", "Section")) {
            String root = Json.text(s, "TOCHeading");
            if (root.equals("Primary Hazards")) symbols(s);
            else if (root.equals("Names and Identifiers")) walk(s, sources, (h, l) -> {
                if (h.equals("CAS")) for (Entry e : l) if (!cas.contains(e.text) && e.text.matches("\\d{2,7}-\\d\\d-\\d")) cas.add(e.text);
                if (h.equals("Record Description")) merge(Part.ABOUT, "Description", l);
            });
            if (root.equals("Safety and Hazards")) hazards(s);
            for (Part p : Part.values()) if (p.roots.contains(root)) walk(s, sources, (h, l) -> {
                if (!SKIP.contains(h)) merge(p, h, l);
            });
        }
    }

    private void merge(Part p, String heading, List<Entry> l) {
        if (l.isEmpty()) return;
        List<Fact> all = facts.get(p);
        Fact f = all.stream().filter(x -> x.heading.equals(heading)).findFirst().orElse(null);
        if (f == null) all.add(f = new Fact(heading, new ArrayList<>()));
        for (Entry e : l) {
            String same = plain(e.text);
            if (f.entries.stream().noneMatch(x -> plain(x.text).equals(same) && x.label.equals(e.label))) f.entries.add(e);
        }
    }

    /** ChEBI texts come again through PubChem with another beginning, so only the end is compared. */
    private static String plain(String s) {
        String t = s.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
        return t.length() > 200 ? t.substring(t.length() - 120) : t;
    }

    private static void walk(Object section, Map<Long, Object> sources, java.util.function.BiConsumer<String, List<Entry>> to) {
        String h = Json.text(section, "TOCHeading");
        List<Entry> l = new ArrayList<>();
        for (Object i : Json.list(section, "Information")) {
            String t = value(Json.at(i, "Value"));
            if (t.isEmpty()) continue;
            Object r = sources.get(Json.number(i, "ReferenceNumber"));
            String name = Json.text(i, "Name").strip(), url = Json.text(r, "URL");
            l.add(new Entry(name.equalsIgnoreCase(h) ? "" : name, t, Json.text(r, "SourceName"), url.matches("https?://.*") ? url : ""));
        }
        to.accept(h, l);
        for (Object s : Json.list(section, "Section")) walk(s, sources, to);
    }

    private static String value(Object v) {
        List<?> n = Json.list(v, "Number");
        String unit = Json.text(v, "Unit");
        if (!n.isEmpty()) return celsius(n.stream().map(String::valueOf).collect(Collectors.joining(", ")) + (unit.isEmpty() ? "" : " " + unit));
        return celsius(Json.list(v, "StringWithMarkup").stream().map(x -> Json.text(x, "String").strip()).filter(x -> !x.isEmpty()).collect(Collectors.joining("\n")));
    }

    private static final Pattern FAHRENHEIT = Pattern.compile("(?<![\\d.,])([-−]?\\d[\\d,]*(?:\\.\\d+)?)(?:( ?(?:-|–|to) ?)(\\d[\\d,]*(?:\\.\\d+)?))? ?°F");

    /** Adds degrees Celsius where only Fahrenheit are given. */
    static String celsius(String s) {
        if (!s.contains("°F") || s.contains("°C")) return s;
        return FAHRENHEIT.matcher(s).replaceAll(m -> Matcher.quoteReplacement(m.group() + " (" + degrees(m.group(1)) + (m.group(3) == null ? "" : m.group(2) + degrees(m.group(3))) + " °C)"));
    }

    private static long degrees(String f) {
        return Math.round((Double.parseDouble(f.replace(",", "").replace('−', '-')) - 32) / 1.8);
    }

    private void symbols(Object section) {
        for (Object i : Json.list(section, "Information"))
            for (Object s : Json.list(i, "Value", "StringWithMarkup"))
                for (Object m : Json.list(s, "Markup")) {
                    Matcher g = Pattern.compile("GHS0[1-9]").matcher(Json.text(m, "URL"));
                    if (g.find()) symbols.putIfAbsent(g.group(), Json.text(m, "Extra"));
                }
    }

    /** The first classification that has hazard statements; it comes from the European agency when there is one. */
    private void hazards(Object section) {
        if (Json.text(section, "TOCHeading").equals("GHS Classification")) {
            Map<Long, List<Object>> by = new LinkedHashMap<>();
            for (Object i : Json.list(section, "Information")) by.computeIfAbsent(Json.number(i, "ReferenceNumber"), k -> new ArrayList<>()).add(i);
            for (List<Object> l : by.values()) {
                for (Object i : l) {
                    if (Json.text(i, "Name").equals("GHS Hazard Statements"))
                        for (Object s : Json.list(i, "Value", "StringWithMarkup")) if (Json.text(s, "String").matches("(?s)(H|EUH)\\d{3}.*")) hazards.add(Json.text(s, "String").strip());
                    if (Json.text(i, "Name").equals("Signal")) signal = value(Json.at(i, "Value"));
                    if (Json.text(i, "Name").startsWith("Pictogram") && symbols.isEmpty()) symbols(Map.of("Information", List.of(i)));
                }
                if (!hazards.isEmpty()) return;
            }
            return;
        }
        for (Object s : Json.list(section, "Section")) hazards(s);
    }

    private void finish() {
        for (List<Fact> l : facts.values()) {
            l.sort(Comparator.comparingInt(f -> FIRST.contains(f.heading) ? FIRST.indexOf(f.heading) : FIRST.size()));
            // Values in Celsius are easier to compare.
            for (Fact f : l) if (f.heading.endsWith(" Point")) f.entries.sort(Comparator.comparing(e -> !e.text.contains("°C") || e.text.contains("°F")));
        }
        addName(hit.title);
        // The best known name leads the list.
        names.removeIf(n -> n.equalsIgnoreCase(hit.title));
        names.add(0, hit.title);
    }

    // ---- names ---------------------------------------------------------------------------------

    private static final Pattern CODE = Pattern.compile("\\d{2,7}-\\d\\d-\\d|[A-Z]{14}-[A-Z]{10}-[A-Z]|.*\\d{5}.*|[A-Z][A-Za-z.]*[ :_-]?\\d{3,}.*|(?=.*\\d)(?=.*[A-Z])[A-Z0-9]{6,}|(EINECS|EC|CCRIS|HSDB|NSC|UNII|DTXSID|DTXCID|CHEBI|CHEMBL|MFCD|BRN|RCRA|UN|FEMA|INS|AI3|WLN|RTECS|SMR|MLS|NCGC|BDBM|CAS)\\b.*\\d.*|InChI=.*");

    /** Numbers of catalogues that databases list among the names. */
    static boolean code(String name) {
        return CODE.matcher(name).matches();
    }

    // ---- internet ------------------------------------------------------------------------------

    /** PubChem allows five questions a second. */
    private static long free;

    private static void queue() throws InterruptedException {
        long wait;
        synchronized (Compound.class) {
            long now = System.nanoTime() / 1_000_000;
            wait = Math.max(0, free - now);
            free = now + wait + 220;
        }
        Thread.sleep(wait);
    }

    private static final class Net {
        // The servers of ChEBI drop HTTP/2 connections.
        static final HttpClient CLIENT = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build();
    }

    static final Web INTERNET = url -> {
        String site = url.contains("pubchem") ? "PubChem" : "ChEBI";
        for (int turn = 0; ; turn++) {
            if (site.equals("PubChem")) queue();
            HttpResponse<InputStream> a;
            try {
                a = Net.CLIENT.send(HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "MolBoard").header("Accept-Encoding", "gzip").timeout(Duration.ofSeconds(40)).build(),
                        HttpResponse.BodyHandlers.ofInputStream());
            } catch (java.net.http.HttpTimeoutException e) {
                throw new IOException(site + " did not answer in time. Try it again later.", e);
            } catch (IOException e) {
                throw new IOException(site + " cannot be reached. Check the internet connection.", e);
            }
            try (InputStream in = a.body()) {
                if (a.statusCode() == 404) return null;
                // Busy servers mostly answer a moment later.
                if ((a.statusCode() == 503 || a.statusCode() == 429) && turn < 2) {
                    Thread.sleep(1200 * (turn + 1));
                    continue;
                }
                if (a.statusCode() != 200) throw new IOException(site + " answered with error " + a.statusCode() + ". Try it again later.");
                boolean zip = a.headers().firstValue("Content-Encoding").orElse("").equalsIgnoreCase("gzip");
                try (InputStream plain = zip ? new GZIPInputStream(in) : in) {
                    byte[] b = plain.readNBytes(60_000_000);
                    if (plain.read() >= 0) throw new IOException("The answer of " + site + " is too long");
                    return new String(b, StandardCharsets.UTF_8);
                }
            }
        }
    };
}
