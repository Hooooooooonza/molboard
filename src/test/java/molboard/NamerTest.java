package molboard;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.awt.geom.AffineTransform;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class NamerTest {
    @Test
    void namesDescribeTheDrawing() throws Exception {
        Assumptions.assumeTrue(Namer.locate() != null);
        Page p = new Page();
        List<String> smiles = List.of("CC(=O)Oc1ccccc1C(=O)O", "C[C@H](N)C(=O)O", "C[C@@H](N)C(=O)O", "C/C=C\\C", "Cn1cnc2c1c(=O)n(C)c(=O)n2C",
                Library.ALL.get("Natural & drugs").get("Cholesterol"), "[Na+]", "[Cl-]");
        for (int i = 0; i < smiles.size(); i++) {
            Page q = Chem.fromSmiles(smiles.get(i));
            q.transform(AffineTransform.getTranslateInstance(60 * i, 50), false);
            p.append(q, false);
        }
        var r = Namer.name(p, p.atoms, Namer.locate());
        assertEquals(7, r.size());
        assertEquals("2-(acetyloxy)benzoic acid", r.get(0).name());
        assertEquals("(2S)-2-aminopropanoic acid", r.get(1).name());
        assertEquals("(2R)-2-aminopropanoic acid", r.get(2).name());
        assertEquals("sodium chloride", r.get(6).name());
        for (int i = 0; i < 6; i++) {
            assertTrue(r.get(i).verified());
            assertEquals(ChemTest.key(Chem.fromSmiles(smiles.get(i))), ChemTest.key(Chem.fromName(r.get(i).name())));
        }
        assertEquals(60, r.get(1).bounds().getCenterX(), 1);
    }

    @Test
    void readsFields() {
        String j = "{\"name\": \"a\\\"b\\u2014c\", \"verified\": null, \"tier\": \"x\"}";
        assertEquals("a\"b\u2014c", Namer.field(j, "name"));
        assertNull(Namer.field(j, "verified"));
        assertEquals("x", Namer.field(j, "tier"));
    }

    @Test
    void wrapsLongNames() {
        String n = "(3S,8S,9S,10R,13R,14S,17R)-10,13-dimethyl-17-[(2R)-6-methylheptan-2-yl]-2,3,4,7-tetradecahydro-1H-cyclopenta[a]phenanthren-3-ol";
        String w = Namer.wrap(n, 42);
        assertEquals(n, w.replace("\n", ""));
        for (String s : w.split("\n")) assertTrue(s.length() <= 42, s);
    }
}
