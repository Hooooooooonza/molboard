package molboard;

import org.junit.jupiter.api.Test;

import java.awt.geom.AffineTransform;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ReactionTest {
    static void put(Page p, String smiles, double x, double y) throws Exception {
        Page q = Chem.fromSmiles(smiles);
        q.transform(AffineTransform.getTranslateInstance(x, y), false);
        p.append(q, false);
    }

    static Fig arrow(Page p, double x0, double x1, double y) {
        Fig f = new Fig(Fig.Kind.LINE, x0, y, x1, y);
        f.head = Fig.Head.END;
        p.figs.add(f);
        return f;
    }

    static Reaction of(String left, String right) throws Exception {
        Page p = new Page();
        int i = 0;
        for (String s : left.split(" ")) put(p, s, 10 + 30 * i++, 50);
        arrow(p, 200, 230, 50);
        i = 0;
        for (String s : right.split(" ")) put(p, s, 270 + 30 * i++, 50);
        return Reaction.read(p);
    }

    static List<Integer> coefs(Reaction r) {
        return r.rows.stream().map(q -> q.coef).toList();
    }

    @Test
    void balances() throws Exception {
        assertEquals(List.of(1, 5, 3, 4), coefs(of("CCC O=O", "O=C=O O")));
        assertEquals(List.of(2, 25, 16, 18), coefs(of("CCCCCCCC O=O", "O=C=O O")));
        assertEquals(List.of(1, 1, 1, 1), coefs(of("CC(=O)O CCO", "CC(=O)OCC O")));
        assertEquals(List.of(4, 3, 2), coefs(of("[Fe] O=O", "O=[Fe]O[Fe]=O")));
        assertEquals(List.of(1, 2, 1), coefs(of("[Ca+2] [Cl-]", "Cl[Ca]Cl")));
        assertFalse(of("CCO", "CC(=O)O").balanced);
    }

    @Test
    void amounts() throws Exception {
        // Aspirin from salicylic acid and acetic anhydride.
        Reaction r = of("OC(=O)c1ccccc1O CC(=O)OC(C)=O", "CC(=O)Oc1ccccc1C(=O)O CC(=O)O");
        assertTrue(r.balanced);
        var acid = r.rows.get(0);
        var anhydride = r.rows.get(1);
        var aspirin = r.rows.get(2);
        r.setMass(acid, 5, true);
        assertEquals(36.20, acid.moles * 1000, 0.01);
        assertEquals(3.696, anhydride.mass(), 0.001);
        assertEquals(6.522, aspirin.mass(), 0.001);
        anhydride.density = 1.08;
        r.setVolume(anhydride, 7, false);
        assertEquals(5, acid.mass(), 1e-9);
        assertTrue(r.limiting(acid));
        assertFalse(r.limiting(anhydride));
        assertEquals(2.045, r.equivalents(anhydride), 0.001);
        assertEquals(6.522, aspirin.mass(), 0.001);
        r.setMass(aspirin, 5, false);
        assertEquals(76.67, aspirin.yield, 0.01);
        r.setMass(aspirin, 10, true);
        assertEquals(10, aspirin.mass(), 1e-9);
        assertEquals(10, acid.mass(), 1e-6);
        acid.purity = 50;
        assertEquals(20, acid.mass(), 1e-6);
        assertThrows(IllegalArgumentException.class, () -> r.setMass(acid, -1, true));
    }

    @Test
    void picksTheSelectedStepAndIgnoresAgents() throws Exception {
        Page p = new Page();
        put(p, "CCO", 10, 50);
        arrow(p, 40, 70, 50);
        put(p, "O", 55, 42);
        put(p, "CC=O", 90, 50);
        Fig second = arrow(p, 110, 140, 50);
        put(p, "CC(=O)O", 160, 50);
        arrow(p, 40, 70, 120);
        put(p, "C", 10, 120);
        put(p, "CO", 90, 120);
        Reaction r = Reaction.read(p);
        assertEquals(List.of("C2H6O", "H2O", "C2H4O"), r.rows.stream().map(q -> q.formula).toList());
        assertEquals(Reaction.Role.AGENT, r.rows.get(1).role);
        second.sel = true;
        assertEquals(List.of("C2H4O", "C2H4O2"), Reaction.read(p).rows.stream().map(q -> q.formula).toList());
        assertThrows(IllegalArgumentException.class, () -> Reaction.read(new Page()));
    }

    @Test
    void numbers() {
        assertEquals("36.2", ReactionDialog.number(36.20));
        assertEquals("1000", ReactionDialog.number(1000));
        assertEquals("0.001234", ReactionDialog.number(0.0012341));
        assertEquals("", ReactionDialog.number(Double.NaN));
    }

    @Test
    void viewSettingsAreSaved() throws Exception {
        Doc d = new Doc();
        d.aromatic = d.stereoLabels = true;
        Doc e = FileIO.fromBytes(FileIO.toBytes(d));
        assertTrue(e.aromatic && e.stereoLabels);
    }

    /** No size limit: a peptide of 250 alanines has 1251 heavy atoms. */
    @Test
    void largeMolecule() throws Exception {
        for (int n : new int[]{50, 250}) {
            long t0 = System.nanoTime();
            Page p = Chem.fromSmiles("C[C@H](N)C(=O)" + "N[C@@H](C)C(=O)".repeat(n - 1) + "O");
            long t1 = System.nanoTime();
            assertEquals(5 * n + 1, p.atoms.size());
            assertEquals("C" + 3 * n + "H" + (5 * n + 2) + "N" + n + "O" + (n + 1), ChemTest.formula(p));
            var im = new java.awt.image.BufferedImage(1500, 1000, 1);
            Painter q = new Painter();
            q.paint(im.createGraphics(), p);
            long t2 = System.nanoTime();
            q.paint(im.createGraphics(), p);
            long t3 = System.nanoTime();
            Doc d = new Doc();
            d.page().append(p, false);
            assertEquals(p.atoms.size(), FileIO.fromBytes(FileIO.toBytes(d)).page().atoms.size());
            String mol = Chem.molfile(Chem.selection(p));
            assertEquals(ChemTest.formula(p), ChemTest.formula(FileIO.parseText(mol)));
            String smi = Chem.smiles(Chem.selection(p));
            String inchi = Chem.inchi(Chem.selection(p)).getInchi();
            assertEquals(ChemTest.formula(p), ChemTest.formula(FileIO.parseText(inchi)));
            System.out.printf("LARGE %d atoms: layout %d ms, repaint %d ms, smiles %d, inchi %d%n", p.atoms.size(), (t1 - t0) / 1000000, (t3 - t2) / 1000000, smi.length(), inchi.length());
        }
    }
}
