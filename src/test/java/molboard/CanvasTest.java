package molboard;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Drives the canvas with real mouse and key events; coordinates are millimetres. */
class CanvasTest {
    String label = "COOH";
    Canvas c;
    int mods;

    @BeforeEach
    void setUp() {
        c = new Canvas(new Doc(), new Canvas.Host() {
            public void toolChanged() { }

            public void documentChanged() { }

            public void selectionChanged() { }

            public String askLabel(String s) {
                return label;
            }

            public void editProperties(Atom a) { }

            public void showProperties() { }
        });
        c.setSize(c.getPreferredSize());
    }

    void send(int id, double x, double y, int button, int clicks) {
        int m = mods | (button == 3 ? InputEvent.BUTTON3_DOWN_MASK : button == 1 && id != MouseEvent.MOUSE_RELEASED ? InputEvent.BUTTON1_DOWN_MASK : 0);
        c.dispatchEvent(new MouseEvent(c, id, 0, m, (int) Math.round((x + c.left) * c.zoom), (int) Math.round((y + c.top) * c.zoom), clicks, false, button));
        c.paint(new BufferedImage(1200, 1500, BufferedImage.TYPE_INT_RGB).createGraphics());
    }

    /** The area that can be scrolled to follows what lies next to the page, and the page stays in place on the screen. */
    @Test
    void roomNextToThePage() {
        javax.swing.JScrollPane s = new javax.swing.JScrollPane(c);
        s.setSize(400, 300);
        s.doLayout();
        c.setZoom(5);
        s.validate();
        var v = s.getViewport();
        int width = c.getPreferredSize().width, height = c.getPreferredSize().height;
        v.setViewPosition(new java.awt.Point(100, 200));
        double x = c.toMmX(100), y = c.toMmY(200);
        c.edit(() -> c.page().atoms.add(new Atom("C", c.doc().width + 50, 100)));
        assertEquals(width + (50 + 40 - Canvas.PAD) * 5, c.getPreferredSize().width, 1.01);
        assertEquals(height, c.getPreferredSize().height);
        c.edit(() -> c.page().atoms.add(new Atom("C", -30, -20)));
        assertEquals(70, c.left);
        assertEquals(60, c.top);
        assertEquals(x, c.toMmX(v.getViewPosition().x), 0.21);
        assertEquals(y, c.toMmY(v.getViewPosition().y), 0.21);
        c.setTool(Tool.SELECT);
        click(-30, -20);
        assertTrue(c.page().atoms.get(1).sel, "what lies there can be clicked");
        c.undo(false);
        c.undo(false);
        assertEquals(width, c.getPreferredSize().width);
        assertEquals(x, c.toMmX(v.getViewPosition().x), 0.21);
        assertEquals(y, c.toMmY(v.getViewPosition().y), 0.21);
    }

    /** Java refuses to make an event of the button 4 without a screen. */
    private MouseEvent button(int id, int keys, int button) {
        return new MouseEvent(c, id, 7, keys, 11, 12, 1, false, 0) {
            @Override
            public int getButton() {
                return button;
            }
        };
    }

    @Test
    void swipesSideways() {
        var w = (java.awt.event.MouseWheelEvent) Swipe.translate(button(MouseEvent.MOUSE_PRESSED, 0, 4));
        assertEquals(-1, w.getWheelRotation());
        assertTrue(w.isShiftDown());
        assertEquals(11, w.getX());
        assertEquals(1, ((java.awt.event.MouseWheelEvent) Swipe.translate(button(MouseEvent.MOUSE_PRESSED, 0, 5))).getWheelRotation());
        assertNull(Swipe.translate(button(MouseEvent.MOUSE_RELEASED, 0, 5)));
        assertNull(Swipe.translate(button(MouseEvent.MOUSE_PRESSED, InputEvent.CTRL_DOWN_MASK, 5)));
        for (int b : new int[]{1, 2, 3, 6, 7}) {
            MouseEvent e = button(MouseEvent.MOUSE_PRESSED, 0, b);
            assertSame(e, Swipe.translate(e));
        }
        assertSame(w, Swipe.translate(w));

        Swipe.Lock l = new Swipe.Lock();
        assertTrue(l.allows(false, 1, 1000));
        assertFalse(l.allows(true, 1, 1020), "a shaky finger");
        assertTrue(l.allows(false, 1, 1040));
        assertFalse(l.allows(true, -1, 1060));
        assertFalse(l.allows(true, -1, 1080));
        assertTrue(l.allows(true, -1, 1100), "it really turned");
        assertTrue(l.allows(true, -1, 1120));
        assertTrue(l.allows(false, 1, 1500), "a new movement");
    }

    void click(double x, double y) {
        send(MouseEvent.MOUSE_MOVED, x, y, 0, 0);
        send(MouseEvent.MOUSE_PRESSED, x, y, 1, 1);
        send(MouseEvent.MOUSE_RELEASED, x, y, 1, 1);
    }

    void click(Atom a) {
        click(a.x, a.y);
    }

    void click(Bond b) {
        click((b.a.x + b.b.x) / 2, (b.a.y + b.b.y) / 2);
    }

    void right() {
        send(MouseEvent.MOUSE_PRESSED, 5, 5, 3, 1);
        send(MouseEvent.MOUSE_RELEASED, 5, 5, 3, 1);
    }

    void drag(double x0, double y0, double x1, double y1) {
        send(MouseEvent.MOUSE_PRESSED, x0, y0, 1, 1);
        for (int i = 1; i <= 5; i++) send(MouseEvent.MOUSE_DRAGGED, x0 + (x1 - x0) * i / 5, y0 + (y1 - y0) * i / 5, 1, 1);
        send(MouseEvent.MOUSE_RELEASED, x1, y1, 1, 1);
    }

    void key(int code, char ch) {
        var e = new KeyEvent(c, KeyEvent.KEY_PRESSED, 0, mods, code, ch);
        for (var l : c.getKeyListeners()) l.keyPressed(e);
    }

    Atom atom(int i) {
        return c.page().atoms.get(i);
    }

    Bond bond(int i) {
        return c.page().bonds.get(i);
    }

    String formula() throws Exception {
        return ChemTest.formula(c.page());
    }

    @Test
    void drawEthanolByClicking() throws Exception {
        click(50, 50);
        assertEquals("CH4", formula());
        click(atom(0));
        click(atom(1));
        assertEquals("C3H8", formula());
        key(KeyEvent.VK_O, 'o');
        click(atom(2));
        assertEquals("C2H6O", formula());
        double t = Math.abs(Ops.angle(atom(1), atom(0)) - Ops.angle(atom(1), atom(2)));
        assertEquals(120, Math.toDegrees(Math.min(t, 2 * Math.PI - t)), 0.01);
    }

    @Test
    void bondOrderCyclesAndKeysSetIt() {
        drag(50, 50, 56, 50);
        assertEquals(Look.base.bond, bond(0).length(), 1e-6);
        for (int o : new int[]{2, 3, 1}) {
            click(bond(0));
            assertEquals(o, bond(0).order);
        }
        key(KeyEvent.VK_3, '3');
        assertEquals(3, bond(0).order);
    }

    @Test
    void shiftFreesLengthAndAngle() {
        mods = InputEvent.SHIFT_DOWN_MASK;
        drag(50, 50, 61, 53);
        assertEquals(Math.hypot(11, 3), bond(0).length(), 0.2);
    }

    @Test
    void draggingBetweenAtomsConnectsThem() {
        click(50, 50);
        click(70, 50);
        drag(50, 50, 70, 50);
        assertEquals(2, c.page().atoms.size());
        assertEquals(1, c.page().bonds.size());
    }

    @Test
    void stereoBonds() {
        drag(50, 50, 56, 50);
        c.setTool(Tool.UP);
        click(bond(0));
        assertEquals(Bond.Style.UP, bond(0).style);
        Atom a = bond(0).a;
        click(bond(0));
        assertSame(a, bond(0).b);
        c.setTool(Tool.DOWN);
        click(bond(0));
        assertEquals(Bond.Style.DOWN, bond(0).style);
    }

    @Test
    void continuousDrawing() throws Exception {
        right();
        assertEquals(Tool.CONTINUOUS, c.tool);
        click(50, 50);
        click(56, 50);
        click(62, 54);
        click(atom(0));
        assertEquals("C3H6", formula());
        right();
        assertEquals(Tool.DRAW, c.tool);
    }

    @Test
    void chainsAndUndo() throws Exception {
        c.setTool(Tool.CHAIN);
        drag(30, 50, 30 + Look.base.bond * Math.cos(Math.PI / 6) * 7, 50);
        assertEquals("C8H18", formula());
        c.undo(false);
        assertTrue(c.page().isEmpty());
        c.undo(true);
        assertEquals("C8H18", formula());
    }

    @Test
    void templatesOnAtomBondAndEmptySpace() throws Exception {
        c.setTemplate(Template.ring(6, true));
        click(60, 60);
        assertEquals("C6H6", formula());
        click(bond(0));
        assertEquals("C10H8", formula());
        c.setTemplate(Template.fromSmiles("COOH", Labels.SMILES.get("COOH")));
        Atom free = c.page().atoms.stream().filter(a -> a.bonds.size() == 2).findFirst().orElseThrow();
        click(free);
        assertEquals("C11H8O2", formula());
        right();
        assertEquals(Tool.SELECT, c.tool);
    }

    @Test
    void selectMoveCopyRotateDelete() throws Exception {
        c.setTemplate(Template.ring(6, false));
        click(60, 60);
        c.setTool(Tool.SELECT);
        drag(45, 45, 75, 75);
        assertEquals(6, c.page().selectedAtoms().size());
        double x = atom(0).x;
        drag(atom(0).x, atom(0).y, atom(0).x + 20, atom(0).y);
        assertEquals(x + 20, atom(0).x, 0.3);
        mods = InputEvent.CTRL_DOWN_MASK;
        drag(atom(0).x, atom(0).y, atom(0).x, atom(0).y + 40);
        mods = 0;
        assertEquals(12, c.page().atoms.size());
        c.setTool(Tool.ROTATE);
        drag(atom(6).x, atom(6).y, atom(6).x + 8, atom(6).y + 3);
        for (Bond b : c.page().bonds) assertEquals(Look.base.bond, b.length(), 1e-6);
        key(KeyEvent.VK_DELETE, (char) 127);
        assertEquals(6, c.page().atoms.size());
    }

    @Test
    void lassoSelects() {
        click(50, 50);
        click(100, 50);
        c.setTool(Tool.SELECT);
        c.lasso = true;
        send(MouseEvent.MOUSE_PRESSED, 40, 40, 1, 1);
        for (double[] p : new double[][]{{60, 40}, {60, 60}, {40, 60}, {40, 41}}) send(MouseEvent.MOUSE_DRAGGED, p[0], p[1], 1, 1);
        send(MouseEvent.MOUSE_RELEASED, 40, 41, 1, 1);
        assertTrue(atom(0).sel);
        assertFalse(atom(1).sel);
    }

    @Test
    void droppingAnAtomOnAnotherJoinsThem() throws Exception {
        drag(50, 50, 55, 50);
        drag(70, 50, 75, 50);
        c.setTool(Tool.SELECT);
        drag(atom(2).x, atom(2).y, atom(1).x, atom(1).y);
        assertEquals("C3H8", formula());
    }

    @Test
    void chargesRadicalsLabelsNumbers() throws Exception {
        key(KeyEvent.VK_N, 'n');
        click(50, 50);
        c.setTool(Tool.CHARGE_UP);
        click(atom(0));
        assertEquals("H4N (1+)", formula());
        right();
        click(atom(0));
        assertEquals("H3N", formula());
        c.setTool(Tool.RADICAL);
        click(atom(0));
        assertEquals(2, Elements.hydrogens(atom(0)));
        c.setTool(Tool.LABEL);
        click(80, 80);
        assertTrue(atom(1).label);
        c.setTool(Tool.NUMBER);
        click(atom(0));
        click(atom(1));
        assertEquals("2", atom(1).number);
    }

    @Test
    void eraserAndSingleUndo() {
        drag(50, 50, 56, 50);
        c.setTool(Tool.ERASE);
        click(bond(0));
        assertEquals(0, c.page().bonds.size());
        assertEquals(2, c.page().atoms.size());
        c.undo(false);
        assertEquals(1, c.page().bonds.size());
    }

    @Test
    void figuresAndText() {
        c.setTool(Tool.ARROW);
        click(50, 50);
        drag(50, 70, 90, 70.5);
        assertEquals(2, c.page().figs.size());
        assertEquals(c.page().figs.get(1).pts.get(0).y, c.page().figs.get(1).pts.get(1).y, 1e-6);
        c.setTool(Tool.POLYLINE);
        click(20, 100);
        click(30, 110);
        click(40, 100);
        right();
        assertEquals(3, c.page().figs.get(2).pts.size());
        c.setTool(Tool.TEXT);
        click(60, 120);
        c.textEditor().setText("H_{2}O");
        c.finishText();
        assertEquals("H_{2}O", c.page().figs.get(3).text);
        c.setTool(Tool.SELECT);
        click(c.page().figs.get(3).frame().getCenterX(), c.page().figs.get(3).frame().getCenterY());
        assertTrue(c.page().figs.get(3).sel);
    }

    @Test
    void resizeByHandle() {
        c.setTool(Tool.RECT);
        drag(50, 50, 70, 60);
        c.setTool(Tool.SELECT);
        click(50, 55);
        drag(72.5, 62.5, 92.5, 72.5);
        assertEquals(40, c.page().figs.get(0).frame().width, 0.6);
    }

    @Test
    void draggingWithoutMovingLeavesHistoryAlone() {
        click(50, 50);
        c.setTool(Tool.SELECT);
        long r = c.doc().revision;
        click(atom(0));
        assertEquals(r, c.doc().revision);
    }

    @Test
    void rGroupsWithIndices() throws Exception {
        drag(50, 50, 56, 50);
        c.setTool(Tool.RGROUP);
        c.rGroup = "Ar";
        click(atom(0));
        assertTrue(atom(0).label);
        assertEquals(0, Elements.charge(atom(0)));
        c.autoR = true;
        click(atom(1));
        click(80, 80);
        assertEquals("R1", atom(1).sym);
        assertEquals("R2", atom(2).sym);
        assertEquals("R^{12}", Labels.markup("R12"));
        assertEquals("CF3", Labels.markup("CF3"));
        assertEquals("R2", FileIO.fromBytes(FileIO.toBytes(c.doc())).page().atoms.get(2).sym);
    }

    @Test
    void curvedArrows() throws Exception {
        c.setTool(Tool.ARC);
        for (double k : new double[]{0.15, -0.5, 0.9}) {
            c.arcAuto = false;
            c.arcBend = k;
            c.arcHead = k < 0 ? Fig.Head.HALF : Fig.Head.END;
            drag(50, 50, 80, 60);
            Fig f = c.page().figs.get(c.page().figs.size() - 1);
            assertEquals(k, f.bend(), 1e-9);
            assertEquals(c.arcHead, f.head);
            f.setBend(0.3);
            assertEquals(0.3, f.bend(), 1e-9);
        }
        assertEquals(Fig.Head.HALF, FileIO.fromBytes(FileIO.toBytes(c.doc())).page().figs.get(1).head);
        // Electron-pushing arrows are not reaction arrows.
        assertThrows(IllegalArgumentException.class, () -> Reaction.read(c.page()));
    }

    @Test
    void penAndNumberingOptions() {
        c.penWidth = 0.8;
        c.penDashed = true;
        c.setTool(Tool.RECT);
        drag(50, 50, 80, 60);
        assertEquals(0.8, c.page().figs.get(0).width);
        assertTrue(c.page().figs.get(0).dashed);
        c.setTool(Tool.DRAW);
        click(120, 50);
        c.firstNumber = 7;
        c.numberPrefix = "C";
        c.setTool(Tool.NUMBER);
        click(atom(0));
        assertEquals("C7", atom(0).number);
    }

    @Test
    void mapping() {
        click(50, 50);
        click(90, 50);
        c.setTool(Tool.MAP);
        drag(50, 50, 90, 50);
        assertEquals(1, atom(0).map);
        assertEquals(1, atom(1).map);
    }

    void draw(String smiles, double x, double y) throws Exception {
        Page p = Chem.fromSmiles(smiles);
        var b = p.bounds(false);
        p.transform(java.awt.geom.AffineTransform.getTranslateInstance(x - b.getCenterX(), y - b.getCenterY()), false);
        c.page().append(p, false);
        c.changed();
    }

    @Test
    void groupedObjectsMoveTogetherInDrawMode() throws Exception {
        draw("CCO", 60, 60);
        Fig r = new Fig(Fig.Kind.RECT, 100, 50, 120, 70);
        r.fill = java.awt.Color.WHITE;
        c.page().figs.add(r);
        c.page().selectAll(true);
        Ops.group(c.page());
        c.page().selectAll(false);
        c.drawMode = true;
        c.setTool(Tool.SELECT);
        double x = c.page().atoms.get(0).x;
        drag(110, 60, 120, 60);
        assertEquals(110, c.page().figs.get(0).frame().x, 0.3);
        assertEquals(x + 10, c.page().atoms.get(0).x, 0.3);
    }

    @Test
    void cornerHandleScalesTextAndUndoRestoresIt() throws Exception {
        draw("CCCCO", 60, 60);
        c.page().selectAll(true);
        c.setTool(Tool.SELECT);
        var b = c.page().bounds(true);
        double w = b.getWidth();
        drag(b.getMaxX() + 2.5, b.getMaxY() + 2.5, b.getMaxX() + 2.5 + w, b.getMaxY() + 2.5 + b.getHeight());
        double k = c.page().bounds(true).getWidth() / w;
        assertTrue(k > 1.8, "" + k);
        assertEquals(Look.base.size * k, Look.of(c.page().atoms.get(0)).size, 1e-6);
        assertEquals(Look.base.line * k, Look.of(c.page().bonds.get(0)).line, 1e-6);
        c.undo(false);
        assertEquals(Look.base.size, Look.of(c.page().atoms.get(0)).size, 1e-6);
    }

    @Test
    void newBondsLookLikeTheirNeighbours() throws Exception {
        draw("CC", 60, 60);
        Look l = Look.BUILT_IN.get("Slides and posters");
        c.page().atoms.forEach(a -> a.look = l);
        c.setTool(Tool.DRAW);
        c.setElement("C");
        click(c.page().atoms.get(1));
        assertEquals(l, c.page().bonds.get(1).look);
        assertEquals(l.bond, c.page().bonds.get(1).length(), 1e-6);
    }

    @Test
    void stereoToolAndFailedClicksLeaveNoUndoStep() throws Exception {
        draw("CC(O)(F)Cl", 60, 60);
        c.setTool(Tool.STEREO);
        click(c.page().atoms.get(1));
        assertEquals("R", Chem.descriptors(c.page()).get(c.page().atoms.get(1)));
        assertTrue(c.doc().stereoLabels);
        c.undo(false);
        assertFalse(c.doc().canUndo());
        click(c.page().atoms.get(0));
        assertFalse(c.doc().canUndo());
        assertEquals(5, c.page().atoms.size());
    }

    @Test
    void formatToolCopiesTheStyle() throws Exception {
        draw("CC", 40, 60);
        draw("CCO", 100, 60);
        Look l = Look.BUILT_IN.get("Thesis");
        c.page().atoms.get(0).look = c.page().atoms.get(1).look = c.page().bonds.get(0).look = l;
        c.setTool(Tool.FORMAT);
        click(c.page().atoms.get(0));
        click(c.page().atoms.get(3));
        for (Atom a : c.page().atoms) assertEquals(l, a.look);
        assertEquals(l.bond, c.page().bonds.get(2).length(), 0.1);
    }

    @Test
    void tableAndCallout() {
        c.setTool(Tool.TABLE);
        drag(30, 30, 90, 60);
        Fig t = c.page().figs.get(0);
        assertEquals(3, Painter.cells(t).length);
        assertEquals(3, Painter.cells(t)[2].length);
        assertEquals(60, t.frame().width, 0.5);
        c.setTool(Tool.CALLOUT);
        drag(30, 80, 70, 95);
        c.textEditor().setText("hello");
        c.finishText();
        Fig b = c.page().figs.get(1);
        assertEquals("hello", b.text);
        c.setTool(Tool.NODES);
        drag(b.pts.get(2).x, b.pts.get(2).y, 90, 120);
        assertEquals(90, c.page().figs.get(1).pts.get(2).x, 0.3);
        assertEquals(40, c.page().figs.get(1).frame().width, 0.5);
    }

    @Test
    void queryPairAndSpecialBonds() throws Exception {
        draw("CCO", 60, 60);
        c.setTool(Tool.QUERY);
        c.query = "ring";
        click(c.page().bonds.get(0));
        assertEquals("ring", c.page().bonds.get(0).query);
        click(c.page().bonds.get(0));
        assertEquals("", c.page().bonds.get(0).query);
        c.setTool(Tool.PAIR);
        click(c.page().atoms.get(2));
        click(c.page().atoms.get(2));
        assertEquals(2, c.page().atoms.get(2).lonePairs);
        c.setTool(Tool.DASHED);
        click(c.page().bonds.get(0));
        assertEquals(Bond.Style.DASHED, c.page().bonds.get(0).style);
        c.setTool(Tool.SCISSORS);
        click(c.page().bonds.get(1));
        assertEquals(3, c.page().figs.size());
    }

    @Test
    void textBoxIsDrawnAndWidenedByItsSide() {
        c.setTool(Tool.TEXT);
        drag(30, 40, 60, 48);
        c.textEditor().setText("this text is long enough to be broken");
        c.finishText();
        c.setTool(Tool.SELECT);
        Fig f = c.page().figs.get(0);
        assertEquals(30, f.frame().width, 0.5);
        int rows = Rich.layout(f, 0).rows.size();
        assertTrue(rows > 1);
        var r = f.frame();
        click(r.getCenterX(), r.y + 2);
        double y = r.getCenterY();
        drag(r.getMaxX() + 2.5, y, r.getMaxX() + 42.5, y);
        f = c.page().figs.get(0);
        assertTrue(f.frame().width > 60);
        assertEquals(4.2, f.fontSize, 1e-9);
        assertTrue(Rich.layout(f, 0).rows.size() < rows);
        assertEquals(30, f.frame().x, 0.5);
    }

    @Test
    void onlyTheLastBackgroundResultCounts() throws Exception {
        Latest<Integer> l = new Latest<>();
        List<Integer> got = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        var ran = new java.util.concurrent.atomic.AtomicInteger();
        var end = new java.util.concurrent.CountDownLatch(1);
        javax.swing.SwingUtilities.invokeAndWait(() -> {
            for (int i = 0; i < 50; i++) {
                int k = i;
                l.ask(() -> {
                    ran.incrementAndGet();
                    if (k == 0) throw new IllegalStateException("on purpose");
                    return k;
                }, v -> {
                    got.add(v);
                    end.countDown();
                });
            }
        });
        assertTrue(end.await(10, java.util.concurrent.TimeUnit.SECONDS));
        assertEquals(List.of(49), got);
        assertEquals(2, ran.get());
    }

    @Test
    void symbolsGoIntoTheText() {
        c.insertSymbol("Δ");
        c.insertSymbol("H");
        c.finishText();
        assertEquals("ΔH", c.page().figs.get(0).text);
    }

    static Page mol(String smiles) throws Exception {
        return Chem.fromSmiles(smiles);
    }

    String smiles() throws Exception {
        c.page().selectAll(false);
        return Chem.smiles(Chem.selection(c.page()));
    }

    Atom rightEnd() {
        return c.page().atoms.stream().max(java.util.Comparator.comparingDouble(a -> a.x)).orElseThrow();
    }

    static String canonical(String s) throws Exception {
        return Chem.smiles(Chem.selection(mol(s)));
    }

    /** Clicks so that atom i of the pasted structure comes close to the given point. */
    void pasteAt(Page p, int i, double x, double y) {
        // The rest of the structure points to the right, away from the chain.
        if (p.atoms.get(i).x > p.bounds(false).getCenterX()) p.transform(java.awt.geom.AffineTransform.getScaleInstance(-1, 1), false);
        c.place(p);
        var b = p.bounds(false);
        double dx = p.atoms.get(i).x - b.getCenterX(), dy = p.atoms.get(i).y - b.getCenterY();
        click(x - dx + 0.5, y - dy - 0.4);
    }

    @Test
    void pastedStructureWaitsForTheClick() throws Exception {
        c.place(mol("CCO"));
        send(MouseEvent.MOUSE_MOVED, 80, 80, 0, 0);
        assertTrue(c.page().isEmpty());
        assertFalse(c.doc().canUndo());
        c.setTool(Tool.SELECT);
        click(80, 80);
        assertTrue(c.page().isEmpty());
        c.place(mol("CCO"));
        click(80, 80);
        assertEquals(3, c.page().atoms.size());
        assertEquals(80, c.page().bounds(false).getCenterX(), 0.3);
        assertTrue(c.page().atoms.stream().allMatch(a -> a.sel));
        assertEquals(Tool.SELECT, c.tool);
        c.undo(false);
        assertTrue(c.page().isEmpty());
    }

    @Test
    void pastedAtomJoinsTheOneItCovers() throws Exception {
        draw("CCCC", 60, 60);
        Atom end = rightEnd();
        pasteAt(mol("Cc1ccccc1"), 0, end.x, end.y);
        assertEquals(canonical("CCCCc1ccccc1"), smiles());
        c.undo(false);
        assertEquals(canonical("CCCC"), smiles());
        // A hetero atom replaces the carbon it lands on.
        end = rightEnd();
        pasteAt(mol("OC(C)=O"), 0, end.x, end.y);
        assertEquals(canonical("CCCOC(C)=O"), smiles());
    }

    @Test
    void shiftKeepsThePastedStructureApart() throws Exception {
        draw("CCCC", 60, 60);
        Atom end = rightEnd();
        mods = InputEvent.SHIFT_DOWN_MASK;
        pasteAt(mol("Cc1ccccc1"), 0, end.x, end.y);
        assertEquals(11, c.page().atoms.size());
        assertEquals(2, c.page().components(c.page().atoms).size());
    }

    @Test
    void pastedRingsFuse() throws Exception {
        for (String[] t : new String[][]{{"c1ccccc1", "c1ccccc1", "c1ccc2ccccc2c1"}, {"C1CCCCC1", "c1ccccc1", "C1CCc2ccccc2C1"}, {"c1ccccc1", "C1CCCCC1", "C1CCc2ccccc2C1"}}) {
            setUp();
            draw(t[0], 60, 60);
            for (Bond b : java.util.List.copyOf(c.page().bonds)) {
                setUp();
                draw(t[0], 60, 60);
                Bond on = c.page().bonds.get(0);
                int at = c.page().bonds.size();
                Page add = mol(t[1]);
                // Shift by a ring width, so that two bonds nearly coincide.
                Page r = c.page();
                double cx = r.bounds(false).getCenterX(), cy = r.bounds(false).getCenterY(), mx = (on.a.x + on.b.x) / 2, my = (on.a.y + on.b.y) / 2;
                c.place(add);
                click(2 * mx - cx + 0.6, 2 * my - cy + 0.3);
                assertTrue(c.page().bonds.size() > at);
                assertEquals(10, c.page().atoms.size());
                assertTrue(c.page().atoms.stream().noneMatch(Elements::overloaded));
                assertEquals(canonical(t[2]), smiles());
                break;
            }
        }
    }

    @Test
    void joiningTakesTheStyleAndSizeOfTheTarget() throws Exception {
        draw("CCCC", 80, 80);
        Look l = Look.BUILT_IN.get("Slides and posters");
        c.page().atoms.forEach(a -> a.look = l);
        c.page().bonds.forEach(b -> b.look = l);
        Ops.setBondLength(c.page(), c.page().atoms, l.bond);
        Atom end = rightEnd();
        pasteAt(mol("CCO"), 0, end.x, end.y);
        assertEquals(canonical("CCCCCO"), smiles());
        for (Atom a : c.page().atoms) assertEquals(l, a.look);
        for (Bond b : c.page().bonds) assertEquals(l.bond, b.length(), 0.3);
    }

    @Test
    void controlPlacesMoreAndTabKeepsTheConfiguration() throws Exception {
        c.place(mol("C[C@H](N)C(=O)O"));
        mods = InputEvent.CTRL_DOWN_MASK;
        click(40, 40);
        assertEquals(Tool.PASTE, c.tool);
        mods = 0;
        send(MouseEvent.MOUSE_MOVED, 100, 100, 0, 0);
        c.dispatchEvent(new KeyEvent(c, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_TAB, '\t'));
        c.dispatchEvent(new KeyEvent(c, KeyEvent.KEY_PRESSED, 0, 0, KeyEvent.VK_RIGHT, KeyEvent.CHAR_UNDEFINED));
        click(100, 100);
        assertEquals(12, c.page().atoms.size());
        String one = canonical("C[C@H](N)C(=O)O");
        assertEquals(java.util.List.of(one, one), java.util.List.of(smiles().split("\\.")));
    }

    @Test
    void picturesArePlacedOrDragged() throws Exception {
        BufferedImage im = new BufferedImage(200, 100, BufferedImage.TYPE_INT_RGB);
        c.place(Clip.picture(im, 254));
        click(100, 100);
        var f = c.page().figs.get(0).frame();
        assertEquals(20, f.width, 0.1);
        assertEquals(100, f.getCenterX(), 0.3);
        c.place(Clip.picture(im, 254));
        drag(30, 30, 90, 40);
        f = c.page().figs.get(1).frame();
        assertEquals(30, f.x, 0.3);
        assertEquals(60, f.width, 0.6);
        assertEquals(30, f.height, 0.3);
        c.drop(Clip.picture(im, 254), new java.awt.Point((int) ((50 + Canvas.PAD) * c.zoom), (int) ((200 + Canvas.PAD) * c.zoom)));
        assertEquals(200, c.page().figs.get(2).frame().getCenterY(), 0.3);
    }
}
