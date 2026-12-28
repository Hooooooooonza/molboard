package molboard;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.io.MDLV2000Reader;
import org.openscience.cdk.silent.SilentChemObjectBuilder;

import java.io.StringReader;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class Viewer3DTest {
    static IAtomContainer read(String mol) throws Exception {
        try (MDLV2000Reader r = new MDLV2000Reader(new StringReader(mol))) {
            return r.read(SilentChemObjectBuilder.getInstance().newAtomContainer());
        }
    }

    static void check(String smiles, boolean stereo) throws Exception {
        Page p = Chem.fromSmiles(smiles);
        IAtomContainer m = read(Viewer3D.molfile3d(p, p.atoms, Viewer3D.locate()));
        if (stereo) m.setStereoElements(org.openscience.cdk.stereo.StereoElementFactory.using3DCoordinates(m).createAll());
        String k = Chem.inchi(m).getInchiKey(), want = ChemTest.key(p);
        assertEquals(stereo ? want : want.substring(0, 14), stereo ? k : k.substring(0, 14), smiles);
        for (var b : m.bonds()) {
            double d = b.getBegin().getPoint3d().distance(b.getEnd().getPoint3d());
            assertTrue(d > 0.7 && d < 2.4, smiles + " bond " + d);
        }
    }

    @Test
    void geometryKeepsTheMolecule() throws Exception {
        Assumptions.assumeTrue(Viewer3D.locate() != null);
        for (String s : List.of("C[C@H](N)C(=O)O", "C[C@@H](N)C(=O)O", "C/C=C/C", "C/C=C\\C", "OC[C@H]1O[C@@H](O)[C@H](O)[C@@H](O)[C@@H]1O", "OC[C@H]1O[C@H](O)[C@H](O)[C@@H](O)[C@@H]1O")) check(s, true);
        for (String s : List.of("CC(=O)Oc1ccccc1C(=O)O", "O", "C[N+](C)(C)C", "[O-][N+](=O)c1ccccc1")) check(s, false);
    }

    @Test
    void separateMoleculesDoNotOverlap() throws Exception {
        Assumptions.assumeTrue(Viewer3D.locate() != null);
        Page p = Chem.fromSmiles("CCO.c1ccccc1");
        IAtomContainer m = read(Viewer3D.molfile3d(p, p.atoms, Viewer3D.locate()));
        assertEquals(21, m.getAtomCount());
        for (int i = 0; i < 21; i++) for (int j = 0; j < i; j++) assertTrue(m.getAtom(i).getPoint3d().distance(m.getAtom(j).getPoint3d()) > 0.7);
    }

    @Test
    void jsonQuoting() {
        assertEquals("\"a\\\"b\\\\\\u000a\"", Viewer3D.quote("a\"b\\\n"));
    }
}
