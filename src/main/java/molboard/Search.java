package molboard;

import org.openscience.cdk.aromaticity.Aromaticity;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.interfaces.*;
import org.openscience.cdk.isomorphism.DfPattern;
import org.openscience.cdk.isomorphism.matchers.*;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/** Structure search in files on disk, with query atoms and query bonds. */
final class Search {
    /** Query bonds: key stored in documents, short mark, description. */
    static final Map<String, String[]> BONDS = new LinkedHashMap<>();
    /** Query atoms usable as labels. */
    static final Map<String, String> ATOMS = new LinkedHashMap<>();

    static {
        BONDS.put("any", new String[]{"any", "Any bond"});
        BONDS.put("single-double", new String[]{"S/D", "Single or double"});
        BONDS.put("single-aromatic", new String[]{"S/A", "Single or aromatic"});
        BONDS.put("double-aromatic", new String[]{"D/A", "Double or aromatic"});
        BONDS.put("aromatic", new String[]{"Ar", "Aromatic"});
        BONDS.put("ring", new String[]{"Rn", "Any bond in a ring"});
        BONDS.put("chain", new String[]{"Ch", "Any bond outside rings"});
        ATOMS.put("A", "Any atom except hydrogen");
        ATOMS.put("Q", "Any atom except carbon and hydrogen");
        ATOMS.put("X", "Halogen");
        ATOMS.put("M", "Metal");
        ATOMS.put("[N,O]", "One of the listed elements");
        ATOMS.put("![C,H]", "None of the listed elements");
    }

    static String mark(String query) {
        String[] s = BONDS.get(query);
        return s == null ? "?" : s[0];
    }

    static boolean isQuery(String s) {
        return ATOMS.containsKey(s) || s.matches("!?\\[[A-Z][a-z]?(,[A-Z][a-z]?)*]");
    }

    // ---- query ---------------------------------------------------------------------------------

    private static Expr elements(Collection<String> l) throws IOException {
        Expr e = null;
        for (String s : l) {
            Elements.Info i = Elements.ALL.get(s);
            if (i == null) throw new IOException("Unknown element \"" + s + "\" in the query");
            Expr x = new Expr(Expr.Type.ELEMENT, i.z());
            e = e == null ? x : e.or(x);
        }
        return e;
    }

    private static Expr atom(Atom a) throws IOException {
        if (a.label) {
            if (a.sym.matches("!?\\[.*]")) {
                Expr e = elements(List.of(a.sym.replaceAll("[!\\[\\]]", "").split(",")));
                return a.sym.startsWith("!") ? e.negate() : e;
            }
            return switch (a.sym) {
                case "A" -> elements(List.of("H")).negate();
                case "Q" -> elements(List.of("C", "H")).negate();
                case "X" -> elements(List.of("F", "Cl", "Br", "I", "At"));
                case "M" -> elements(Elements.ALL.values().stream().filter(i -> i.family().equals("metal")).map(Elements.Info::sym).toList());
                default -> new Expr(Expr.Type.TRUE); // R groups
            };
        }
        Expr e = elements(List.of(a.sym.equals("D") || a.sym.equals("T") ? "H" : a.sym));
        int q = Elements.charge(a), iso = a.sym.equals("D") ? 2 : a.sym.equals("T") ? 3 : a.isotope;
        if (q != 0) e = e.and(new Expr(Expr.Type.FORMAL_CHARGE, q));
        if (iso > 0) e = e.and(new Expr(Expr.Type.ISOTOPE, iso));
        return e;
    }

    private static Expr plain(int order) {
        return new Expr(Expr.Type.IS_ALIPHATIC).and(new Expr(Expr.Type.ORDER, order));
    }

    private static Expr bond(Bond b, IBond c) {
        // Expr changes itself when combined, so every one is built anew.
        Expr aromatic = new Expr(Expr.Type.IS_AROMATIC), single = plain(1), dbl = plain(2);
        return switch (b.query) {
            case "any" -> new Expr(Expr.Type.TRUE);
            case "single-double" -> single.or(dbl);
            case "single-aromatic" -> single.or(aromatic);
            case "double-aromatic" -> dbl.or(aromatic);
            case "aromatic" -> aromatic;
            case "ring" -> new Expr(Expr.Type.IS_IN_RING);
            case "chain" -> new Expr(Expr.Type.IS_IN_CHAIN);
            default -> c.isAromatic() || b.style == Bond.Style.DELOC ? aromatic : plain(b.order);
        };
    }

    private final DfPattern pattern;
    private final boolean exact;
    private final int atoms, bonds;
    private final Map<Integer, Integer> hydrogens = new HashMap<>();

    /** The drawn structure as a query. In an exact search the whole molecule must match, hydrogens included. */
    Search(Page drawing, boolean exact) throws Exception {
        List<Atom> sel = drawing.selectedAtoms();
        Page p = Chem.isolate(drawing, sel.isEmpty() ? drawing.atoms : sel, false);
        Ops.removeHydrogens(p, p.atoms);
        if (p.atoms.isEmpty()) throw new IOException("Draw the structure to search for first.");
        IAtomContainer c = Chem.toCdk(p);
        prepare(c);
        IAtomContainer q = new QueryAtomContainer(c.getBuilder());
        List<IAtom> l = new ArrayList<>();
        for (Atom a : p.atoms) {
            IAtom x = new QueryAtom(atom(a));
            q.addAtom(x);
            l.add(q.getAtom(q.getAtomCount() - 1));
            if (exact && !a.label) hydrogens.put(l.size() - 1, Elements.hydrogens(a));
        }
        for (int i = 0; i < p.bonds.size(); i++) {
            Bond b = p.bonds.get(i);
            q.addBond(new QueryBond(l.get(p.atoms.indexOf(b.a)), l.get(p.atoms.indexOf(b.b)), bond(b, c.getBond(i))));
        }
        this.exact = exact;
        atoms = p.atoms.size();
        bonds = p.bonds.size();
        pattern = DfPattern.findSubstructure(q);
    }

    private static void prepare(IAtomContainer m) throws org.openscience.cdk.exception.CDKException {
        Cycles.markRingAtomsAndBonds(m);
        org.openscience.cdk.tools.manipulator.AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(m);
        new Aromaticity(org.openscience.cdk.aromaticity.ElectronDonation.daylight(), Cycles.or(Cycles.all(), Cycles.relevant())).apply(m);
    }

    /** Does one of the molecules on the page contain the query? */
    boolean matches(Page p) {
        for (List<Atom> c : exact ? p.components(p.atoms) : List.of(p.atoms)) {
            try {
                Page q = Chem.isolate(p, c, true);
                Ops.removeHydrogens(q, q.atoms);
                if (q.atoms.size() < atoms || exact && (q.atoms.size() != atoms || q.bonds.size() != bonds)) continue;
                IAtomContainer m = Chem.toCdk(q);
                prepare(m);
                for (int[] hit : pattern.matchAll(m)) {
                    boolean ok = true;
                    for (var h : hydrogens.entrySet()) ok &= m.getAtom(hit[h.getKey()]).getImplicitHydrogenCount().equals(h.getValue());
                    if (ok) return true;
                }
            } catch (org.openscience.cdk.exception.CDKException | RuntimeException e) {
                // a structure CDK cannot interpret does not match
            }
        }
        return false;
    }

    // ---- files ---------------------------------------------------------------------------------

    static final Set<String> TYPES = Set.of("mbd", "mol", "sdf", "sd", "smi", "smiles", "inchi");

    /** @param page number of the page, or of the record in files with many structures, from 1 */
    record Hit(File file, int page, Page content) {}

    record Summary(int files, List<String> unreadable) {}

    /** Walks a folder and reports every matching page or record. */
    Summary run(Path folder, boolean deep, BooleanSupplier stop, Consumer<Hit> found, Consumer<Path> progress) throws IOException {
        int[] n = {0};
        List<String> bad = new ArrayList<>();
        Files.walkFileTree(folder, Set.of(), deep ? 40 : 1, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path d, BasicFileAttributes a) {
                return !d.equals(folder) && d.getFileName().toString().startsWith(".") ? FileVisitResult.SKIP_SUBTREE : FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path f, BasicFileAttributes a) {
                if (stop.getAsBoolean()) return FileVisitResult.TERMINATE;
                if (!a.isRegularFile() || !TYPES.contains(FileIO.extension(f.toFile()))) return FileVisitResult.CONTINUE;
                progress.accept(f);
                n[0]++;
                try {
                    if (a.size() > 200_000_000) throw new IOException("larger than 200 MB");
                    file(f, stop, found);
                } catch (Exception e) {
                    bad.add(f.getFileName() + ": " + e.getMessage());
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFileFailed(Path f, IOException e) {
                bad.add(f.getFileName() + ": cannot be read");
                return FileVisitResult.CONTINUE;
            }
        });
        return new Summary(n[0], bad);
    }

    private void file(Path f, BooleanSupplier stop, Consumer<Hit> found) throws Exception {
        String ext = FileIO.extension(f.toFile());
        List<Page> pages;
        if (ext.equals("mbd")) pages = FileIO.fromBytes(Files.readAllBytes(f)).pages;
        else {
            String s = Files.readString(f, java.nio.charset.StandardCharsets.ISO_8859_1);
            pages = new ArrayList<>();
            String[] records = ext.startsWith("sd") ? s.split("(?m)^\\$\\$\\$\\$.*\\R?") : ext.equals("mol") ? new String[]{s} : s.split("\\R");
            for (int i = 0; i < records.length && !stop.getAsBoolean(); i++) {
                if (records[i].isBlank()) continue;
                Page p;
                try {
                    p = FileIO.parseText(records[i]);
                } catch (Exception e) {
                    if (records.length == 1) throw e;
                    continue;
                }
                if (matches(p)) found.accept(new Hit(f.toFile(), i + 1, p));
            }
            return;
        }
        for (int i = 0; i < pages.size(); i++) if (matches(pages.get(i))) found.accept(new Hit(f.toFile(), i + 1, pages.get(i)));
    }
}
