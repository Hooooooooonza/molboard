package molboard;

import org.junit.jupiter.api.*;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.nio.file.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/** Own styles, objects, sequences, isomers and searching. */
class FeatureTest {
    static final double PT = 25.4 / 72;

    static Page smiles(String s) throws Exception {
        return Chem.fromSmiles(s);
    }

    static String key(Page p) throws Exception {
        return Chem.inchi(Chem.toCdk(Chem.isolate(p, p.atoms))).getInchi();
    }

    static Page reload(Page p) throws Exception {
        return FileIO.fromBytes(FileIO.toBytes(List.of(p), 210, 297, 12.7)).pages.get(0);
    }

    static Atom find(Page p, String sym) {
        return p.atoms.stream().filter(a -> a.sym.equals(sym)).findFirst().orElseThrow();
    }

    @Test
    void looksAreSavedAndOldFilesOpen() throws Exception {
        Page p = smiles("CCO");
        Look l = Look.BUILT_IN.get("Slides and posters");
        p.atoms.get(2).look = l;
        p.bonds.get(0).look = l;
        p.atoms.get(0).show = 1;
        p.atoms.get(0).lonePairs = 2;
        p.atoms.get(1).numberX = 1.5;
        p.bonds.get(1).query = "any";
        Page q = reload(p);
        assertEquals(l, q.atoms.get(2).look);
        assertNull(q.atoms.get(0).look);
        assertEquals(l, q.bonds.get(0).look);
        assertEquals(1, q.atoms.get(0).show);
        assertEquals(2, q.atoms.get(0).lonePairs);
        assertEquals(1.5, q.atoms.get(1).numberX);
        assertEquals("any", q.bonds.get(1).query);
        String old = "<molboard version=\"1\" width=\"210\" height=\"297\" margin=\"12.7\"><page><atom sym=\"C\" x=\"10\" y=\"10\"/><atom sym=\"O\" x=\"15\" y=\"10\"/>"
                + "<bond a=\"0\" b=\"1\"/><figure kind=\"RECT\" points=\"1,1 5,5\"/></page></molboard>";
        Page o = FileIO.fromBytes(old.getBytes()).pages.get(0);
        assertNull(o.atoms.get(0).look);
        assertEquals(1, o.figs.get(0).opacity);
    }

    @Test
    void savedDrawingKeepsItsLookUnderOtherDefaults() throws Exception {
        byte[] d = FileIO.toBytes(List.of(smiles("CC")), 210, 297, 12.7);
        Look was = Look.base;
        try {
            Look.base = Look.BUILT_IN.get("Thesis");
            assertEquals(was, FileIO.fromBytes(d).pages.get(0).atoms.get(0).look);
        } finally {
            Look.base = was;
        }
    }

    @Test
    void lonePairsAsDotsOrLines() throws Exception {
        Page p = smiles("CO");
        Atom o = find(p, "O");
        o.lonePairs = 2;
        byte[] dots = FileIO.png(p, new Painter(), 150, false);
        o.sel = true;
        Look l = new Look();
        l.pairLines = true;
        Look.apply(p, l, Set.of("pairLines"), true, false);
        o.sel = false;
        assertTrue(find(reload(p), "O").look.pairLines);
        assertFalse(Look.of(p.atoms.get(0)).pairLines);
        assertFalse(Arrays.equals(dots, FileIO.png(p, new Painter(), 150, false)));
        assertFalse(Look.decode("size=4").pairLines);
    }

    @Test
    void damagedLookFallsBack() {
        Look l = Look.decode("size=abc;line=-3;bond=0;unknown=5;bold=true;family");
        assertEquals(new Look().size, l.size);
        assertEquals(new Look().line, l.line);
        assertTrue(l.bond > 0 && l.bold);
    }

    @Test
    void lookChangesOnlyTheNamedPropertyOfTheSelection() throws Exception {
        Page p = smiles("CCO");
        p.atoms.get(2).sel = true;
        Look l = new Look();
        l.size = 9;
        l.line = 2;
        Look.apply(p, l, Set.of("size"), true, true);
        assertEquals(9, Look.of(p.atoms.get(2)).size);
        assertEquals(Look.base.line, Look.of(p.atoms.get(2)).line);
        assertNull(p.atoms.get(0).look);
        assertNull(p.bonds.get(0).look);
    }

    @Test
    void freezingKeepsOldDrawingsWhenTheDefaultChanges() throws Exception {
        Doc d = new Doc();
        d.checkpoint();
        d.page().append(smiles("CC"), false);
        d.checkpoint();
        d.freeze(Look.base);
        assertNotNull(d.page().atoms.get(0).look);
        d.undo();
        assertNotNull(d.page().atoms.get(0).look);
    }

    @Test
    void bondLengthAndScaling() throws Exception {
        Page p = smiles("c1ccccc1O");
        Ops.setBondLength(p, p.atoms, 9);
        for (Bond b : p.bonds) assertEquals(9, b.length(), 0.2);
        Ops.scaleLooks(p, false, 2);
        assertEquals(Look.base.size * 2, Look.of(p.atoms.get(0)).size, 1e-6);
        assertEquals(Look.base.index, Look.of(p.atoms.get(0)).index, 1e-9);
    }

    @Test
    void lengthsAcceptUnits() {
        assertEquals(PT * 2, Properties.parseLength("2 pt"), 1e-9);
        assertEquals(5, Properties.parseLength("0,5 cm"), 1e-9);
        assertEquals(25.4, Properties.parseLength("1in"), 1e-9);
        assertEquals(0.25, Properties.parseLength(".25mm"), 1e-9);
        assertTrue(Double.isNaN(Properties.parseLength("abc")));
    }

    @Test
    void figureStyleRoundTrip() throws Exception {
        Fig f = new Fig(Fig.Kind.CALLOUT, 0, 0, 20, 10, 5, 18);
        f.fill = Color.YELLOW;
        f.fill2 = Color.RED;
        f.opacity = 0.4;
        f.hatch = 3;
        f.shadow = true;
        f.family = "Serif";
        f.underline = true;
        f.text = "note";
        f.dashed = true;
        f.pattern = 2;
        f.gid = 4;
        Page p = new Page();
        p.figs.add(f);
        Fig g = reload(p).figs.get(0);
        assertEquals(f.encodeStyle(f.styleNames()), g.encodeStyle(g.styleNames()));
        assertEquals(4, g.gid);
        assertEquals(3, g.pts.size());
        Fig h = new Fig(Fig.Kind.CALLOUT, 0, 0, 1, 1);
        h.decodeStyle(f.encodeStyle(f.styleNames()) + ";width=x;gid=9");
        assertEquals(Color.YELLOW, h.fill);
        assertEquals(0, h.gid);
        assertNotNull(FileIO.svg(p, new Painter()));
        assertTrue(FileIO.png(p, new Painter(), 100, true).length > 100);
    }

    @Test
    void tablesFitTheirContents() {
        Fig f = new Fig(Fig.Kind.TABLE, 0, 0, 0, 0);
        f.text = "Compound\tYield\nA very long name of a compound\t55 %";
        Painter.fitText(f);
        double w = f.frame().width;
        assertTrue(w > 40 && f.frame().height > 10);
        assertEquals(2, Painter.cells(f)[1].length);
        f.pts.get(1).x += 30;
        Painter.fitText(f);
        assertEquals(w + 30, f.frame().width, 1e-6);
    }

    @Test
    void formulaWithSubstituents() throws Exception {
        Page p = smiles("c1ccccc1C");
        Atom r = p.atoms.get(6);
        r.setElement("R1");
        r.label = true;
        Chem.Sum s = Chem.sum(p);
        assertEquals("C6H5 + R1", s.text());
        assertEquals(" without R1", s.note());
        assertTrue(Chem.smiles(Chem.generic(p)).contains("*"));
        assertThrows(Exception.class, () -> Chem.selection(p));
    }

    @Test
    void variablePosition() throws Exception {
        Page p = smiles("c1ccccc1");
        p.selectAll(true);
        Atom o = Ops.multiCentre(p, "O");
        assertNotNull(o);
        p.selectAll(false);
        assertEquals(1, p.anchors.size());
        assertEquals("C6H6O", Chem.sum(p).text());
        assertThrows(Exception.class, () -> Chem.selection(p));
        assertEquals(1, p.components(p.atoms).size());
        Page q = reload(p);
        assertEquals(6, q.anchors.get(0).group.size());
        // Moving the ring carries the anchor along, erasing the substituent removes it.
        double x = p.anchors.get(0).x;
        p.transform(AffineTransform.getTranslateInstance(10, 0), false);
        assertEquals(x + 10, p.anchors.get(0).x, 1e-6);
        p.remove(o);
        assertEquals(6, p.atoms.size());
        assertTrue(p.anchors.isEmpty());
    }

    @Test
    void metalComplex() throws Exception {
        Page p = smiles("c1ccccc1");
        p.selectAll(true);
        Atom cr = Ops.multiCentre(p, "Cr");
        p.selectAll(false);
        cr.charge = 0;
        cr.autoIon = false;
        assertEquals("C6H6Cr", Chem.sum(p).text());
        assertTrue(Chem.haptic(p.anchors.get(0)));
        assertNotNull(Chem.selection(p));
        Page c = p.copy();
        assertEquals(1, c.anchors.size());
        assertNotSame(p.anchors.get(0).group.get(0), c.anchors.get(0).group.get(0));
    }

    @Test
    void delocalisationCurves() throws Exception {
        Page p = smiles("c1ccccc1CC(=O)[O-]");
        assertEquals(1, Ops.delocalise(p, p.atoms.subList(0, 6), false));
        assertEquals(0, Ops.delocalise(p, p.atoms.subList(0, 6), false));
        List<Atom> acid = p.atoms.stream().filter(a -> a.sym.equals("O") || a.bonds.stream().anyMatch(b -> b.other(a).sym.equals("O"))).toList();
        assertEquals(1, Ops.delocalise(p, acid, true));
        Page q = reload(p);
        assertEquals(2, q.figs.size());
        assertFalse(q.figs.get(1).bounds().isEmpty());
        assertEquals("C", q.figs.get(1).on.get(1).sym);
        q.remove(q.figs.get(0).on.get(0));
        assertEquals(1, q.figs.size());
        assertEquals("C8H7O2 (1−)", Chem.sum(p).text());
    }

    @Test
    void delocalisedBondsGetDefiniteOrders() throws Exception {
        for (String s : new String[]{"c1ccccc1", "c1ccc2cccc2cc1", "c1ccncc1", "CC(=O)[O-]"}) {
            Page p = smiles(s), q = p.copy();
            for (Bond b : q.bonds)
                if (q.isRingBond(b) || b.a.sym.equals("O") || b.b.sym.equals("O")) {
                    b.order = 1;
                    b.style = Bond.Style.DELOC;
                }
            assertEquals(key(p), key(q), s);
        }
    }

    @Test
    void partialBondsAreNotPartOfTheStructure() throws Exception {
        Page p = smiles("CO");
        Page w = smiles("O");
        w.transform(AffineTransform.getTranslateInstance(20, 0), false);
        p.append(w, false);
        p.addBond(p.atoms.get(1), p.atoms.get(2), 1).style = Bond.Style.DASHED;
        assertEquals("CH6O2", Chem.sum(p).text());
        assertTrue(Chem.smiles(Chem.selection(p)).contains("."));
    }

    @Test
    void stereoByClicking() throws Exception {
        Page p = smiles("CC(O)(F)Cl");
        Atom c = p.atoms.get(1);
        for (String want : new String[]{"R", "S", null, "R"}) {
            assertTrue(Ops.toggleStereo(p, c));
            assertEquals(want, Chem.descriptors(p).get(c));
        }
        Page n = smiles("CC(C)O");
        assertFalse(Ops.toggleStereo(n, n.atoms.get(1)));
        assertTrue(n.bonds.stream().allMatch(b -> b.style == Bond.Style.PLAIN));
        Page e = smiles("C/C=C/C");
        Bond d = e.bonds.get(1);
        assertEquals("E", Chem.descriptors(e).get(d));
        assertTrue(Ops.toggleDouble(e, d));
        assertEquals("Z", Chem.descriptors(e).get(d));
        Page r = smiles("C1=CCCCC1");
        assertFalse(Ops.toggleDouble(r, r.bonds.get(0)));
    }

    @Test
    void stereoInRings() throws Exception {
        Page p = smiles("CC1CCCC1O");
        for (int i : new int[]{1, 5}) {
            assertTrue(Ops.toggleStereo(p, p.atoms.get(i)));
            assertEquals("R", Chem.descriptors(p).get(p.atoms.get(i)));
        }
        assertEquals("R", Chem.descriptors(p).get(p.atoms.get(1)));
    }

    @Test
    void isomers() throws Exception {
        Set<String> keto = new HashSet<>();
        for (Page p : Chem.tautomers(Chem.selection(smiles("CC(=O)CC(C)=O")))) keto.add(Chem.smiles(Chem.selection(p)));
        assertFalse(keto.isEmpty());
        assertTrue(keto.stream().anyMatch(s -> s.contains("O") && s.contains("=C")), keto.toString());
        assertEquals(4, Chem.stereoisomers(Chem.selection(smiles("CC(F)C(Cl)Br"))).size());
        assertEquals(3, Chem.stereoisomers(Chem.selection(smiles("OC(=O)C(O)C(O)C(=O)O"))).size());
        assertEquals(2, Chem.stereoisomers(Chem.selection(smiles("CC=CC"))).size());
        assertEquals(0, Chem.stereoisomers(Chem.selection(smiles("CCO"))).size());
    }

    private static Set<String> tautomers(String of) throws Exception {
        Set<String> l = new HashSet<>();
        for (Page p : Chem.tautomers(Chem.selection(smiles(of)))) assertTrue(l.add(Chem.smiles(Chem.selection(p))), "twice in the list");
        return l;
    }

    private static String same(String s) throws Exception {
        return Chem.smiles(Chem.selection(smiles(s)));
    }

    /** A moving double bond used to keep its E/Z configuration and the search ended with an error. */
    @Test
    void tautomersOfConfiguredMolecules() throws Exception {
        for (String s : List.of("C/C(O)=C/C=C", "C/C(O)=C\\C=C")) assertEquals(Set.of(same("CC(=O)CC=C"), same("CC(=O)C=CC"), same("C=C(O)CC=C"), same("C=C(O)C=CC")), tautomers(s));
        assertTrue(tautomers("C/C(O)=C/C(C)=O").contains(same("CC(=O)CC(C)=O")));
        assertEquals(Set.of(same("C=CC=CO"), same("C=CCC=O")), tautomers("C/C=C/C=O"));
        // what the hydrogen does not touch stays as drawn, what it does is lost
        assertTrue(tautomers("C/C(O)=C/C[C@H](F)Cl").contains(same("CC(=O)CC[C@H](F)Cl")));
        assertTrue(tautomers("C/C=C/CCC(C)=O").contains(same("C/C=C/CC=C(C)O")));
        assertTrue(tautomers("CC[C@H](C)C(C)=O").contains(same("CCC(C)=C(C)O")));
    }

    /** Pyruvic acid and its enol, which the generator of CDK misses. */
    @Test
    void enols() throws Exception {
        assertEquals(Set.of(same("CC(=O)C(=O)O")), tautomers("C=C(O)C(=O)O"));
        assertEquals(Set.of(same("C=C(O)C(=O)O")), tautomers("CC(=O)C(=O)O"));
        assertEquals(Set.of(same("C=C(O)C")), tautomers("CC(C)=O"));
        assertEquals(Set.of(same("CC=O")), tautomers("C=CO"));
        assertTrue(tautomers("Oc1ccncc1").contains(same("O=c1cc[nH]cc1")));
        for (String s : List.of("CCO", "CC(O)=O", "CCOC(C)=O", "CC=CC", "c1ccccc1", "CC(C)C(O)O")) assertEquals(Set.of(), tautomers(s), s);
    }

    @Test
    void tautomersOfBigMolecules() {
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(30), () -> {
            Set<String> glucose = tautomers("OC[C@@H](O)[C@@H](O)[C@H](O)[C@@H](O)C=O");
            assertTrue(glucose.contains(same("OC[C@@H](O)[C@@H](O)[C@H](O)C(=O)CO")), "fructose in " + glucose);
            assertTrue(tautomers("CC(=O)NCC(=O)NCC(=O)NCC(=O)NCC(=O)NCC(=O)NCC(=O)NC").contains(same("CC(O)=NCC(=O)NCC(=O)NCC(=O)NCC(=O)NCC(=O)NCC(=O)NC")));
        });
    }

    @Test
    void checking() throws Exception {
        List<Atom> where = new ArrayList<>();
        Page p = smiles("CC(F)Cl");
        assertTrue(Chem.check(p, p.atoms, where).toString().contains("stereocentre"));
        assertEquals(List.of(p.atoms.get(1)), where);
        Page q = smiles("CCO");
        assertEquals(List.of(), Chem.check(q, q.atoms, where));
    }

    @Test
    void fragments() throws Exception {
        Page p = smiles("CC(=O)c1ccccc1");
        Bond b = p.bonds.stream().filter(x -> !p.isRingBond(x) && x.a.bonds.size() == 3 && x.b.bonds.size() == 3).findFirst().orElseThrow();
        assertTrue(Ops.scissors(p, b));
        String s = p.figs.get(1).text + p.figs.get(2).text;
        assertTrue(s.contains("C2H3O") && s.contains("C6H5") && s.contains("43.0184") && s.contains("77.0391"), s);
    }

    @Test
    void peptides() throws Exception {
        assertEquals(List.of("Gly", "D-Ala", "Val"), Sequence.parse("GaV"));
        assertEquals(List.of("Gly", "D-Ala", "Val"), Sequence.parse("H-Gly-D-Ala-Val-OH"));
        assertEquals(List.of("Ala", "Gly"), Sequence.parse("AlaGly"));
        assertThrows(IllegalArgumentException.class, () -> Sequence.parse("GXB"));
        for (String one : "A R N D C Q E G H I L K M F P S T W Y V".split(" ")) {
            List<String> r = Sequence.parse("G" + one + "A");
            assertEquals(key(smiles(Sequence.smiles(r))), key(Sequence.structure(r, "H", "OH", false, List.of())), one);
        }
        // Against the independent templates.
        String[][] known = {{"T", "L-Threonine"}, {"I", "L-Isoleucine"}, {"P", "L-Proline"}, {"C", "L-Cysteine"}, {"H", "L-Histidine"}};
        for (String[] k : known) assertEquals(key(smiles(Library.ALL.get("Amino acids").get(k[1]))), key(smiles(Sequence.smiles(Sequence.parse(k[0])))), k[1]);
    }

    @Test
    void bridgesAndCycles() throws Exception {
        // Oxytocin, C43H66N12O12S2
        List<String> r = Sequence.parse("CYIQNCPLG");
        Page p = Sequence.structure(r, "H", "NH2", false, List.of(new int[]{1, 6}));
        assertEquals("C43H66N12O12S2", Chem.sum(p).text());
        Page l = Sequence.labels(r, "H", "NH2", false, List.of(new int[]{1, 6}), 5);
        assertEquals("C43H66N12O12S2", Chem.sum(l).text());
        assertEquals("C43H66N12O12S2", Chem.sum(reload(l)).text());
        assertThrows(IllegalArgumentException.class, () -> Sequence.labels(r, "H", "OH", false, List.of(new int[]{1, 2}), 5));
        // Gramicidin S, cyclo(VOLfP)2 with lysine instead of ornithine: twelve atoms heavier by two CH2
        Page c = Sequence.structure(Sequence.parse("GGGG"), "H", "OH", true, List.of());
        assertEquals("C8H12N4O4", Chem.sum(c).text());
    }

    @Test
    void groupsAndArrangement() {
        Page p = new Page();
        for (double x : new double[]{0, 10, 50}) p.figs.add(new Fig(Fig.Kind.RECT, x, 0, x + 5, 5));
        p.selectAll(true);
        Ops.distribute(p, true);
        assertEquals(25, p.figs.get(1).frame().x, 1e-6);
        p.figs.get(2).sel = false;
        Ops.group(p);
        p.selectAll(false);
        p.figs.get(0).sel = true;
        Ops.selectGroups(p);
        assertTrue(p.figs.get(1).sel && !p.figs.get(2).sel);
        // A pasted copy is a group of its own.
        p.append(p.copySelected(), false);
        assertNotEquals(p.figs.get(0).gid, p.figs.get(3).gid);
        Ops.ungroup(p);
        assertEquals(0, p.figs.get(1).gid);
    }

    @Test
    void linesJoin() {
        Page p = new Page();
        p.figs.add(new Fig(Fig.Kind.LINE, 0, 0, 10, 0));
        p.figs.add(new Fig(Fig.Kind.LINE, 20, 10, 10, 0));
        p.selectAll(true);
        assertTrue(Ops.connect(p));
        assertEquals(1, p.figs.size());
        assertEquals(3, p.figs.get(0).pts.size());
        Fig e = new Fig(Fig.Kind.ELLIPSE, 0, 0, 10, 6);
        e.sel = true;
        p.figs.set(0, e);
        assertEquals(1, Ops.toPolyline(p));
        assertEquals(Fig.Kind.POLYGON, e.kind);
        assertEquals(10, e.bounds().getWidth(), 0.5);
    }

    @Test
    void bracketsCutTheBond() throws Exception {
        Page p = smiles("CCCC");
        p.atoms.get(1).sel = p.atoms.get(2).sel = true;
        Fig f = Ops.enclose(p, Fig.Bracket.SQUARE, "n", "ht");
        assertEquals("ht", reload(p).figs.get(0).above);
        double lo = Math.min(p.atoms.get(0).x, p.atoms.get(3).x), hi = Math.max(p.atoms.get(0).x, p.atoms.get(3).x);
        assertTrue(f.frame().x > lo && f.frame().getMaxX() < hi);
    }

    @Test
    void shapesDraw() throws Exception {
        for (var e : Shapes.ALL.entrySet()) {
            Page p = e.getValue().get();
            assertFalse(p.isEmpty());
            assertTrue(FileIO.png(p, new Painter(), 72, false).length > 100, e.getKey());
            reload(p);
        }
    }

    @Test
    void searching(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Files.createDirectories(dir.resolve("sub"));
        Files.write(dir.resolve("a.mbd"), FileIO.toBytes(List.of(smiles("CCO"), smiles("Cc1ccccc1")), 210, 297, 12.7));
        Files.writeString(dir.resolve("sub/list.smi"), "c1ccccc1O phenol\nCCN\nOc1ccccc1C cresol\nnonsense((\n");
        Files.writeString(dir.resolve("two.sdf"), Chem.molfile(Chem.selection(smiles("CCCl"))) + "$$$$\n" + Chem.molfile(Chem.selection(smiles("Brc1ccccc1"))) + "$$$$\n");
        Files.writeString(dir.resolve("broken.mol"), "this is not a molfile");
        assertEquals(Set.of("a.mbd 2", "list.smi 1", "list.smi 3", "two.sdf 2"), found("c1ccccc1", false, dir, true, null));
        assertEquals(Set.of("a.mbd 2", "two.sdf 2"), found("c1ccccc1", false, dir, false, null));
        assertEquals(Set.of("list.smi 1"), found("Oc1ccccc1", true, dir, true, null));
        assertEquals(Set.of("a.mbd 1"), found("CO", false, dir, false, null));
        // Halogen and hetero atom queries, any bond
        assertEquals(Set.of("two.sdf 1", "two.sdf 2"), found("CF", false, dir, true, p -> label(find(p, "F"), "X")));
        assertEquals(Set.of("a.mbd 1", "list.smi 1", "list.smi 2", "list.smi 3"), found("CF", false, dir, true, p -> label(find(p, "F"), "[N,O]")));
        assertEquals(Set.of("a.mbd 2", "list.smi 1", "list.smi 3", "two.sdf 2"), found("CCCC", false, dir, true, p -> p.bonds.forEach(b -> b.query = "ring")));
    }

    static void label(Atom a, String s) {
        a.sym = s;
        a.label = true;
    }

    private Set<String> found(String q, boolean exact, Path dir, boolean deep, java.util.function.Consumer<Page> change) throws Exception {
        Page p = smiles(q);
        if (change != null) change.accept(p);
        Set<String> s = new TreeSet<>();
        var r = new Search(p, exact).run(dir, deep, () -> false, h -> s.add(h.file().getName() + " " + h.page()), f -> { });
        assertEquals(1, r.unreadable().size(), r.unreadable().toString());
        return s;
    }

    @Test
    void arrowsGoRoundTheButtonsOfARow() {
        javax.swing.JPanel p = new javax.swing.JPanel(null);
        javax.swing.JButton[] b = new javax.swing.JButton[5];
        for (int i = 0; i < b.length; i++) {
            p.add(b[i] = new javax.swing.JButton());
            b[i].setBounds(i < 4 ? 300 - 100 * i : 0, i < 4 ? 0 : 50, 80, 25);
        }
        b[1].setEnabled(false);
        // From the left: 3, 2, 0; one is disabled and the last is in another row.
        assertSame(b[2], Dialogs.neighbour(b[3], 1));
        assertSame(b[0], Dialogs.neighbour(b[2], 1));
        assertSame(b[3], Dialogs.neighbour(b[0], 1));
        assertSame(b[0], Dialogs.neighbour(b[3], -1));
        assertSame(b[4], Dialogs.neighbour(b[4], 1));
    }

    @Test
    void damagedSearchPathIsHarmless() throws Exception {
        java.nio.file.Path d = java.nio.file.Files.createTempDirectory("molboard"), f = d.resolve("tool" + (Settings.WINDOWS ? ".exe" : ""));
        java.nio.file.Files.write(f, new byte[1]);
        f.toFile().setExecutable(true);
        try {
            assertEquals(f, Settings.program(java.util.List.of("", "a\0b", "\"" + d + "\""), "missing", "tool"));
            assertNull(Settings.program(java.util.List.of(d.toString()), "missing"));
        } finally {
            java.nio.file.Files.delete(f);
            java.nio.file.Files.delete(d);
        }
    }
}
