package molboard;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** The databases are played by a map of answers, so nothing here needs the internet. */
class CompoundTest {
    private static final String ASPIRIN = "BSYNRYMUTXBXSQ-UHFFFAOYSA-N";
    private final Map<String, String> answers = new LinkedHashMap<>();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final Compound.Web web = url -> {
        asked.add(url);
        for (var e : answers.entrySet()) if (url.contains(e.getKey())) {
            if (e.getValue().equals("down")) throw new IOException("down");
            return e.getValue();
        }
        return null;
    };

    private static String row(int cid, String title, String key, String smiles) {
        return "{\"CID\":" + cid + ",\"Title\":\"" + title + "\",\"IUPACName\":\"name " + cid + "\",\"MolecularFormula\":\"C9H8O4\",\"MolecularWeight\":\"180.16\",\"InChIKey\":\"" + key + "\",\"SMILES\":\"" + smiles + "\"}";
    }

    private static String table(String... rows) {
        return "{\"PropertyTable\":{\"Properties\":[" + String.join(",", rows) + "]}}";
    }

    private static String info(int ref, String name, String text) {
        return "{\"ReferenceNumber\":" + ref + (name.isEmpty() ? "" : ",\"Name\":\"" + name + "\"") + ",\"Value\":{\"StringWithMarkup\":[{\"String\":\"" + text + "\"}]}}";
    }

    @Test
    void json() {
        Object o = Json.parse(" {\"a\": [1, -2.5e1, true, null, \"x\\n\\u00b0\\\"\\/\"], \"b\": {}} ");
        assertEquals(1L, Json.at(o, "a", 0));
        assertEquals(-25.0, Json.at(o, "a", 1));
        assertEquals("x\n°\"/", Json.text(o, "a", 4));
        assertEquals("", Json.text(o, "a", 3));
        assertNull(Json.at(o, "a", 9, "z"));
        for (String s : new String[]{"", "{", "[1,]", "{\"a\" 1}", "\"abc", "[1] 2", "nul", "\"\\u12\"", "[1 2]", "[".repeat(5000)})
            assertThrows(IllegalArgumentException.class, () -> Json.parse(s), s.length() > 20 ? "deep" : s);
    }

    @Test
    void everythingAboutACompound() throws Exception {
        answers.put("inchikey/" + ASPIRIN, table(row(99, "Other", ASPIRIN, "C"), row(2244, "Aspirin", ASPIRIN, "CC(=O)Oc1ccccc1C(=O)O").replace("}", ",\"AnnotationTypeCount\":16}")));
        answers.put("/synonyms/", "{\"InformationList\":{\"Information\":[{\"CID\":2244,\"Synonym\":[\"aspirin\",\"ACETYLSALICYLIC ACID\",\"50-78-2\",\"Acetylsalicylic acid\",\"NSC-27223\"]}]}}");
        answers.put("pug_view", "{\"Record\":{\"Section\":["
                + "{\"TOCHeading\":\"Primary Hazards\",\"Information\":[{\"ReferenceNumber\":1,\"Value\":{\"StringWithMarkup\":[{\"String\":\" \",\"Markup\":[{\"URL\":\"https://x/GHS07.svg\",\"Type\":\"Icon\",\"Extra\":\"Irritant\"}]}]}}]},"
                + "{\"TOCHeading\":\"Names and Identifiers\",\"Section\":[{\"TOCHeading\":\"CAS\",\"Information\":[" + info(1, "", "50-78-2") + "," + info(2, "", "50-78-2") + "]}]},"
                + "{\"TOCHeading\":\"Chemical and Physical Properties\",\"Section\":[{\"TOCHeading\":\"Melting Point\",\"Information\":[" + info(1, "", "275 °F (NTP, 1992)") + "," + info(2, "", "135 °C") + "," + info(1, "", "135 °c") + "]},"
                + "{\"TOCHeading\":\"XLogP3\",\"Information\":[{\"ReferenceNumber\":2,\"Value\":{\"Number\":[1.2]}}]},{\"TOCHeading\":\"Complexity\",\"Information\":[" + info(1, "", "212") + "]}]},"
                + "{\"TOCHeading\":\"Safety and Hazards\",\"Section\":[{\"TOCHeading\":\"GHS Classification\",\"Information\":[" + info(1, "Signal", "Warning") + "," + info(1, "GHS Hazard Statements", "H302 (95.6%): Harmful if swallowed") + ","
                + info(2, "Signal", "Danger") + "," + info(2, "GHS Hazard Statements", "H301: Toxic if swallowed") + "]}]},"
                + "{\"TOCHeading\":\"Toxicity\",\"Section\":[{\"TOCHeading\":\"Exposure Routes\",\"Information\":[" + info(1, "", "Skin") + "]},{\"TOCHeading\":\"Toxicity Data\",\"Information\":[" + info(1, "", "LD50: 200 mg/kg (Oral, Rat)") + ",{\"ReferenceNumber\":1,\"Value\":{\"ExternalTableName\":\"x\"}}]}]}],"
                + "\"Reference\":[{\"ReferenceNumber\":1,\"SourceName\":\"One\",\"URL\":\"https://one.org\"},{\"ReferenceNumber\":2,\"SourceName\":\"Two\",\"URL\":\"javascript:x\"}]}}");
        answers.put("es_search", "{\"results\":[{\"_source\":{\"chebi_accession\":\"CHEBI:15365\",\"name\":\"acetylsalicylic acid\",\"inchikey\":\"" + ASPIRIN + "\"}}]}");
        answers.put("compound/CHEBI:15365", "{\"chebi_accession\":\"CHEBI:15365\",\"name\":\"<em>acetylsalicylic</em> acid\",\"definition\":\"A drug.\",\"names\":{\"INN\":[{\"name\":\"acide\",\"type\":\"INN\",\"language_code\":\"fr\"}]},\"roles_classification\":[{\"name\":\"analgesic\"}]}");
        List<Compound.Hit> l = Compound.exact(web, ASPIRIN);
        assertEquals("Aspirin", l.get(0).title());
        Compound c = Compound.load(web, l.get(0));
        assertEquals(List.of("Aspirin", "acetylsalicylic acid", "50-78-2", "NSC-27223"), c.names);
        assertEquals(List.of("50-78-2"), c.cas);
        assertEquals(Map.of("GHS07", "Irritant"), c.symbols);
        assertEquals("Warning", c.signal);
        assertEquals(List.of("H302 (95.6%): Harmful if swallowed"), c.hazards);
        assertEquals(List.of("analgesic"), c.roles);
        List<Compound.Fact> p = c.facts.get(Compound.Part.PROPERTIES);
        assertEquals(List.of("Melting Point", "XLogP3"), p.stream().map(Compound.Fact::heading).toList());
        assertEquals(List.of("135 °C", "275 °F (135 °C) (NTP, 1992)"), p.get(0).entries().stream().map(Compound.Entry::text).toList());
        assertEquals("1.2", p.get(1).entries().get(0).text());
        assertEquals("", p.get(1).entries().get(0).url());
        List<Compound.Fact> t = c.facts.get(Compound.Part.TOXICITY);
        assertEquals("Toxicity Data", t.get(0).heading());
        assertEquals(1, t.get(0).entries().size());
        assertEquals("https://www.ebi.ac.uk/chebi/CHEBI:15365", c.chebiPage());
        assertTrue(c.missing.isEmpty());
        // Only the fingerprint of the structure goes out.
        assertTrue(asked.stream().noneMatch(u -> u.contains("CC(") || u.contains("InChI=")));

        // The rest is shown when one database is down, and nothing is an error.
        answers.put("es_search", "down");
        c = Compound.load(web, l.get(0));
        assertEquals(List.of("ChEBI"), c.missing);
        assertEquals("Aspirin", c.names.get(0));
        answers.replaceAll((k, v) -> "down");
        assertThrows(IOException.class, () -> Compound.load(web, l.get(0)));
    }

    @Test
    void unknownCompoundAndItsOtherForms() throws Exception {
        assertTrue(Compound.exact(web, ASPIRIN).isEmpty());
        assertTrue(Compound.forms(web, ASPIRIN).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> Compound.exact(web, "x/../y"));
        answers.put("inchikey/BSYNRYMUTXBXSQ/cids", "{\"IdentifierList\":{\"CID\":[900,5,70]}}");
        answers.put("cid/5,70,900/", table(row(900, "c", "k", "C"), row(5, "a", "k", "C")));
        assertEquals(List.of("a", "c"), Compound.forms(web, ASPIRIN).stream().map(Compound.Hit::title).toList());
        answers.put("es_search", "{\"results\":[{\"_source\":{\"chebi_accession\":\"CHEBI:1\",\"name\":\"rare\",\"inchikey\":\"" + ASPIRIN + "\",\"smiles\":\"CC\"}}]}");
        Compound.Hit h = Compound.exact(web, ASPIRIN).get(0);
        assertEquals("rare", h.title());
        assertNull(new Compound(h).pubchemPage());
        answers.put("inchikey/" + ASPIRIN, "<html>");
        assertThrows(IOException.class, () -> Compound.exact(web, ASPIRIN));
    }

    @Test
    void compoundsByName() throws Exception {
        // A misspelt name: PubChem has nothing, ChEBI offers two and the names decide.
        String other = "AAAAAAAAAAAAAA-UHFFFAOYSA-N";
        answers.put("es_search", "{\"results\":[{\"_source\":{\"name\":\"fenyramidol\",\"inchikey\":\"" + other + "\",\"smiles\":\"CC\"}},{\"_source\":{\"name\":\"acetylsalicylic acid\",\"inchikey\":\"" + ASPIRIN + "\",\"smiles\":\"CC\"}},"
                + "{\"_source\":{\"name\":\"a class\",\"inchikey\":\"\",\"smiles\":\"*C\"}}]}");
        answers.put("pug/compound/inchikey/", table(row(7, "Fenyramidol", other, "CC"), row(2244, "Acetylsalicylic acid", ASPIRIN, "CC")));
        answers.put("synonyms", "{\"InformationList\":{\"Information\":[{\"CID\":2244,\"Synonym\":[\"Aspirin\",\"x\"]},{\"CID\":7,\"Synonym\":[\"cabral\"]}]}}");
        List<Compound.Hit> l = Compound.named(web, "asprin");
        assertEquals(2244, l.get(0).cid());
        assertEquals("Aspirin", l.get(0).found());

        // Suggestions for the beginning of the name help too.
        answers.clear();
        answers.put("autocomplete/compound/asp/", "{\"dictionary_terms\":{\"compound\":[\"aspartame\",\"aspirin\"]}}");
        answers.put("name=aspirin", table(row(2244, "Aspirin", ASPIRIN, "CC")));
        assertEquals(List.of("Aspirin"), Compound.named(web, "asprin").stream().map(Compound.Hit::title).toList());
        assertTrue(asked.stream().noneMatch(u -> u.contains("aspartame")));

        // A Czech name is found without its accents.
        answers.clear();
        answers.put("name=kyselina%20octova", table(row(176, "Acetic Acid", "QTBSBXVTEAMEQO-UHFFFAOYSA-N", "CC(=O)O")));
        l = Compound.named(web, " kyselina octová ");
        assertEquals("Acetic Acid", l.get(0).title());
        assertTrue(Compound.named(web, "").isEmpty());
        assertTrue(Compound.named(web, "qqqq").isEmpty());

        // The rich record is taken, and the main name goes before the same synonym of something else.
        String salt = "VMHLLURERBWHNL-UHFFFAOYSA-M";
        answers.clear();
        answers.put("name=sodium%20acetate", table(row(31, "Sodium acetate", salt, "CC"), row(99, "Trihydrate", other, "CC").replace("}", ",\"AnnotationTypeCount\":90}")));
        answers.put("pug/compound/inchikey/", table(row(31, "Sodium acetate", salt, "CC"), row(517, "Sodium Acetate", salt, "CC").replace("}", ",\"AnnotationTypeCount\":16}")));
        answers.put("synonyms", "{\"InformationList\":{\"Information\":[{\"CID\":99,\"Synonym\":[\"sodium acetate\"]}]}}");
        assertEquals(List.of(517L, 99L), Compound.named(web, "sodium acetate").stream().map(Compound.Hit::cid).toList());

        // A systematic name leads to its structure.
        answers.clear();
        answers.put("ZXEKIIBDNHEJCQ-UHFFFAOYSA-N", table(row(6560, "Isobutanol", "ZXEKIIBDNHEJCQ-UHFFFAOYSA-N", "CC(C)CO")));
        assertEquals(6560, Compound.named(web, "2-methylpropan-1-ol").get(0).cid());
        answers.replaceAll((k, v) -> "down");
        answers.put("name=", "down");
        assertThrows(IOException.class, () -> Compound.named(web, "zzz"));
    }

    @Test
    void namesAndUnits() {
        for (String s : new String[]{"50-78-2", "NSC-27223", "DTXSID5020108", "CHEBI:15365", "MFCD00002430", "R16CO5Y76E", "EINECS 200-064-1", ASPIRIN, "SMR000059138"}) assertTrue(Compound.code(s), s);
        for (String s : new String[]{"Aspirin", "2-Acetoxybenzoic acid", "Vitamin B12", "TNT", "Acetic acid", "Polopiryna", "1,2-Dichloroethane"}) assertFalse(Compound.code(s), s);
        assertEquals("less than 1 mg/mL at 73 °F (23 °C)", Compound.celsius("less than 1 mg/mL at 73 °F"));
        assertEquals("284 to 293 °F (140 to 145 °C)", Compound.celsius("284 to 293 °F"));
        assertEquals("-13 °F (-25 °C)", Compound.celsius("-13 °F"));
        assertEquals("212 °F = 100 °C", Compound.celsius("212 °F = 100 °C"));
        assertEquals(0, Compound.off("aspirin", "aspirin"));
        assertTrue(Compound.off("asprin", "aspirin") < Compound.off("asprin", "evasprin"));
        assertTrue(Compound.off("aspirin", "aspirincalcium") < 0.6);
        assertEquals("a &amp; &lt;b&gt;", CompoundWindow.escape("a & <b>"));
    }
}
