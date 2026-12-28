package molboard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChemTest {
    static String formula(Page p) throws Exception {
        return Chem.formulaText(Chem.formula(Chem.selection(p)));
    }

    static String key(Page p) throws Exception {
        return Chem.inchi(Chem.selection(p)).getInchiKey();
    }

    @ParameterizedTest
    @CsvSource({"N,0,3", "O,0,2", "C,0,4", "N,1,4", "O,-1,1", "B,-1,4", "S,0,2", "Cl,0,1", "C,1,3", "C,-1,3", "O,1,3", "Fe,0,0"})
    void hydrogensOfLoneAtoms(String el, int charge, int h) {
        Atom a = new Atom(el, 0, 0);
        a.charge = charge;
        assertEquals(h, Elements.hydrogens(a));
    }

    @Test
    void valenceLimits() throws Exception {
        Page p = new Page();
        Atom c = p.addAtom(new Atom("C", 0, 0));
        for (int i = 0; i < 5; i++) p.addBond(c, p.addAtom(new Atom("C", i, 5)), 1);
        assertTrue(Elements.overloaded(c));
        for (String s : List.of("F[P-](F)(F)(F)(F)F", "OS(=O)(=O)O", "OCl(=O)(=O)=O", "C[N+](C)(C)C", "[B-](F)(F)(F)F"))
            for (Atom a : Chem.fromSmiles(s).atoms) assertFalse(Elements.overloaded(a), s + " " + a.sym);
    }

    @Test
    void metalsLoseChargeWhenBonded() {
        Page p = new Page();
        Atom mg = p.addAtom(new Atom("Mg", 0, 0));
        mg.setElement("Mg");
        assertEquals(2, Elements.charge(mg));
        p.addBond(mg, p.addAtom(new Atom("C", 5, 0)), 1);
        assertEquals(1, Elements.charge(mg));
    }

    @Test
    void everyBuiltInStructureIsValid() throws Exception {
        for (var cat : Library.ALL.entrySet())
            for (var e : cat.getValue().entrySet()) {
                Page p = Chem.fromSmiles(e.getValue());
                for (Atom a : p.atoms) assertFalse(Elements.overloaded(a), e.getKey());
                assertEquals(Chem.inchi(new org.openscience.cdk.smiles.SmilesParser(org.openscience.cdk.silent.SilentChemObjectBuilder.getInstance())
                        .parseSmiles(e.getValue())).getInchiKey(), key(p), e.getKey());
            }
        for (var e : Labels.SMILES.entrySet()) assertFalse(Template.fromSmiles(e.getKey(), e.getValue()).page.atoms.isEmpty());
    }

    @Test
    void labelsCountInFormulas() throws Exception {
        Page p = new Page();
        Atom ph = p.addAtom(new Atom("Ph", 0, 0)), cooh = p.addAtom(new Atom("COOH", 5, 0));
        ph.label = cooh.label = true;
        p.addBond(ph, cooh, 1);
        assertEquals("C7H6O2", formula(p));
        assertEquals(2, p.atoms.size(), "the drawing itself must not change");
        Labels.expand(p, p.atoms);
        assertEquals(9, p.atoms.size());
        assertEquals("C7H6O2", formula(p));
    }

    @ParameterizedTest
    @CsvSource({"COOH,HOOC", "NO2,O2N", "CF3,F3C", "SO3H,HO3S", "OMe,MeO", "Ph,Ph", "t-Bu,t-Bu", "CN,NC"})
    void reversedLabels(String a, String b) {
        assertEquals(b, Labels.reversed(a));
    }

    @Test
    void fusingRings() throws Exception {
        Template b = Template.ring(6, true);
        for (int i = 0; i < 6; i++) {
            Page p = new Page();
            b.stamp(p, 50, 50, null, null, false, false);
            b.stamp(p, 0, 0, null, p.bonds.get(i), false, false);
            assertEquals("C10H8", formula(p), "bond " + i);
            assertEquals(key(Chem.fromSmiles("c1ccc2ccccc2c1")), key(p));
        }
        Page p = new Page();
        Template.ring(6, false).stamp(p, 50, 50, null, null, false, false);
        b.stamp(p, 0, 0, null, p.bonds.get(0), false, false);
        assertEquals(key(Chem.fromSmiles("C1CCc2ccccc2C1")), key(p));
    }

    @Test
    void attachingAndReplacing() throws Exception {
        Page p = new Page();
        Atom c = p.addAtom(new Atom("C", 50, 50));
        Template.ring(6, true).stamp(p, 0, 0, c, null, false, false);
        assertEquals("C7H8", formula(p));
        Template.fromSmiles("NO2", Labels.SMILES.get("NO2")).stamp(p, 0, 0, c, null, true, false);
        assertEquals("C6H5NO2", formula(p));
        assertTrue(p.atoms.contains(c));
        for (Bond b : p.bonds) assertEquals(Look.base.bond, b.length(), 0.3);
    }

    @Test
    void cleanKeepsTheMolecule() throws Exception {
        for (String s : List.of("C[C@H](N)C(=O)O", "OC[C@H]1OC(O)[C@H](O)[C@@H](O)[C@@H]1O", "C/C=C/C", "C/C=C\\C", Library.ALL.get("Natural & drugs").get("Cholesterol"))) {
            Page p = Chem.fromSmiles(s);
            String k = key(p);
            Ops.rotate(p, 0.7, false);
            assertEquals(k, key(p));
            Chem.clean(p, p.atoms);
            assertEquals(k, key(p), s);
            Ops.flip(p, true);
            assertEquals(k, key(p), "flipped " + s);
            Chem.clean(p, p.atoms);
            assertEquals(k, key(p), "flipped and cleaned " + s);
        }
    }

    @Test
    void cleanRepairsDistortedRing() throws Exception {
        Page p = Chem.fromSmiles("Cc1ccccc1");
        p.atoms.get(3).x += 4;
        p.atoms.get(5).y -= 3;
        Chem.clean(p, p.atoms);
        for (Bond b : p.bonds) assertEquals(Look.base.bond, b.length(), 0.1);
    }

    @Test
    void molfileRoundTrip() throws Exception {
        for (String s : List.of("C[C@H](N)C(=O)O", "C[N+](C)(C)CCO", "[O-][N+](=O)c1ccccc1", "[13CH4]")) {
            Page p = Chem.fromSmiles(s);
            Page q = FileIO.parseText(Chem.molfile(Chem.selection(p)));
            assertEquals(key(p), key(q), s);
        }
    }

    @Test
    void namesAndInchi() throws Exception {
        assertEquals(key(Chem.fromSmiles("CC(C)CO")), key(Chem.fromName("2-methylpropan-1-ol")));
        assertThrows(Exception.class, () -> Chem.fromName("not a chemical at all"));
        assertEquals("C2H6O", formula(FileIO.parseText("InChI=1S/C2H6O/c1-2-3/h3H,2H2,1H3")));
    }

    @Test
    void hydrogensExplicitAndBack() throws Exception {
        Page p = Chem.fromSmiles("CCO");
        assertEquals(6, Ops.addHydrogens(p, p.atoms));
        assertEquals("C2H6O", formula(p));
        assertEquals(6, Ops.removeHydrogens(p, p.atoms));
        assertEquals("C2H6O", formula(p));
    }

    @Test
    void properties() throws Exception {
        var a = Chem.properties(Chem.selection(Chem.fromSmiles("CC(=O)Oc1ccccc1C(=O)O")));
        assertEquals("C9H8O4", a.formula());
        assertEquals(180.158, a.mass(), 0.01);
        assertEquals(180.0423, a.mono(), 0.001);
        assertEquals(6, a.unsaturation());
        assertEquals(0, Chem.properties(Chem.selection(Chem.fromSmiles("C[N+](C)(C)C"))).unsaturation());
        assertEquals("S", Chem.descriptors(Chem.fromSmiles("C[C@H](N)C(=O)O")).values().iterator().next());
    }
}
