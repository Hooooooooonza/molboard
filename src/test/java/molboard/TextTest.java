package molboard;

import org.junit.jupiter.api.*;

import java.awt.Color;
import java.awt.Font;
import java.awt.datatransfer.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TextTest {
    private Canvas c;

    @BeforeEach
    void canvas() {
        Settings.smartText = true;
        c = new Canvas(new Doc(), new Canvas.Host() {
            public void toolChanged() { }

            public void documentChanged() { }

            public void selectionChanged() { }

            public String askLabel(String s) {
                return null;
            }

            public void editProperties(Atom a) { }

            public void showProperties() { }
        });
    }

    /** Text with lower indices as _x and upper ones as ^x. */
    private static String show(Rich r) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < r.marks.length; i++) b.append(r.marks[i].script() == 1 ? "_" : r.marks[i].script() == -1 ? "^" : "").append(r.text.charAt(i));
        return b.toString();
    }

    private static String smart(String s) {
        Smart.Fix f = Smart.fix(s);
        if (f == null) return s;
        StringBuilder b = new StringBuilder(s.substring(0, f.start()));
        for (int i = 0; i < f.text().length(); i++) b.append(f.script()[i] == 1 ? "_" : f.script()[i] == -1 ? "^" : "").append(f.text().charAt(i));
        return b + s.substring(f.end());
    }

    private TextEditor type(String s) {
        if (c.textEditor() == null) c.insertSymbol("");
        for (char x : s.toCharArray()) c.textEditor().replaceSelection(String.valueOf(x));
        return c.textEditor();
    }

    private Fig done() {
        c.finishText();
        return c.page().figs.get(c.page().figs.size() - 1);
    }

    @Test
    void recognisesFormulas() {
        String[][] t = {{"H2O", "H_2O"}, {"C6H12O6", "C_6H_1_2O_6"}, {"2H2O", "2H_2O"}, {"Ca(OH)2", "Ca(OH)_2"}, {"Al2(SO4)3", "Al_2(SO_4)_3"}, {"O2", "O_2"},
            {"CuSO4·5H2O", "CuSO_4·5H_2O"}, {"CH2Cl2/MeOH", "CH_2Cl_2/MeOH"}, {"(H2O)", "(H_2O)"}, {"v H2SO4,", "v H_2SO_4,"}, {"CO2-saturated", "CO_2-saturated"},
            {"Na+", "Na^+"}, {"Ca2+", "Ca^2^+"}, {"Fe3+", "Fe^3^+"}, {"Cl-", "Cl^-"}, {"NH4+", "NH_4^+"}, {"SO42-", "SO_4^2^-"}, {"SO4^2-", "SO_4^2^-"}, {"Cr2O72-", "Cr_2O_7^2^-"},
            {"HCO3-", "HCO_3^-"}, {"OH-", "OH^-"}, {"I3-", "I_3^-"}, {"[Fe(CN)6]3-", "[Fe(CN)_6]^3^-"}, {"[Cu(NH3)4]2+", "[Cu(NH_3)_4]^2^+"}, {"CH3-", "CH_3-"}, {"CO2(g)", "CO_2(g)"},
            {"Et2O", "Et_2O"}, {"PPh3", "PPh_3"}, {"(CH2)n", "(CH_2)_n"}, {"13C NMR", "^1^3C NMR"}, {"1H-NMR", "^1H-NMR"}, {"pKa", "pK_a"}, {"SN2", "S_N2"}, {"IC50", "IC_5_0"},
            {"10^-3", "10^-^3"}, {"x^2", "x^2"}, {"K_a", "K_a"}, {"k_cat", "k_c_a_t"}, {"->", "→"}, {"<=>", "⇌"}, {"Na+/K+", "Na^+/K^+"}, {"2H2+O2", "2H_2+O_2"}, {"Hg22+", "Hg_2^2^+"}};
        for (String[] x : t) assertEquals(x[1], smart(x[0]));
    }

    @Test
    void leavesOtherWordsAlone() {
        for (String s : new String[]{"C18", "B12", "1H-indole", "N-", "N,N-dimethyl", "COOH", "CO", "Co", "CYP2D6", "HSP90", "H1N1", "A4", "Table2", "obr.", "in", "25", "3.5", "a+b", "O-", "COX2", "-",
            "2-propanol", "I", "NaCl", "No", "snake_case_name", "15%", "PM10", "K2"}) assertEquals(s, smart(s));
        // Nothing takes long, whatever is written.
        assertTimeout(java.time.Duration.ofSeconds(2), () -> {
            for (String s : new String[]{"CO".repeat(29), "(".repeat(50), "CoCO".repeat(14) + "!", "C2".repeat(29) + "x", "(CH2)".repeat(11) + "?"}) smart(s);
        });
    }

    @Test
    void indicesWhileTyping() {
        TextEditor e = type("H2O ");
        assertEquals("H_2O ", show(e.rich()));
        e.undo();
        assertEquals("H2O ", show(e.rich()));
        e.redo();
        type("a CO2");
        assertEquals("H_2O a CO2", show(e.rich()));
        Fig f = done();
        assertEquals("H2O a CO2", f.text);
        assertEquals("H_2O a CO_2", show(Rich.of(f)));
        Settings.smartText = false;
        type("H2O ");
        assertEquals("H2O ", show(Rich.of(done())));
    }

    @Test
    void scriptsByHand() {
        TextEditor e = type("x");
        e.script(1);
        type("ab c");
        assertEquals("x_a_b c", show(e.rich()));
        type("^{2+}O_{2}!");
        assertEquals("x_a_b c^2^+O_2!", show(e.rich()));
        e.select(0, 1);
        e.script(-1);
        assertEquals("^x_a", show(e.rich()).substring(0, 4));
        e.script(-1);
        assertEquals("x_a", show(e.rich()).substring(0, 3));
    }

    @Test
    void formulaButton() {
        TextEditor e = type("C18 xx");
        e.select(0, 3);
        e.formula();
        assertEquals("C_1_8 xx", show(e.rich()));
        assertEquals("C18", e.getSelectedText());
        e.formula();
        assertEquals("C18 xx", show(e.rich()));
    }

    @Test
    void partsLookDifferentAndSurviveSaving() throws Exception {
        TextEditor e = type("one two three");
        e.select(4, 7);
        e.bold();
        e.format(m -> m.color(Color.RED).size(8).family(Font.SERIF));
        assertEquals(Boolean.TRUE, e.common(Rich.Mark::bold));
        e.selectAll();
        assertNull(e.common(Rich.Mark::bold));
        e.align(1);
        Fig f = done();
        assertEquals(3, f.spans.size());
        assertEquals(4.2, f.fontSize, 1e-9);
        assertEquals(8 * 1.2, f.frame().height, 1e-6);
        Fig g = FileIO.fromBytes(FileIO.toBytes(c.doc())).page().figs.get(0);
        assertEquals(Rich.of(f), Rich.of(g));
        assertEquals(1, g.align);
        // Resizing keeps the proportions, a change of the whole text reaches every part.
        g.transform(java.awt.geom.AffineTransform.getScaleInstance(2, 2));
        assertEquals(16, g.spans.get(1).mark().size(), 1e-9);
        g.style("family", Font.MONOSPACED);
        assertTrue(g.spans.stream().allMatch(s -> s.mark().family().equals(Font.MONOSPACED)));
        assertTrue(g.spans.get(1).mark().bold());
        Rich.retext(g, "one twooo three");
        assertEquals(5, g.spans.get(1).length());
        c.undo(false);
        assertTrue(c.page().figs.isEmpty());
    }

    @Test
    void uniformTextNeedsNoParts() {
        TextEditor e = type("abc");
        e.selectAll();
        e.italic();
        Fig f = done();
        assertTrue(f.italic);
        assertTrue(f.spans.isEmpty());
        // Opening and closing changes nothing.
        c.editText(f);
        boolean before = c.doc().canUndo();
        c.finishText();
        assertEquals(before, c.doc().canUndo());
        assertSame(f, c.page().figs.get(0));
    }

    @Test
    void oldMarkupStillWorks() {
        Fig f = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
        f.text = "SO_{4}^{2-} H2O";
        f.formula = true;
        assertEquals("SO_4^2^- H_2O", show(Rich.of(f)));
        double old = Text.width(f.text, f.fontSize, f.family, 0, true);
        assertEquals(old, Rich.layout(f, 0).width, 1e-6);
        c.page().figs.add(f);
        c.editText(f);
        c.textEditor().setCaretPosition(0);
        type("x");
        done();
        assertEquals("xSO4 2-".replace(" ", "") + " H2O", f.text);
        assertEquals("xSO_4^2^- H_2O", show(Rich.of(f)));
    }

    @Test
    void linesBreakInsideTheBox() {
        Fig f = new Fig(Fig.Kind.TEXT, 10, 10, 11, 11);
        f.text = "some words that do not fit";
        f.wrap = 25;
        Painter.fitText(f);
        var l = Rich.layout(f, 0);
        assertTrue(l.rows.size() >= 2);
        assertTrue(l.rows.stream().allMatch(r -> r.width() <= 25 + 1e-6));
        assertEquals(25, f.frame().width, 1e-9);
        assertEquals(l.height, f.frame().height, 1e-9);
        // Every character belongs to exactly one row and can be clicked.
        int at = 0;
        for (var r : l.rows) {
            assertEquals(at, r.from());
            at = r.next();
            for (int i = r.from(); i < r.to(); i++) assertEquals(i, l.index(l.x(i) + 0.01, r.top() + 0.1));
        }
        assertEquals(f.text.length(), at);
        f.text = "Donaudampfschifffahrtsgesellschaftskapitan";
        assertTrue(Rich.layout(f, 0).rows.stream().allMatch(r -> r.width() <= 25 + 1e-6));
    }

    @Test
    void undoGoesByWords() {
        TextEditor e = type("one two");
        e.undo();
        assertEquals("one", e.rich().text);
        e.undo();
        assertEquals("", e.rich().text);
        assertFalse(e.canUndo());
        e.redo();
        e.redo();
        assertEquals("one two", e.rich().text);
        e.align(2);
        e.undo();
        assertEquals(0, e.align());
    }

    @Test
    void fontStaysOnNewLinesAndAfterDeleting() {
        TextEditor e = type("");
        e.format(m -> m.family(Font.SERIF));
        type("a\n\nb");
        assertTrue(java.util.Arrays.stream(e.rich().marks).allMatch(m -> m.family().equals(Font.SERIF)));
        e.setText("");
        type("c");
        assertEquals(Font.SERIF, e.rich().marks[0].family());
    }

    @Test
    void colourOfLettersInACallout() {
        Fig f = new Fig(Fig.Kind.CALLOUT, 0, 0, 40, 20, 5, 30);
        f.text = "abc";
        c.page().figs.add(f);
        c.editText(f);
        c.textEditor().format(m -> m.color(Color.BLUE));
        c.finishText();
        assertNull(f.stroke);
        assertEquals(Color.BLUE, Rich.of(f).marks[0].color());
    }

    @Test
    void clipboardKeepsTheLook() throws Exception {
        Rich.Mark m = Rich.Mark.of(Fig.base);
        String word = "<html><head><style>b{x:y}</style></head><body><!--StartFragment--><p class=MsoNormal><span lang=CS>H<sub>2</sub>O &lt; <b>x</b></span></p>\n<p>a<span style='vertical-align:super'>2</span></p></body></html>";
        assertEquals("H_2O < x\na^2", show(TextClip.fromHtml(word, "H2O < x\na2", m)));
        assertTrue(TextClip.fromHtml(word, "H2O < x\na2", m).marks[6].bold());
        assertNull(TextClip.fromHtml(word, "something else", m));
        Rich r = new Rich("H2 & <x>\nz", new Rich.Mark[]{m, m.script(1), m, m, m, m.bold(true), m, m, m, m.italic(true)});
        assertEquals(r, TextClip.read(new TextClip(r), m, false));
        assertEquals(show(r), show(TextClip.fromHtml(TextClip.html(r), r.text, m)));
        assertEquals("H2 & <x>\nz", show(TextClip.read(new TextClip(r), m, true)));
        assertEquals("abc", TextClip.read(new StringSelection("abc"), m, false).text);
        // Pasted on the page, the text from another program keeps its indices as well.
        Transferable t = new Transferable() {
            public DataFlavor[] getTransferDataFlavors() {
                return new DataFlavor[]{DataFlavor.stringFlavor, DataFlavor.allHtmlFlavor};
            }

            public boolean isDataFlavorSupported(DataFlavor f) {
                return List.of(getTransferDataFlavors()).contains(f);
            }

            public Object getTransferData(DataFlavor f) {
                return f.equals(DataFlavor.stringFlavor) ? "water H2O here" : "water H<sub>2</sub>O here";
            }
        };
        assertEquals("water H_2O here", show(Rich.of(Clip.paste(t).figs.get(0))));
    }

    @Test
    void missingLettersComeFromAnotherFont() {
        assertTrue(Text.raw("⇌", Font.SERIF, 0).shape().getBounds2D().getWidth() > 0.1);
        assertEquals(4, Text.raw("a⇌b", Font.SERIF, 0).at().length);
    }

    private Fig arrow() {
        Fig f = new Fig(Fig.Kind.LINE, 50, 50, 90, 50);
        f.head = Fig.Head.END;
        c.page().figs.add(f);
        return f;
    }

    private void press(String action) {
        c.textEditor().getActionMap().get(action).actionPerformed(null);
    }

    @Test
    void arrowTextGoesDownWhileTyping() throws Exception {
        Fig f = arrow();
        c.noteTool();
        assertEquals(Slot.ABOVE, c.textEditor().slot);
        TextEditor e = type("H2SO4");
        assertEquals("H_2SO_4", show(e.rich()));
        type(", 80 °C, pH7");
        assertEquals("H_2SO_4, 80 °C, pH7", show(e.rich()));
        press("mb-next");
        assertEquals(Slot.BELOW, c.textEditor().slot);
        type("C12 NH4+ SO42- 2 h");
        assertEquals("C_1_2 NH_4^+ SO_4^2^- 2 h", show(c.textEditor().rich()));
        c.finishText();
        assertEquals("H2SO4, 80 °C, pH7", f.above);
        assertEquals("C_1_2 NH_4^+ SO_4^2^- 2 h", show(Slot.BELOW.rich(f)));
        assertEquals("H_2SO_4, 80 °C, pH7", show(Slot.ABOVE.rich(f)));
        // One step takes back one number, and it then stays as it was typed.
        c.editText(f, Slot.BELOW);
        c.textEditor().setText("");
        type("C1");
        c.textEditor().undo();
        type("8");
        assertEquals("C18", show(c.textEditor().rich()));
        c.finishText();
        assertEquals("C18", show(Slot.BELOW.rich(f)));
        Fig g = FileIO.fromBytes(FileIO.toBytes(c.doc())).page().figs.get(0);
        for (Slot s : Slot.notes(f)) assertEquals(s.rich(f), s.rich(g));
        assertEquals(f.above, g.above);
    }

    @Test
    void arrowTextOfOldFilesLooksTheSame() {
        Fig f = arrow();
        f.above = "H2SO4\nEtOH";
        f.below = "x^{2+}";
        assertEquals("H_2SO_4\nEtOH", show(Slot.ABOVE.rich(f)));
        // The last line stands just above the arrow, the first one just below it.
        double fs = f.fontSize * 0.8;
        var up = Slot.ABOVE.area(f, 0).getBounds2D();
        assertEquals(70, up.getCenterX(), 1e-6);
        assertEquals(50 - 1.6 - fs * 0.2, up.getMaxY() - fs * 0.25, 1e-6);
        var down = Slot.BELOW.area(f, 0).getBounds2D();
        assertEquals(50 + 1.6 + fs * 0.85, down.getMinY() + fs * 0.95, 1e-6);
        // Looking at it changes nothing.
        c.editText(f, Slot.ABOVE);
        c.finishText();
        assertFalse(c.doc().canUndo());
    }

    @Test
    void arrowTextsHaveTheirOwnLook() {
        Fig f = arrow();
        c.editText(f, Slot.ABOVE);
        type("abc");
        c.textEditor().selectAll();
        c.textEditor().format(m -> m.color(Color.RED).bold(true));
        c.finishText();
        assertNull(f.stroke);
        assertEquals(Color.RED, Slot.ABOVE.rich(f).marks[1].color());
        f.style("fontSize", 10.0);
        assertEquals(8, Slot.ABOVE.rich(f).marks[1].size(), 1e-9);
        Slot.ABOVE.retext(f, "abXc");
        assertTrue(Slot.ABOVE.rich(f).marks[2].bold());
        assertEquals("abXc", f.copy().above);
        assertEquals(f.aboveSpans, f.copy().aboveSpans);
    }

    @Test
    void textKeepsClearOfACurvedArrow() {
        Fig f = new Fig(Fig.Kind.ARC, 20, 50, 60, 50);
        f.head = Fig.Head.END;
        f.above = "up";
        f.below = "down";
        for (double k : new double[]{0.4, -0.4}) {
            f.setBend(k);
            assertFalse(f.path().intersects(Slot.ABOVE.area(f, 0).getBounds2D()));
            assertFalse(f.path().intersects(Slot.BELOW.area(f, 0).getBounds2D()));
        }
        java.util.Collections.swap(f.pts, 0, 1);
        for (double k : new double[]{0.4, -0.4}) {
            f.setBend(k);
            assertFalse(f.path().intersects(Slot.ABOVE.area(f, 0).getBounds2D()));
        }
    }

    @Test
    void bracketsAndTheirIndices() {
        Fig f = new Fig(Fig.Kind.BRACKETS, 20, 20, 50, 40);
        f.text = "n";
        c.page().figs.add(f);
        c.editText(f, Slot.INDEX);
        c.textEditor().setText("n+1");
        press("mb-next");
        type("ht");
        c.finishText();
        assertEquals("n+1", f.text);
        assertEquals("ht", f.above);
        assertTrue(Slot.INDEX.area(f, 0).getBounds2D().getMinX() > 50);
        assertEquals(20, f.frame().x, 1e-9);
    }

    @Test
    void cellsAreEditedInTheTable() throws Exception {
        Fig f = new Fig(Fig.Kind.TABLE, 20, 20, 60, 40);
        f.text = "a\tb\nc\td";
        c.page().figs.add(f);
        assertEquals(Slot.cell(1, 1), Slot.cellAt(f, 55, 38));
        assertNull(Slot.cellAt(f, 10, 10));
        c.editText(f, Slot.cell(0, 0));
        c.textEditor().setText("H2O\nx");
        press("mb-next");
        assertEquals("H2O x\tb\nc\td", f.text);
        c.textEditor().italic();
        press("mb-down");
        assertEquals("d", c.textEditor().rich().text);
        press("mb-next");
        type("new CO2 ");
        c.finishText();
        assertEquals("H2O x\tb\nc\td\nnew CO2 \t", f.text);
        assertEquals("new CO_2 ", show(Slot.cell(2, 0).rich(f)));
        assertTrue(Slot.cell(0, 1).rich(f).marks[0].italic());
        assertFalse(Slot.cell(1, 1).rich(f).marks[0].italic());
        Fig g = FileIO.fromBytes(FileIO.toBytes(c.doc())).page().figs.get(0);
        assertEquals(Rich.of(f), Rich.of(g));
        c.undo(false);
        assertTrue(c.page().figs.get(0).text.endsWith("d\n"));
    }

    @Test
    void curvedArrowsChooseTheFreeSide() throws Exception {
        // From one bond of benzene to the next one: it must not run over the atom between them.
        Page p = Chem.fromSmiles("c1ccccc1");
        for (List<Atom> r : p.rings()) for (int i = 0; i < 6; i++) {
            Atom a = r.get(i), b = r.get((i + 1) % 6), d = r.get((i + 2) % 6);
            for (int way = 0; way < 2; way++) {
                Fig f = way == 0 ? new Fig(Fig.Kind.ARC, (a.x + b.x) / 2, (a.y + b.y) / 2, (b.x + d.x) / 2, (b.y + d.y) / 2)
                        : new Fig(Fig.Kind.ARC, (b.x + d.x) / 2, (b.y + d.y) / 2, (a.x + b.x) / 2, (a.y + b.y) / 2);
                f.setBend(0.5 * Ops.bendSide(p, f, 0.5, 0));
                assertTrue(f.pts.get(2).distance(b.x, b.y) > a.dist(b.x, b.y) / 2, i + "/" + way);
            }
        }
        // On an empty page it bulges upwards, whichever way it was drawn.
        for (double[] q : new double[][]{{0, 0, 30, 0}, {30, 0, 0, 0}, {0, 10, 30, 0}}) {
            Fig f = new Fig(Fig.Kind.ARC, q);
            f.setBend(0.35 * Ops.bendSide(new Page(), f, 0.35, 0));
            assertTrue(f.pts.get(2).y < (q[1] + q[3]) / 2);
        }
        // Something above sends it below.
        Page over = new Page();
        Fig t = new Fig(Fig.Kind.TEXT, 5, -12, 25, -2);
        over.figs.add(t);
        Fig f = new Fig(Fig.Kind.ARC, 0, 0, 30, 0);
        assertEquals(-1, Ops.bendSide(over, f, 0.35, 0));
        assertTrue(c.arcAuto);
    }
}
