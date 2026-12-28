package molboard;

import org.junit.jupiter.api.Test;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.openscience.cdk.io.MDLV2000Reader;
import org.openscience.cdk.silent.SilentChemObjectBuilder;

import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class Viewer3DTest {
    static IAtomContainer read(String mol) throws Exception {
        try (MDLV2000Reader r = new MDLV2000Reader(new StringReader(mol))) {
            return r.read(SilentChemObjectBuilder.getInstance().newAtomContainer());
        }
    }

    static IAtomContainer shape(String smiles) throws Exception {
        Page p = Chem.fromSmiles(smiles);
        return Viewer3D.shape(p);
    }

    /** The configuration read back from the coordinates alone has to be the drawn one. */
    static void check(String smiles, boolean stereo) throws Exception {
        IAtomContainer m = read(Viewer3D.molfile(shape(smiles)));
        if (stereo) m.setStereoElements(org.openscience.cdk.stereo.StereoElementFactory.using3DCoordinates(m).createAll());
        String k = Chem.inchi(m).getInchiKey(), want = ChemTest.key(Chem.fromSmiles(smiles));
        assertEquals(stereo ? want : want.substring(0, 14), stereo ? k : k.substring(0, 14), smiles);
        for (var b : m.bonds()) {
            double d = b.getBegin().getPoint3d().distance(b.getEnd().getPoint3d());
            assertTrue(d > 0.9 && d < 2.4, smiles + " bond " + d);
        }
        for (int i = 0; i < m.getAtomCount(); i++)
            for (int j = 0; j < i; j++) assertTrue(m.getAtom(i).getPoint3d().distance(m.getAtom(j).getPoint3d()) > 0.9, smiles + " atoms too close");
    }

    @Test
    void geometryKeepsTheConfiguration() throws Exception {
        for (String s : List.of("C[C@H](N)C(=O)O", "C[C@@H](N)C(=O)O", "C/C=C/C", "C/C=C\\C", "OC[C@H]1O[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O", "OC[C@H]1O[C@H](O)[C@H](O)[C@@H](O)[C@@H]1O",
                Library.ALL.get("Natural & drugs").get("Cholesterol"), "CN1CC[C@]23[C@@H]4[C@H]1CC5=C2C(=C(C=C5)O)O[C@H]3[C@H](C=C4)O",
                "CC1(C)S[C@@H]2[C@H](NC(=O)Cc3ccccc3)C(=O)N2[C@H]1C(=O)O")) check(s, true);
    }

    @Test
    void allTemplatesHaveAShape() throws Exception {
        for (var c : Library.ALL.values()) for (String s : c.values()) check(s, false);
        for (String s : List.of("O", "C[N+](C)(C)C", "[O-][N+](=O)c1ccccc1", "CC#CC", "C=C=C", "CS(=O)(=O)C", "C12C3C4C1C5C2C3C45")) check(s, false);
    }

    static double angle(IAtomContainer m, int a, int b, int c) {
        String s = Viewer3D.measure(m, List.of(a, b, c));
        return Double.parseDouble(s.replaceAll(".*angle ([-0-9.]+)°", "$1"));
    }

    @Test
    void anglesFollowTheBonding() throws Exception {
        IAtomContainer m = shape("C");
        for (int i = 1; i < 5; i++) for (int j = 1; j < i; j++) assertEquals(109.5, angle(m, i, 0, j), 1);
        assertEquals(120, angle(shape("c1ccccc1"), 0, 1, 2), 1);
        assertEquals(180, angle(shape("CC#CC"), 0, 1, 2), 1);
        assertEquals(104.5, angle(shape("O"), 1, 0, 2), 2);
        m = shape("FS(F)(F)(F)(F)F");
        for (int i : new int[]{0, 2, 3, 4, 5, 6}) for (int j : new int[]{0, 2, 3, 4, 5, 6}) if (i < j) assertEquals(0, Math.sin(2 * Math.toRadians(angle(m, i, 1, j))), 0.05);
        // Four ligands of platinum lie in a plane.
        m = shape("[NH3+][Pt-2](Cl)(Cl)[NH3+]");
        assertEquals(360, angle(m, 0, 1, 2) + angle(m, 0, 1, 3) + angle(m, 0, 1, 4), 6);
    }

    @Test
    void gradientBelongsToTheEnergy() throws Exception {
        IAtomContainer m = Chem.toCdk(Chem.fromSmiles("C[C@H](N)C(=O)O/C=C/C#N")).clone();
        org.openscience.cdk.tools.manipulator.AtomContainerManipulator.convertImplicitToExplicitHydrogens(m);
        Geometry g = new Geometry(m);
        double[] x = new double[4 * g.points()], d = new double[x.length], t = new double[x.length];
        Random r = new Random(5);
        for (int i = 0; i < x.length; i++) if (i % 4 < 3) x[i] = 4 * r.nextDouble();
        g.energy(x, d);
        for (int i = 0; i < x.length; i++) {
            if (i % 4 == 3) continue;
            double o = x[i], h = 1e-6;
            x[i] = o + h;
            double a = g.energy(x, t);
            x[i] = o - h;
            double b = g.energy(x, t);
            x[i] = o;
            assertEquals((a - b) / (2 * h), d[i], 1e-4 * (1 + Math.abs(d[i])));
        }
    }

    @Test
    void shapeLooksLikeTheDrawing() throws Exception {
        Page p = Chem.fromSmiles("Oc1ccc(Cl)cc1");
        IAtomContainer m = Viewer3D.shape(p);
        int o = -1, cl = -1;
        for (int i = 0; i < p.atoms.size(); i++) {
            if (p.atoms.get(i).sym.equals("O")) o = i;
            if (p.atoms.get(i).sym.equals("Cl")) cl = i;
        }
        double dx = p.atoms.get(cl).x - p.atoms.get(o).x, dy = p.atoms.get(o).y - p.atoms.get(cl).y, l = Math.hypot(dx, dy);
        var a = m.getAtom(o).getPoint3d();
        var b = m.getAtom(cl).getPoint3d();
        assertTrue((dx * (b.x - a.x) + dy * (b.y - a.y)) / l / a.distance(b) > 0.99);
    }

    @Test
    void separateMoleculesDoNotOverlap() throws Exception {
        IAtomContainer m = shape("CCO.c1ccccc1");
        assertEquals(21, m.getAtomCount());
        for (int i = 0; i < 21; i++) for (int j = 0; j < i; j++) assertTrue(m.getAtom(i).getPoint3d().distance(m.getAtom(j).getPoint3d()) > 0.9);
    }

    @Test
    void writesXyz() throws Exception {
        String[] l = Viewer3D.xyz(shape("CO"), "my\nname").split("\n");
        assertEquals("6", l[0]);
        assertEquals("my name", l[1]);
        assertEquals(8, l.length);
        assertTrue(l[2].matches("[CO] +(-?\\d+\\.\\d{6} *){3}"), l[2]);
    }

    @Test
    void picksWhatIsDrawn() throws Exception {
        for (Scene3D.Style s : Scene3D.Style.values()) {
            Scene3D v = new Scene3D(shape("CC(=O)Oc1ccccc1C(=O)O"));
            v.style = s;
            v.rotate(0.4, 0.3, 0.1);
            BufferedImage im = v.draw(400, 300, true);
            int hit = 0;
            for (int i = 0; i < v.molecule.getAtomCount(); i++) {
                double[] p = v.place(i);
                assertTrue(p[0] > 0 && p[0] < 1 && p[1] > 0 && p[1] < 1);
                if (v.pick(p[0], p[1]) == i) hit++;
                if (v.pick(p[0], p[1]) == i && s == Scene3D.Style.BALLS) assertNotEquals(0xFF000000, im.getRGB((int) (400 * p[0]), (int) (300 * p[1])));
            }
            assertTrue(hit > 10, s + " " + hit);
            assertEquals(-1, v.pick(0.01, 0.01));
        }
        Scene3D v = new Scene3D(shape("CC"));
        v.hydrogens = false;
        v.draw(100, 100, false);
        assertNotNull(v.place(0));
        assertNull(v.place(5));
    }

    @Test
    void turningKeepsTheShape() throws Exception {
        Scene3D v = new Scene3D(shape("c1ccccc1"));
        for (int i = 0; i < 20000; i++) v.rotate(0.1, 0.07, 0.03);
        v.draw(300, 300, false);
        for (int i = 0; i < 12; i++) {
            double[] p = v.place(i);
            assertTrue(p[0] > 0 && p[0] < 1 && p[1] > 0 && p[1] < 1);
        }
    }

    @Test
    void measuresDihedralAngles() throws Exception {
        IAtomContainer m = shape("C/C=C/C");
        List<Integer> chain = new ArrayList<>();
        for (IBond b : m.bonds()) if (b.getOrder() == IBond.Order.DOUBLE) {
            int i = b.getBegin().getIndex(), j = b.getEnd().getIndex();
            for (var a : b.getBegin().neighbors()) if (a.getIndex() != j && a.getAtomicNumber() == 6) chain.add(a.getIndex());
            chain.add(i);
            chain.add(j);
            for (var a : b.getEnd().neighbors()) if (a.getIndex() != i && a.getAtomicNumber() == 6) chain.add(a.getIndex());
        }
        String s = Viewer3D.measure(m, chain);
        assertEquals(180, Math.abs(Double.parseDouble(s.replaceAll(".*angle ([-0-9.]+)°", "$1"))), 3);
    }

    @Test
    void metalSitsAboveTheRing() throws Exception {
        Page p = Chem.fromSmiles("c1ccccc1");
        p.selectAll(true);
        Atom cr = Ops.multiCentre(p, "Cr");
        cr.charge = 0;
        cr.autoIon = false;
        IAtomContainer m = Viewer3D.shape(p);
        int metal = -1;
        for (var a : m.atoms()) if (a.getSymbol().equals("Cr")) metal = a.getIndex();
        double lo = 9, hi = 0;
        for (var a : m.atoms()) if (a.getSymbol().equals("C")) {
            double d = a.getPoint3d().distance(m.getAtom(metal).getPoint3d());
            lo = Math.min(lo, d);
            hi = Math.max(hi, d);
        }
        assertEquals(13, m.getAtomCount());
        assertTrue(lo > 1.8 && hi < 2.5 && hi - lo < 0.1, lo + " " + hi);
    }
}
