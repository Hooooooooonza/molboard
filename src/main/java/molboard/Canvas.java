package molboard;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/** The drawing area: shows the current page and turns mouse gestures into edits. */
final class Canvas extends JComponent {
    /** Things the canvas needs from the window around it. */
    interface Host {
        void toolChanged();

        void documentChanged();

        void selectionChanged();

        /** Asks for a group label; null when cancelled. */
        String askLabel(String current);

        /** Lets the user edit the object; returns after the dialog closes. */
        void editProperties(Atom a);

        void showProperties();

        /** Rows and columns of a new table; null when cancelled. */
        default int[] askTable() {
            return new int[]{3, 3};
        }

        /** Looks for the selected molecule in public databases. */
        default void lookUp() { }

        /** Lets the user edit the cells of a table. */
        default void editTable(Fig f) { }

        /** Makes a look the default for new structures. */
        default void setBase(Look l) {
            Look.setBase(l);
        }

        /** A text is being edited and its look at the caret may have changed; null when the editing ended. */
        default void textEditing(TextEditor e) { }

        /** Short message for the user. */
        default void tell(String s) { }
    }

    /** Desk visible around the sheet, mm. */
    static final double PAD = 6;
    /** Free space next to something that lies outside the page, and how far from the page it is followed. */
    private static final double ROOM = 40, FAR = 2000;
    /** What can be seen around the page, in mm: the usual edge, or as much as the things lying there need. */
    double left = PAD, top = PAD, right = PAD, bottom = PAD;

    private Doc doc;
    private final Host host;
    double zoom = 5;
    boolean lasso, drawMode;

    Tool tool = Tool.DRAW;
    String element = "C";
    Fig.Head head = Fig.Head.END;
    /** Ending and height of curved arrows, see {@link Fig#bend()}. */
    Fig.Head arcHead = Fig.Head.END;
    double arcBend = 0.35;
    /** The side a curved arrow bends to is chosen by what is around; Tab turns it over while drawing. */
    boolean arcAuto = true;
    private boolean arcFlip;
    private int arcSide;
    /** Pen of newly drawn figures. */
    double penWidth = Fig.base.width;
    boolean penDashed = Fig.base.dashed;
    /** Requirement put on bonds by the query tool. */
    String query = "any";
    /** Style picked up by the format tool. */
    private Look pickedLook;
    private Color pickedColor;
    private Fig pickedFig;
    /** Label placed by the R group tool; with autoR its number grows with every click. */
    String rGroup = "R";
    boolean autoR;
    int nextR = 1;
    Fig.Bracket bracket = Fig.Bracket.SQUARE;
    Template template;
    boolean mirror;
    int nextNumber = 1;
    int firstNumber = 1;
    String numberPrefix = "";
    private String lastLabel = "COOH";

    /** What is being pasted, centred on the origin; it hangs on the cursor until it is placed. */
    private Page pending;

    // Gesture state, in millimetres.
    private double px, py, mx, my;
    private boolean down, dragging, copied, chainFlip, shift, ctrl;
    private Atom hitAtom, active;
    private Bond hitBond;
    private Fig hitFig;
    private Page orig;
    private Rectangle2D origBounds;
    private int handle = -1, node = -1;
    private Path2D band;
    private Fig building;
    private boolean erased;

    private TextEditor editor;
    private Fig editing;

    Canvas(Doc doc, Host host) {
        this.doc = doc;
        this.host = host;
        setFocusable(true);
        ToolTipManager.sharedInstance().registerComponent(this);
        setFocusTraversalKeysEnabled(false);
        setLayout(null);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                requestFocusInWindow();
                track(e);
                if (editor != null) {
                    finishText();
                    down = false;
                    // From one arrow text straight to another one.
                    if (tool == Tool.NOTE && SwingUtilities.isLeftMouseButton(e) && noteAt(mx, my) != null) openNote();
                    else if (tool == Tool.TEXT || tool == Tool.NOTE) setTool(Tool.SELECT);
                    return;
                }
                if (SwingUtilities.isRightMouseButton(e)) rightClick();
                else if (SwingUtilities.isLeftMouseButton(e)) press(e.getClickCount());
                repaint();
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                track(e);
                if (down) drag();
                repaint();
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                track(e);
                if (down && SwingUtilities.isLeftMouseButton(e)) release();
                repaint();
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                track(e);
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                mx = my = -1e4;
                repaint();
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
        addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                key(e);
            }

            @Override
            public void keyReleased(KeyEvent e) {
                shift = e.isShiftDown();
                ctrl = e.isControlDown();
            }
        });
        updateSize();
    }

    // ---- document and view ---------------------------------------------------------------------

    Doc doc() {
        return doc;
    }

    Host host() {
        return host;
    }

    Page page() {
        return doc.page();
    }

    void setDoc(Doc d) {
        finishText();
        reset();
        doc = d;
        updateSize();
        changed();
    }

    /** Drops references to objects of a page that is about to be replaced. */
    private void reset() {
        down = dragging = false;
        active = hitAtom = null;
        hitBond = null;
        hitFig = null;
        building = null;
        band = null;
        orig = null;
    }

    void updateSize() {
        double x = left, y = top;
        if (editor == null) {
            Rectangle2D b = page().bounds(false);
            left = room(b == null ? 0 : -b.getMinX());
            top = room(b == null ? 0 : -b.getMinY());
            right = room(b == null ? 0 : b.getMaxX() - doc.width);
            bottom = room(b == null ? 0 : b.getMaxY() - doc.height);
        }
        setPreferredSize(new Dimension((int) ((left + doc.width + right) * zoom), (int) ((top + doc.height + bottom) * zoom)));
        revalidate();
        repaint();
        if (!(getParent() instanceof JViewport v)) return;
        if (v.getParent() instanceof JScrollPane s)
            for (JViewport ruler : new JViewport[]{s.getColumnHeader(), s.getRowHeader()})
                if (ruler != null && ruler.getView() != null) {
                    ruler.getView().revalidate();
                    ruler.getView().repaint();
                }
        if (left == x && top == y) return;
        // The page stays where it was on the screen.
        Point p = v.getViewPosition();
        p.translate((int) Math.round((left - x) * zoom), (int) Math.round((top - y) * zoom));
        look(v, p);
    }

    private static double room(double out) {
        return out > 0 ? Math.min(FAR, out) + ROOM : PAD;
    }

    /** Scrolls to the given point as far as possible, right after a change of the size. */
    void look(JViewport v, Point p) {
        if (v.getParent() != null) v.getParent().validate();
        v.setViewPosition(new Point(Math.max(0, Math.min(p.x, getWidth() - v.getWidth())), Math.max(0, Math.min(p.y, getHeight() - v.getHeight()))));
    }

    void setZoom(double z) {
        finishText();
        zoom = Math.max(0.8, Math.min(60, z));
        updateSize();
    }

    double toMmX(double x) {
        return x / zoom - left;
    }

    double toMmY(double y) {
        return y / zoom - top;
    }

    void goTo(int page) {
        finishText();
        reset();
        page().selectAll(false);
        doc.cur = Math.max(0, Math.min(doc.pages.size() - 1, page));
        changed();
    }

    /** Runs an undoable modification. */
    void edit(Runnable r) {
        finishText();
        doc.checkpoint();
        r.run();
        changed();
    }

    void undo(boolean redo) {
        finishText();
        reset();
        if (redo) doc.redo();
        else doc.undo();
        updateSize();
        changed();
    }

    void changed() {
        page().reindex();
        stale = true;
        updateSize();
        host.documentChanged();
        host.selectionChanged();
        repaint();
    }

    /** R/S and E/Z labels; they are worked out in the background, until then the previous ones stay. */
    private Map<Object, String> descriptors = Map.of();
    private boolean stale = true;
    private final Latest<Map<Object, String>> labelling = new Latest<>();

    private void label() {
        stale = false;
        Page copy = page().copy();
        List<Object> atoms = List.copyOf(page().atoms), bonds = List.copyOf(page().bonds);
        labelling.ask(() -> {
            Map<Object, String> found = Chem.descriptors(copy), out = new IdentityHashMap<>();
            for (int i = 0; i < atoms.size(); i++) if (found.containsKey(copy.atoms.get(i))) out.put(atoms.get(i), found.get(copy.atoms.get(i)));
            for (int i = 0; i < bonds.size(); i++) if (found.containsKey(copy.bonds.get(i))) out.put(bonds.get(i), found.get(copy.bonds.get(i)));
            return out;
        }, m -> {
            descriptors = m;
            repaint();
        });
    }

    void setTool(Tool t) {
        finishBuilding();
        finishText();
        tool = t;
        if (t != Tool.PASTE) pending = null;
        active = null;
        mirror = false;
        if (t == Tool.NUMBER) nextNumber = firstNumber;
        if (t == Tool.RGROUP) nextR = 1;
        if (t == Tool.FORMAT) {
            pickedLook = null;
            pickedFig = null;
        }
        host.toolChanged();
        repaint();
    }

    void setTemplate(Template t) {
        template = t;
        setTool(Tool.TEMPLATE);
    }

    void setElement(String s) {
        element = s;
        if (!tool.usesElement()) setTool(Tool.DRAW);
        else host.toolChanged();
    }

    /** Selected atoms, or all of them when nothing is selected. */
    List<Atom> targetAtoms() {
        List<Atom> s = page().selectedAtoms();
        return s.isEmpty() ? List.copyOf(page().atoms) : s;
    }

    /** Adds a page's content, selected, to the middle of the visible area. */
    void insert(Page p, boolean inPlace) {
        edit(() -> {
            page().selectAll(false);
            p.selectAll(true);
            Rectangle2D b = p.bounds(false);
            if (b != null && !inPlace) {
                Rectangle v = getVisibleRect();
                double x = v.isEmpty() ? doc.width / 2 : toMmX(v.getCenterX()), y = v.isEmpty() ? doc.height / 2 : toMmY(v.getCenterY());
                x = Math.max(b.getWidth() / 2 + 5, Math.min(doc.width - b.getWidth() / 2 - 5, x));
                y = Math.max(b.getHeight() / 2 + 5, Math.min(doc.height - b.getHeight() / 2 - 5, y));
                p.transform(AffineTransform.getTranslateInstance(x - b.getCenterX(), y - b.getCenterY()), false);
            }
            page().append(p, false);
        });
        setTool(Tool.SELECT);
    }

    /** Hangs a page on the cursor; the next click puts it down. */
    void place(Page p) {
        Rectangle2D b = p.bounds(false);
        if (b == null) return;
        finishText();
        p.transform(AffineTransform.getTranslateInstance(-b.getCenterX(), -b.getCenterY()), false);
        p.selectAll(false);
        setTool(Tool.PASTE);
        pending = p;
        repaint();
    }

    /** Puts a page down centred at a point of this component. */
    void drop(Page p, Point at) {
        Rectangle2D b = p.bounds(false);
        if (b == null) return;
        p.transform(AffineTransform.getTranslateInstance(toMmX(at.x) - b.getCenterX(), toMmY(at.y) - b.getCenterY()), false);
        edit(() -> Ops.place(page(), p, Map.of()));
        setTool(Tool.SELECT);
    }

    private record Placement(Page page, Map<Atom, Atom> joined) {}

    /** Where the pasted page would land now. Shift switches the joining off. */
    private Placement placement() {
        Page p = pending.copy();
        Fig f = p.figs.size() == 1 && p.atoms.isEmpty() ? p.figs.get(0) : null;
        if (down && dragging && f != null && f.kind == Fig.Kind.IMAGE) {
            // Dragging outlines the picture; its proportions stay.
            Rectangle2D.Double r = f.frame();
            double k = Math.max(Math.abs(mx - px) / r.width, Math.abs(my - py) / r.height), w = r.width * k, h = r.height * k;
            f.pts.get(0).setLocation(mx < px ? px - w : px, my < py ? py - h : py);
            f.pts.get(1).setLocation(f.pts.get(0).x + w, f.pts.get(0).y + h);
            return new Placement(p, Map.of());
        }
        p.transform(AffineTransform.getTranslateInstance(p.atoms.isEmpty() ? snap(mx) : mx, p.atoms.isEmpty() ? snap(my) : my), false);
        return new Placement(p, shift ? Map.of() : Ops.snap(page(), p, Math.max(tol(), Look.base.bond * 0.4)));
    }

    // ---- hit testing ---------------------------------------------------------------------------

    private double tol() {
        return Math.max(1.0, Math.min(2.2, 8 / zoom));
    }

    private Atom atomAt(double x, double y) {
        return Ops.nearest(page(), x, y, Math.max(1.3, Math.min(tol() * 1.3, Look.base.bond * 0.35)), null);
    }

    private Bond bondAt(double x, double y) {
        return Ops.nearestBond(page(), x, y, tol());
    }

    private Fig figAt(double x, double y) {
        for (int i = page().figs.size() - 1; i >= 0; i--) if (page().figs.get(i).hit(x, y, tol())) return page().figs.get(i);
        for (int i = page().figs.size() - 1; i >= 0; i--) if (Slot.at(page().figs.get(i), x, y) != null) return page().figs.get(i);
        return null;
    }

    private void hit(double x, double y) {
        hitAtom = atomAt(x, y);
        hitBond = hitAtom == null ? bondAt(x, y) : null;
        hitFig = hitAtom == null && hitBond == null ? figAt(x, y) : null;
    }

    private static final double[][] HANDLES = {{0, 0}, {0.5, 0}, {1, 0}, {1, 0.5}, {1, 1}, {0.5, 1}, {0, 1}, {0, 0.5}};

    private Rectangle2D selectionFrame() {
        if (tool != Tool.SELECT && tool != Tool.ROTATE) return null;
        Rectangle2D b = page().bounds(true);
        if (b == null || b.getWidth() < 0.5 && b.getHeight() < 0.5) return null;
        return new Rectangle2D.Double(b.getX() - 2.5, b.getY() - 2.5, b.getWidth() + 5, b.getHeight() + 5);
    }

    /** Centre of the button that finds the selected molecule in databases; null when no whole molecule is selected. */
    private Point2D badge() {
        Rectangle2D f = tool == Tool.SELECT && editor == null ? selectionFrame() : null;
        if (f == null) return null;
        List<Atom> l = page().selectedAtoms();
        if (l.size() < 2 || page().components(l).stream().noneMatch(c -> c.size() > 1 && c.stream().allMatch(a -> a.sel))) return null;
        return new Point2D.Double(f.getMaxX() + 17 / zoom, f.getY() + 6 / zoom);
    }

    private boolean onBadge(double x, double y) {
        Point2D b = badge();
        return b != null && b.distance(x, y) < 11 / zoom;
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        return !down && onBadge(toMmX(e.getX()), toMmY(e.getY())) ? "Find this compound in databases: names, hazards, toxicity, properties" : null;
    }

    private int handleAt(double x, double y) {
        Rectangle2D f = selectionFrame();
        if (f == null) return -1;
        for (int i = 0; i < 8; i++)
            if (Math.hypot(f.getX() + f.getWidth() * HANDLES[i][0] - x, f.getY() + f.getHeight() * HANDLES[i][1] - y) < 5 / zoom + 0.3) return i;
        return -1;
    }

    // ---- gestures ------------------------------------------------------------------------------

    private void track(InputEvent e) {
        if (e instanceof MouseEvent m) {
            mx = toMmX(m.getX());
            my = toMmY(m.getY());
        }
        shift = e.isShiftDown();
        ctrl = e.isControlDown();
    }

    private double snap(double v) {
        return Settings.snap ? Math.round(v / Settings.GRID) * Settings.GRID : v;
    }

    private void rightClick() {
        if (building != null) {
            finishBuilding();
            return;
        }
        if (down) return;
        setTool(switch (tool) {
            case DRAW -> Tool.CONTINUOUS;
            case CONTINUOUS, CHAIN, LABEL, RGROUP -> Tool.DRAW;
            case SELECT -> Tool.ROTATE;
            case CHARGE_UP -> Tool.CHARGE_DOWN;
            case CHARGE_DOWN -> Tool.CHARGE_UP;
            default -> Tool.SELECT;
        });
    }

    private void press(int clicks) {
        px = mx;
        py = my;
        down = true;
        dragging = copied = chainFlip = arcFlip = erased = false;
        arcSide = 0;
        orig = null;
        hit(px, py);
        handle = node = -1;
        if (onBadge(px, py)) {
            down = false;
            if (clicks == 1) host.lookUp();
            return;
        }
        switch (tool) {
            case SELECT, ROTATE -> {
                handle = handleAt(px, py);
                if (clicks == 2 && handle < 0) {
                    down = false;
                    Slot s = hitFig == null ? null : hitFig.kind == Fig.Kind.TABLE ? Slot.cellAt(hitFig, px, py) : Slot.at(hitFig, px, py);
                    if (s != null || hitFig != null && (hitFig.kind == Fig.Kind.TEXT || hitFig.kind == Fig.Kind.CALLOUT)) {
                        startText(hitFig, s);
                        caretAt(px, py);
                    }
                    else if (hitAtom != null || hitBond != null || hitFig != null) host.showProperties();
                }
            }
            case ERASE -> eraseHere();
            case NODES -> {
                double best = 8 / zoom;
                Fig pick = null;
                for (Fig f : page().figs) {
                    if (f.boxLike() && f.kind != Fig.Kind.CALLOUT || f.on != null) continue;
                    for (int i = 0; i < f.pts.size(); i++)
                        if (f.pts.get(i).distance(px, py) < best) {
                            best = f.pts.get(i).distance(px, py);
                            node = i;
                            pick = f;
                        }
                }
                hitFig = pick != null ? pick : figAt(px, py);
                page().selectAll(false);
                if (hitFig != null) hitFig.sel = true;
                host.selectionChanged();
            }
            case POLYLINE, POLYGON, CURVE -> {
                double x = snap(px), y = snap(py);
                if (building == null) {
                    building = new Fig(tool == Tool.POLYGON ? Fig.Kind.POLYGON : tool == Tool.CURVE ? Fig.Kind.CURVE : Fig.Kind.POLYLINE, x, y);
                    if (tool != Tool.POLYGON) building.head = head;
                    pen(building);
                } else if (clicks == 2) {
                    finishBuilding();
                } else {
                    building.pts.add(new Point2D.Double(x, y));
                }
                down = false;
            }
            default -> { }
        }
    }

    private boolean selected() {
        return hitAtom != null ? hitAtom.sel : hitBond != null ? hitBond.sel : hitFig != null && hitFig.sel;
    }

    private void drag() {
        if (!dragging && Math.hypot(mx - px, my - py) * zoom < 4) return;
        boolean first = !dragging;
        dragging = true;
        switch (tool) {
            case SELECT, ROTATE, ROTATE3D -> {
                if (first) startObjectDrag();
                if (orig != null) dragObjects();
                else {
                    if (band == null) {
                        band = new Path2D.Double();
                        band.moveTo(px, py);
                    }
                    if (lasso) band.lineTo(mx, my);
                    else band = new Path2D.Double(new Rectangle2D.Double(Math.min(px, mx), Math.min(py, my), Math.abs(mx - px), Math.abs(my - py)));
                }
            }
            case NODES -> {
                if (hitFig == null) return;
                if (first) beginDrag();
                restore();
                if (node >= 0) hitFig.pts.get(node).setLocation(snap(mx), snap(my));
                else hitFig.transform(AffineTransform.getTranslateInstance(mx - px, my - py));
            }
            case ERASE -> eraseHere();
            default -> { }
        }
    }

    /** Remembers the page as it was, both for undo and as the reference of the running transformation. */
    private void beginDrag() {
        doc.checkpoint();
        orig = page().copy();
    }

    private void startObjectDrag() {
        if (handle < 0) {
            if (hitAtom == null && hitBond == null && hitFig == null) return;
            if (!selected()) {
                if (tool == Tool.SELECT) {
                    if (!shift) page().selectAll(false);
                    pick();
                } else {
                    page().selectAll(false);
                    if (hitFig != null) hitFig.sel = true;
                    else page().component(hitAtom != null ? hitAtom : hitBond.a).forEach(a -> a.sel = true);
                    if (drawMode) Ops.selectGroups(page());
                    page().syncBondSelection();
                }
                host.selectionChanged();
            }
            // Moving a bond moves both of its ends.
            for (Bond b : page().bonds) if (b.sel) b.a.sel = b.b.sel = true;
        }
        doc.checkpoint();
        if (ctrl && tool == Tool.SELECT && handle < 0) {
            Page c = page().copySelected();
            page().selectAll(false);
            page().append(c, false);
            copied = true;
        }
        orig = page().copy();
        origBounds = page().bounds(true);
    }

    private void restore() {
        Page p = page();
        for (int i = 0; i < p.atoms.size(); i++) {
            Atom a = p.atoms.get(i), o = orig.atoms.get(i);
            a.x = o.x;
            a.y = o.y;
            a.z = o.z;
            a.look = o.look;
        }
        for (int i = 0; i < p.bonds.size(); i++) p.bonds.get(i).look = orig.bonds.get(i).look;
        for (int i = 0; i < p.figs.size(); i++) {
            Fig f = p.figs.get(i), o = orig.figs.get(i);
            for (int k = 0; k < f.pts.size(); k++) f.pts.get(k).setLocation(o.pts.get(k));
            f.angle = o.angle;
            f.fontSize = o.fontSize;
            f.spans = o.spans;
            f.wrap = o.wrap;
        }
    }

    private void dragObjects() {
        restore();
        double dx = mx - px, dy = my - py, cx = origBounds.getCenterX(), cy = origBounds.getCenterY();
        if (handle >= 0) {
            double[] h = HANDLES[handle];
            double w = Math.max(1, origBounds.getWidth()), t = Math.max(1, origBounds.getHeight());
            double sx = h[0] == 0.5 ? 1 : 1 + (h[0] == 1 ? dx : -dx) / w, sy = h[1] == 0.5 ? 1 : 1 + (h[1] == 1 ? dy : -dy) / t;
            sx = Math.max(0.1, sx);
            sy = Math.max(0.1, sy);
            // Corners keep the proportions.
            if (h[0] != 0.5 && h[1] != 0.5) sx = sy = Math.max(sx, sy);
            Fig box = lines(h);
            if (box != null) {
                // The side of a text sets the width at which its lines are broken.
                double right = box.frame().getMaxX();
                box.wrap = Math.max(box.fontSize * 2, w * sx);
                Painter.fitText(box);
                if (h[0] == 0) box.transform(AffineTransform.getTranslateInstance(right - box.frame().getMaxX(), 0));
                return;
            }
            AffineTransform s = new AffineTransform();
            double ax = origBounds.getX() + origBounds.getWidth() * (1 - h[0]), ay = origBounds.getY() + origBounds.getHeight() * (1 - h[1]);
            s.translate(ax, ay);
            s.scale(sx, sy);
            s.translate(-ax, -ay);
            page().transform(s, true);
            if (sx == sy && Settings.scaleLook) Ops.scaleLooks(page(), true, sx);
            for (Fig f : page().figs) if (f.sel && f.kind == Fig.Kind.TEXT) Painter.fitText(f);
        } else if (tool == Tool.SELECT) {
            if (shift) {
                if (Math.abs(dx) > Math.abs(dy)) dy = 0;
                else dx = 0;
            }
            if (Settings.snap) {
                dx = snap(origBounds.getX() + dx) - origBounds.getX();
                dy = snap(origBounds.getY() + dy) - origBounds.getY();
            }
            page().transform(AffineTransform.getTranslateInstance(dx, dy), true);
        } else if (tool == Tool.ROTATE) {
            double t = Math.atan2(my - cy, mx - cx) - Math.atan2(py - cy, px - cx);
            if (shift) t = Math.toRadians(Math.round(Math.toDegrees(t) / 15) * 15.0);
            page().transform(AffineTransform.getRotateInstance(t, cx, cy), true);
        } else {
            double k = (shift ? 0.25 : 1) * 0.06;
            Ops.rotate3d(page().selectedAtoms(), dx * k, dy * k);
        }
    }

    /** The text whose left or right side is being dragged, when nothing else is selected. */
    private Fig lines(double[] h) {
        if (h[1] != 0.5 || page().atoms.stream().anyMatch(a -> a.sel)) return null;
        List<Fig> l = page().figs.stream().filter(f -> f.sel).toList();
        return l.size() == 1 && l.get(0).kind == Fig.Kind.TEXT && l.get(0).angle == 0 ? l.get(0) : null;
    }

    /** Marks the object under the cursor; in Draw mode a molecule is one object. */
    private void pick() {
        boolean on = !shift || !selected();
        if (hitFig != null) hitFig.sel = on;
        else if (drawMode && (hitAtom != null || hitBond != null))
            page().component(hitAtom != null ? hitAtom : hitBond.a).forEach(a -> a.sel = on);
        else if (hitAtom != null) hitAtom.sel = on;
        else if (hitBond != null) {
            hitBond.a.sel = hitBond.b.sel = on;
        }
        if (on && drawMode) Ops.selectGroups(page());
        page().syncBondSelection();
    }

    private void release() {
        down = false;
        boolean drag = dragging;
        dragging = false;
        switch (tool) {
            case SELECT, ROTATE, ROTATE3D -> {
                if (band != null) selectInBand();
                else if (orig != null) {
                    if (tool == Tool.SELECT && handle < 0 && !copied) mergeDropped();
                    changed();
                } else if (!drag && handle < 0) clickSelect();
                band = null;
                orig = null;
            }
            case NODES -> {
                if (orig != null) changed();
                orig = null;
            }
            case ERASE -> {
                if (erased) changed();
            }
            case CHAIN -> {
                if (drag) {
                    List<double[]> pts = Ops.chain(startX(), startY(), mx, my, chainFlip, ctrl, shift);
                    if (!pts.isEmpty()) edit(() -> addChain(pts));
                } else clickDraw();
            }
            case TEMPLATE -> {
                if (template != null) edit(() -> template.stamp(page(), px, py, hitAtom, hitBond, shift, mirror));
            }
            case PASTE -> {
                if (pending == null) return;
                // The size of a dragged picture depends on the gesture that is just ending.
                down = dragging = drag;
                Placement at = placement();
                down = dragging = false;
                edit(() -> Ops.place(page(), at.page, at.joined));
                // Ctrl keeps the copy on the cursor for another place.
                if (!ctrl) setTool(Tool.SELECT);
            }
            case INSTANT -> pickTemplate();
            case PLUS -> edit(() -> page().figs.add(new Fig(Fig.Kind.PLUS, px - 2, py - 2, px + 2, py + 2)));
            case ARROW, LINE, ARC, RECT, ROUNDRECT, ELLIPSE, BRACKETS, CALLOUT, TABLE -> {
                Fig f = shape(drag);
                if (f != null && f.kind == Fig.Kind.TABLE) {
                    int[] n = host.askTable();
                    if (n == null) return;
                    f.text = ("\t".repeat(n[1] - 1) + "\n").repeat(n[0]).replaceAll("\n$", "");
                    Painter.fitText(f);
                }
                if (f != null) edit(() -> {
                    page().selectAll(false);
                    page().figs.add(f);
                });
                if (f != null && f.kind == Fig.Kind.TABLE) {
                    setTool(Tool.SELECT);
                    startText(f, Slot.cell(0, 0));
                } else if (f != null && f.kind == Fig.Kind.CALLOUT) startText(f, null);
            }
            case NOTE -> openNote();
            case MAP -> mapAtoms(drag);
            case TEXT -> {
                Slot at = hitFig == null || drag ? null : hitFig.kind == Fig.Kind.TABLE ? Slot.cellAt(hitFig, px, py) : Slot.at(hitFig, px, py);
                if (at != null || hitFig != null && !drag && (hitFig.kind == Fig.Kind.TEXT || hitFig.kind == Fig.Kind.CALLOUT)) {
                    startText(hitFig, at);
                    caretAt(px, py);
                } else {
                    Fig f = new Fig(Fig.Kind.TEXT, px, py - 2.5, px, py);
                    f.copyStyle(Fig.base, f.styleNames());
                    // Dragging outlines a box in which the lines are broken.
                    if (drag && Math.abs(mx - px) > f.fontSize * 2) {
                        f.wrap = Math.abs(mx - px);
                        f.pts.get(0).setLocation(Math.min(px, mx), Math.min(py, my));
                        Painter.fitText(f);
                    }
                    startText(f, null);
                }
            }
            default -> {
                if (tool.drawsBonds()) {
                    if (drag) dragBond();
                    else clickDraw();
                } else clickTool();
            }
        }
    }

    private void clickSelect() {
        Page p = page();
        if (hitAtom != null || hitBond != null || hitFig != null) {
            if (!shift) p.selectAll(false);
            pick();
        } else if (p.hasSelection()) {
            p.selectAll(false);
        } else {
            boolean near = false;
            for (List<Atom> c : p.components(p.atoms)) {
                double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
                for (Atom a : c) {
                    x0 = Math.min(x0, a.x);
                    y0 = Math.min(y0, a.y);
                    x1 = Math.max(x1, a.x);
                    y1 = Math.max(y1, a.y);
                }
                if (px > x0 - 5 && px < x1 + 5 && py > y0 - 5 && py < y1 + 5) {
                    c.forEach(a -> a.sel = true);
                    near = true;
                }
            }
            if (!near) p.selectAll(true);
            p.syncBondSelection();
        }
        host.selectionChanged();
    }

    private void selectInBand() {
        Page p = page();
        if (lasso) band.closePath();
        if (!shift) p.selectAll(false);
        for (Atom a : p.atoms) if (band.contains(a.x, a.y)) a.sel = !shift || !a.sel;
        if (drawMode) for (List<Atom> c : p.components(p.selectedAtoms())) c.forEach(a -> a.sel = true);
        for (Fig f : p.figs) {
            Rectangle2D b = f.bounds();
            if (band.contains(b.getMinX(), b.getMinY()) && band.contains(b.getMaxX(), b.getMaxY())) f.sel = !shift || !f.sel;
        }
        if (drawMode) Ops.selectGroups(p);
        p.syncBondSelection();
        host.selectionChanged();
    }

    /** Atoms dropped onto others join them. */
    private void mergeDropped() {
        Page p = page();
        List<Atom> moved = p.selectedAtoms();
        double reach = moved.size() == 1 ? 1.2 : 0.4;
        for (Atom a : moved)
            for (Atom o : List.copyOf(p.atoms))
                if (!o.sel && p.atoms.contains(a) && o.dist(a.x, a.y) < reach) p.merge(a, o);
    }

    private double startX() {
        return hitAtom != null ? hitAtom.x : snap(px);
    }

    private double startY() {
        return hitAtom != null ? hitAtom.y : snap(py);
    }

    /** End of a dragged bond: an existing atom, a standard length and angle, or the free cursor position. */
    private double[] bondEnd(double x0, double y0) {
        Atom a = atomAt(mx, my);
        if (a != null && a != hitAtom && (a.x != x0 || a.y != y0)) return new double[]{a.x, a.y};
        if (Settings.fixedBonds != shift) {
            double L = Look.base.bond, t = Math.toRadians(Math.round(Math.toDegrees(Math.atan2(my - y0, mx - x0)) / 15) * 15.0);
            double d = Math.max(1, Math.round(Math.hypot(mx - x0, my - y0) / L)) * L;
            return new double[]{x0 + d * Math.cos(t), y0 + d * Math.sin(t)};
        }
        return new double[]{snap(mx), snap(my)};
    }

    private Atom newAtom(double x, double y) {
        Atom a = new Atom(element, x, y);
        a.setElement(element);
        return page().addAtom(a);
    }

    private void dragBond() {
        double x0 = startX(), y0 = startY();
        double[] e = bondEnd(x0, y0);
        if (Math.hypot(e[0] - x0, e[1] - y0) < 0.5) return;
        Atom from = hitAtom;
        edit(() -> {
            Atom a = from != null ? from : newAtom(x0, y0);
            Atom to = Ops.nearest(page(), e[0], e[1], Look.base.bond * 0.2, a);
            Bond old = to == null ? null : page().bondBetween(a, to);
            if (old != null) {
                if (tool == Tool.QUERY) old.query = query;
                else if (tool.style() == Bond.Style.PLAIN) Ops.cycleOrder(old);
                else Ops.applyStyle(old, tool.style());
            }
            Atom end = Ops.bondTo(page(), a, e[0], e[1], element, tool.style());
            if (tool == Tool.QUERY) page().bondBetween(a, end).query = query;
            if (tool == Tool.CONTINUOUS) active = end;
        });
    }

    private void clickDraw() {
        Atom a = hitAtom;
        Bond b = hitBond;
        if (tool == Tool.CONTINUOUS) {
            continuous(a, b);
            return;
        }
        edit(() -> {
            if (b != null) {
                if (tool == Tool.QUERY) b.query = b.query.equals(query) ? "" : query;
                else if (tool.style() == Bond.Style.PLAIN) Ops.cycleOrder(b);
                else Ops.applyStyle(b, tool.style());
            } else if (a == null) newAtom(snap(px), snap(py));
            else if (tool == Tool.CHAIN || !a.label && a.sym.equals(element)) {
                Atom end = Ops.sprout(page(), a, element, tool.style());
                if (tool == Tool.QUERY) page().bondBetween(a, end).query = query;
            }
            else a.setElement(element);
        });
    }

    private void continuous(Atom a, Bond b) {
        if (b != null) {
            edit(() -> Ops.cycleOrder(b));
        } else if (active == null || !page().atoms.contains(active)) {
            if (a != null) active = a;
            else edit(() -> active = newAtom(snap(px), snap(py)));
        } else {
            Atom from = active;
            if (a == from) edit(() -> active = Ops.sprout(page(), from, element, Bond.Style.PLAIN));
            else if (a != null) edit(() -> {
                page().addBond(from, a, 1);
                active = a;
            });
            else {
                double[] e = bondEnd(from.x, from.y);
                edit(() -> active = Ops.bondTo(page(), from, e[0], e[1], element, Bond.Style.PLAIN));
            }
        }
    }

    private void addChain(List<double[]> pts) {
        Atom prev = hitAtom != null ? hitAtom : newAtom(startX(), startY());
        for (double[] q : pts) prev = Ops.bondTo(page(), prev, q[0], q[1], element, Bond.Style.PLAIN);
    }

    private void pickTemplate() {
        if (hitAtom == null && hitBond == null) return;
        Atom at = hitAtom != null ? hitAtom : hitBond.a;
        Page p = page(), q = new Page();
        Set<Atom> take = Collections.newSetFromMap(new IdentityHashMap<>());
        take.addAll(at.sel ? p.selectedAtoms() : p.component(at));
        Map<Atom, Atom> m = new IdentityHashMap<>();
        for (Atom a : p.atoms) if (take.contains(a)) m.put(a, q.addAtom(a.copy()));
        int fuse = -1;
        for (Bond b : p.bonds)
            if (m.containsKey(b.a) && m.containsKey(b.b)) {
                if (b == hitBond) fuse = q.bonds.size();
                q.bonds.add(b.copy(m.get(b.a), m.get(b.b)));
            }
        q.reindex();
        Template t = Template.fromPage("picked", q, m.get(at));
        if (fuse >= 0) t.fuse = fuse;
        setTemplate(t);
    }

    private void mapAtoms(boolean drag) {
        Atom from = hitAtom, to = drag ? atomAt(mx, my) : null;
        if (from == null || drag && (to == null || to == from)) return;
        edit(() -> {
            if (to == null) {
                from.map = 0;
                return;
            }
            int n = 1;
            for (Atom a : page().atoms) n = Math.max(n, a.map + 1);
            from.map = to.map = from.map > 0 ? from.map : n;
        });
    }

    private void eraseHere() {
        hit(mx, my);
        if (hitAtom == null && hitBond == null && hitFig == null) return;
        if (!erased) doc.checkpoint();
        erased = true;
        if (hitAtom != null) page().remove(hitAtom);
        else if (hitBond != null) {
            page().bonds.remove(hitBond);
            page().reindex();
        } else {
            // Rubbing out a text at an arrow leaves the arrow.
            Slot s = hitFig.hit(mx, my, tol()) ? null : Slot.at(hitFig, mx, my);
            if (s != null) s.store(hitFig, Rich.plain("", Slot.base(hitFig)), hitFig.noteAlign, hitFig.noteSpacing);
            else page().figs.remove(hitFig);
        }
        hitAtom = null;
        hitBond = null;
        hitFig = null;
    }

    private void clickTool() {
        Atom a = hitAtom;
        Bond b = hitBond;
        switch (tool) {
            case CHARGE_UP, CHARGE_DOWN -> {
                if (a != null && !a.label) edit(() -> {
                    int q = Elements.charge(a) + (tool == Tool.CHARGE_UP ? 1 : -1);
                    a.autoIon = false;
                    a.charge = Math.max(-8, Math.min(8, q));
                });
            }
            case RADICAL -> {
                if (a != null && !a.label) edit(() -> a.radical = (a.radical + 1) % 4);
            }
            case NUMBER -> {
                if (a != null) edit(() -> a.number = numberPrefix + nextNumber++);
            }
            case PAIR -> {
                if (a != null && !a.label) edit(() -> a.lonePairs = (a.lonePairs + 1) % 5);
            }
            case STEREO -> {
                if (a == null && b == null) return;
                boolean[] ok = {false};
                edit(() -> {
                    ok[0] = a != null ? Ops.toggleStereo(page(), a) : Ops.toggleDouble(page(), b);
                    if (ok[0]) doc.stereoLabels = true;
                });
                if (!ok[0]) {
                    doc.undoEmpty();
                    changed();
                    host.tell(a != null ? "This atom is not a stereocentre" : "Only double bonds outside rings can be changed between E and Z");
                }
            }
            case SCISSORS -> {
                if (b == null) return;
                boolean[] ok = {false};
                edit(() -> {
                    try {
                        ok[0] = Ops.scissors(page(), b);
                    } catch (org.openscience.cdk.exception.CDKException e) {
                        host.tell(e.getMessage());
                    }
                });
                if (!ok[0]) {
                    doc.undoEmpty();
                    changed();
                    if (page().isRingBond(b)) host.tell("Cutting one bond of a ring does not make two fragments");
                }
            }
            case FORMAT -> format();
            case PROPS -> {
                if (a != null) host.editProperties(a);
            }
            case LABEL -> {
                String s = ctrl && a != null ? lastLabel : host.askLabel(a != null && a.label ? a.sym : lastLabel);
                if (s == null || s.isBlank()) return;
                lastLabel = s.trim();
                double x = px, y = py;
                edit(() -> {
                    Atom t = a != null ? a : page().addAtom(new Atom("C", x, y));
                    t.setElement(lastLabel);
                    t.label = !Elements.isElement(lastLabel);
                });
            }
            case RGROUP -> {
                String s = autoR ? "R" + nextR++ : rGroup;
                double x = px, y = py;
                edit(() -> {
                    Atom t = a != null ? a : page().addAtom(new Atom("C", x, y));
                    t.setElement(s);
                    // "Y" and "Ar" are substituents here, not elements.
                    t.charge = 0;
                    t.autoIon = false;
                    t.label = true;
                });
            }
            case CHANGE -> {
                if (b != null && b.order == 2) edit(() -> {
                    int now = Painter.doubleSide(page(), b);
                    b.side = now > 0 ? Bond.SIDE_RIGHT : now < 0 ? Bond.SIDE_CENTER : Bond.SIDE_LEFT;
                });
                else if (b != null) edit(() -> {
                    // Bring to front or send to back where bonds cross.
                    boolean last = page().bonds.get(page().bonds.size() - 1) == b;
                    page().bonds.remove(b);
                    page().bonds.add(last ? 0 : page().bonds.size(), b);
                });
                else if (a != null) edit(() -> {
                    int now = a.hpos != 0 ? a.hpos : a.label ? (labelLeft(a) ? Atom.H_LEFT : Atom.H_RIGHT) : Painter.hydrogenSide(a);
                    a.hpos = a.label ? 3 - Math.min(2, now) : now % 4 + 1;
                });
            }
            case SETH, SETV -> {
                if (b != null) edit(() -> Ops.align(page(), b, tool == Tool.SETV));
            }
            case FLIPBOND -> {
                if (b != null) edit(() -> Ops.flipOnBond(page(), b));
            }
            default -> { }
        }
    }

    /** The first click takes the style of an object, the following ones apply it. */
    private void format() {
        Atom a = hitAtom;
        Bond b = hitBond;
        Fig f = hitFig;
        if (a == null && b == null && f == null) return;
        if (pickedLook == null && pickedFig == null) {
            if (f != null) pickedFig = f.copy();
            else {
                pickedLook = a != null ? Look.of(a) : Look.of(b);
                pickedColor = a != null ? a.color : b.color;
            }
            host.tell("Style taken. Click the objects that should look the same");
            return;
        }
        if (f != null && pickedFig != null) edit(() -> {
            Set<String> n = f.styleNames();
            n.retainAll(pickedFig.styleNames());
            f.copyStyle(pickedFig, n);
        });
        else if (f == null && pickedLook != null) edit(() -> {
            Set<Atom> c = page().component(a != null ? a : b.a);
            for (Atom x : c) {
                x.look = pickedLook;
                x.color = pickedColor;
            }
            for (Bond x : page().bonds)
                if (c.contains(x.a)) {
                    x.look = pickedLook;
                    x.color = pickedColor;
                }
            Ops.setBondLength(page(), c, pickedLook.bond);
        });
        else host.tell(f != null ? "The style of a structure cannot be used on this object" : "The style of an object cannot be used on a structure");
    }

    private static boolean labelLeft(Atom a) {
        double s = 0;
        for (Bond b : a.bonds) s += (b.other(a).x - a.x) / Math.max(1e-6, b.length());
        return s > 0.3;
    }

    /** The figure described by the current press and cursor positions. */
    private Fig shape(boolean dragged) {
        double x0 = snap(px), y0 = snap(py), x1 = snap(mx), y1 = snap(my);
        if (!dragged) {
            if (tool != Tool.ARROW) return null;
            x1 = x0 + 25;
            y1 = y0;
        } else if (tool == Tool.ARROW || tool == Tool.LINE) {
            if (shift || tool == Tool.ARROW && Math.abs(y1 - y0) < Math.abs(x1 - x0) * 0.06) {
                double t = Math.toRadians(Math.round(Math.toDegrees(Math.atan2(y1 - y0, x1 - x0)) / 15) * 15.0), d = Math.hypot(x1 - x0, y1 - y0);
                x1 = x0 + d * Math.cos(t);
                y1 = y0 + d * Math.sin(t);
            }
        } else if (shift && tool != Tool.ARC) {
            double d = Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0));
            x1 = x0 + Math.copySign(d, x1 - x0);
            y1 = y0 + Math.copySign(d, y1 - y0);
        }
        Fig f = new Fig(switch (tool) {
            case RECT -> Fig.Kind.RECT;
            case ROUNDRECT -> Fig.Kind.ROUNDRECT;
            case ELLIPSE -> Fig.Kind.ELLIPSE;
            case BRACKETS -> Fig.Kind.BRACKETS;
            case ARC -> Fig.Kind.ARC;
            case TABLE -> Fig.Kind.TABLE;
            case CALLOUT -> Fig.Kind.CALLOUT;
            default -> Fig.Kind.LINE;
        }, x0, y0, x1, y1);
        if (tool == Tool.BRACKETS) {
            f.bracket = bracket;
            f.text = "n";
        }
        if (tool == Tool.ARROW) f.head = head == Fig.Head.NONE ? Fig.Head.END : head;
        if (tool == Tool.LINE) f.head = head;
        if (tool == Tool.ARC) f.head = arcHead;
        if (tool != Tool.BRACKETS && tool != Tool.ARROW) pen(f);
        if (tool == Tool.ARC) {
            double k = arcBend;
            if (arcAuto) {
                arcSide = Ops.bendSide(page(), f, Math.abs(k), arcSide);
                k = Math.abs(k) * arcSide;
            }
            f.setBend(arcFlip ? -k : k);
        }
        if (tool == Tool.CALLOUT) {
            Rectangle2D.Double q = f.frame();
            f.pts.add(new Point2D.Double(q.x + q.width * 0.2, q.y + q.height + Math.max(4, q.height * 0.5)));
            f.align = 1;
        }
        return f;
    }

    private void pen(Fig f) {
        f.copyStyle(Fig.base, f.styleNames());
        f.width = penWidth;
        f.dashed = penDashed;
    }

    private void finishBuilding() {
        Fig f = building;
        building = null;
        if (f == null) return;
        if (f.pts.size() >= (f.kind == Fig.Kind.POLYGON ? 3 : 2)) edit(() -> page().figs.add(f));
    }

    // ---- text editing --------------------------------------------------------------------------

    private void startText(Fig f, Slot slot) {
        editing = f;
        if (!page().figs.contains(f)) Painter.fitText(f);
        editor = new TextEditor(f, slot, zoom, ink(), paper());
        TextEditor e = editor;
        e.resized = () -> {
            if (editor != e) return;
            double x = (e.left() + left) * zoom, y = (e.top() + top) * zoom;
            int x0 = (int) Math.floor(x), y0 = (int) Math.floor(y), m = TextEditor.EDGE;
            e.offX = x - x0;
            e.offY = y - y0;
            e.setBounds(x0 - m, y0 - m, (int) Math.max(24, Math.ceil(e.breadth() * zoom) + 6) + 2 * m, (int) Math.ceil(e.text().height * zoom) + 2 + 2 * m);
            repaint();
        };
        e.changed = () -> host.textEditing(e);
        e.finish = () -> {
            finishText();
            setTool(Tool.SELECT);
        };
        e.move = (on, down) -> {
            Slot next = next(f, slot, on, down);
            finishText();
            if (next == null || !page().figs.contains(f)) {
                setTool(Tool.SELECT);
                return;
            }
            if (next.part() == Slot.Part.CELL && next.row() == new Slot.Grid(f).h.length) edit(() -> {
                f.text += "\n";
                if (!f.spans.isEmpty()) f.spans = Rich.join(f.spans, new Rich.Span(1, Slot.base(f)));
                Painter.fitText(f);
            });
            startText(f, next);
            editor.selectAll();
        };
        add(e);
        e.resized.run();
        e.setCaretPosition(e.getDocument().getLength());
        e.requestFocusInWindow();
        host.textEditing(e);
        repaint();
    }

    /** The text to edit after this one; null when there is none. The row after the last one of a table is a new one. */
    private static Slot next(Fig f, Slot s, int on, int down) {
        if (s.part() != Slot.Part.CELL) {
            List<Slot> l = Slot.notes(f);
            return l.get((l.indexOf(s) + 1) % l.size());
        }
        Slot.Grid g = new Slot.Grid(f);
        int n = g.w.length, at = s.row() * n + s.col() + on + down * n;
        return at < 0 || down > 0 && at >= n * g.h.length ? null : Slot.cell(at / n, at % n);
    }

    /** A place for a text and the arrow or brackets it belongs to. */
    private record Note(Fig f, Slot slot) {}

    /** The place for an arrow text nearest to a point, or null when no arrow is around. */
    private Note noteAt(double x, double y) {
        Note best = null;
        double reach = 9;
        for (Fig f : page().figs)
            for (Slot s : Slot.notes(f)) {
                Rectangle2D r = s.area(f, 0.5).getBounds2D();
                double d = Math.hypot(Math.max(0, Math.max(r.getMinX() - x, x - r.getMaxX())), Math.max(0, Math.max(r.getMinY() - y, y - r.getMaxY())));
                // The whole length of the arrow counts, not just the middle where the text is.
                if (Slot.arrow(f)) {
                    var a = f.pts.get(0);
                    var b = f.pts.get(1);
                    double side = (x - (a.x + b.x) / 2) * (r.getCenterX() - (a.x + b.x) / 2) + (y - (a.y + b.y) / 2) * (r.getCenterY() - (a.y + b.y) / 2);
                    d = Math.min(d, Line2D.ptSegDist(a.x, a.y, b.x, b.y, x, y) + (side < 0 ? 0.5 : 0));
                }
                if (d < reach) {
                    reach = d;
                    best = new Note(f, s);
                }
            }
        return best;
    }

    private void openNote() {
        Note n = noteAt(mx, my);
        if (n == null) {
            host.tell("Click above or below an arrow");
            return;
        }
        boolean there = !n.slot.raw(n.f).isEmpty() && n.slot.area(n.f, 0.4).contains(mx, my);
        startText(n.f, n.slot);
        if (there) caretAt(mx, my);
    }

    /** The arrow text tool; when it is clear which arrow is meant, typing can begin at once. */
    void noteTool() {
        setTool(Tool.NOTE);
        List<Fig> all = page().figs.stream().filter(Slot::arrow).toList(), sel = all.stream().filter(f -> f.sel).toList();
        List<Fig> straight = all.stream().filter(f -> f.kind == Fig.Kind.LINE).toList();
        Fig f = sel.size() == 1 ? sel.get(0) : !sel.isEmpty() ? null : all.size() == 1 ? all.get(0) : straight.size() == 1 ? straight.get(0) : null;
        if (f != null) startText(f, Slot.ABOVE);
        else if (all.isEmpty() && page().figs.stream().allMatch(x -> Slot.notes(x).isEmpty())) host.tell("Draw an arrow first, its text goes above and below it");
    }

    /** Opens the text of a figure for editing on the page. */
    void editText(Fig f) {
        editText(f, null);
    }

    void editText(Fig f, Slot slot) {
        finishText();
        if (!page().figs.contains(f)) return;
        startText(f, slot);
        editor.selectAll();
        SwingUtilities.invokeLater(() -> {
            if (editor == null) return;
            Window w = SwingUtilities.getWindowAncestor(this);
            if (w != null) w.toFront();
            // The button may be in another window, so asking within this one is not enough.
            editor.requestFocus();
        });
    }

    /** Puts the caret of a just opened text where the user clicked. */
    private void caretAt(double x, double y) {
        Fig f = editing;
        double cx = editor.left() + editor.text().width / 2, cy = editor.top() + editor.text().height / 2, tilt = 0;
        if (editor.slot != null) tilt = editor.slot.place(f, editor.text(), null).angle();
        else if (f.angle != 0) {
            tilt = f.angle;
            cx = f.frame().getCenterX();
            cy = f.frame().getCenterY();
        }
        Point2D p = AffineTransform.getRotateInstance(-tilt, cx, cy).transform(new Point2D.Double(x, y), null);
        editor.setCaretPosition(editor.text().index(p.getX() - editor.left(), p.getY() - editor.top()));
    }

    /** Text being typed right now, or null. */
    TextEditor textEditor() {
        return editor;
    }

    void finishText() {
        if (editor == null) return;
        TextEditor e = editor;
        Fig f = editing, d = e.result();
        remove(e);
        editor = null;
        editing = null;
        host.textEditing(null);
        if (e.slot != null) {
            if (page().figs.contains(f) && (!e.unchanged() || d.align != e.slot.align(f) || d.spacing != e.slot.spacing(f))) {
                doc.checkpoint();
                e.store(f);
                changed();
            }
            requestFocusInWindow();
            repaint();
            return;
        }
        boolean exists = page().figs.contains(f), blank = d.text.isBlank();
        if (exists ? !e.unchanged() || d.align != f.align || d.spacing != f.spacing : !blank) {
            doc.checkpoint();
            f.text = d.text;
            f.spans = d.spans;
            f.formula = d.formula;
            f.align = d.align;
            f.spacing = d.spacing;
            for (String n : List.of("family", "fontSize", "bold", "italic", "underline", "strike")) f.set(n, d.get(n));
            // The colour of a callout is also that of its outline, so letters of another colour are kept apart.
            if (f.kind == Fig.Kind.TEXT) f.stroke = d.stroke;
            else if (!Objects.equals(d.stroke, f.stroke)) f.spans = Rich.of(d).spans();
            Painter.fitText(f);
            if (blank && f.kind == Fig.Kind.TEXT) page().figs.remove(f);
            else if (!exists) page().figs.add(f);
            changed();
        }
        requestFocusInWindow();
        repaint();
    }

    /** Types into the text being edited, or starts a new text in the visible part of the page. */
    void insertSymbol(String s) {
        if (editor == null) {
            Rectangle v = getVisibleRect();
            Fig f = new Fig(Fig.Kind.TEXT, toMmX(v.getCenterX()), toMmY(v.getCenterY()), 0, 0);
            f.copyStyle(Fig.base, f.styleNames());
            startText(f, null);
        }
        editor.replaceSelection(s);
        editor.requestFocusInWindow();
    }

    // ---- keyboard ------------------------------------------------------------------------------

    private static final Map<Character, String> KEYS = Map.ofEntries(
            Map.entry('C', "C"), Map.entry('H', "H"), Map.entry('N', "N"), Map.entry('O', "O"), Map.entry('F', "F"),
            Map.entry('P', "P"), Map.entry('S', "S"), Map.entry('L', "Cl"), Map.entry('K', "K"), Map.entry('R', "Br"),
            Map.entry('I', "I"), Map.entry('B', "B"), Map.entry('D', "D"), Map.entry('T', "T"), Map.entry('W', "W"),
            Map.entry('Y', "Y"), Map.entry('U', "U"), Map.entry('V', "V"));

    private void key(KeyEvent e) {
        shift = e.isShiftDown();
        ctrl = e.isControlDown();
        if (e.isAltDown() || e.isMetaDown()) return;
        int k = e.getKeyCode();
        if (k == KeyEvent.VK_TAB && !ctrl) {
            if (down && tool == Tool.CHAIN) chainFlip = !chainFlip;
            else if (down && tool == Tool.ARC) arcFlip = !arcFlip;
            else mirror = !mirror;
            if (pending != null) mirrorPending();
            repaint();
            e.consume();
            return;
        }
        if (ctrl || down) return;
        if (pending != null && (k == KeyEvent.VK_LEFT || k == KeyEvent.VK_RIGHT)) {
            pending.transform(AffineTransform.getRotateInstance(Math.toRadians(k == KeyEvent.VK_LEFT ? -15 : 15)), false);
            repaint();
            e.consume();
            return;
        }
        switch (k) {
            case KeyEvent.VK_ESCAPE -> {
                if (building != null) {
                    building = null;
                    repaint();
                } else if (active != null) {
                    active = null;
                    repaint();
                } else setTool(tool == Tool.SELECT && !drawMode ? Tool.DRAW : Tool.SELECT);
            }
            case KeyEvent.VK_DELETE, KeyEvent.VK_BACK_SPACE -> deleteSelection();
            case KeyEvent.VK_LEFT, KeyEvent.VK_RIGHT, KeyEvent.VK_UP, KeyEvent.VK_DOWN -> {
                if (!page().hasSelection()) return;
                double s = shift ? 5 : 0.5;
                double dx = k == KeyEvent.VK_LEFT ? -s : k == KeyEvent.VK_RIGHT ? s : 0, dy = k == KeyEvent.VK_UP ? -s : k == KeyEvent.VK_DOWN ? s : 0;
                edit(() -> page().transform(AffineTransform.getTranslateInstance(dx, dy), true));
                e.consume();
            }
            case KeyEvent.VK_1, KeyEvent.VK_2, KeyEvent.VK_3 -> {
                Bond b = atomAt(mx, my) == null ? bondAt(mx, my) : null;
                if (b != null) edit(() -> {
                    b.style = Bond.Style.PLAIN;
                    b.order = k - KeyEvent.VK_0;
                });
            }
            default -> {
                String s = drawMode ? null : KEYS.get(Character.toUpperCase(e.getKeyChar()));
                if (s != null) setElement(s);
            }
        }
    }

    /** Turns the pasted page over; stereocentres keep their configuration. */
    private void mirrorPending() {
        AffineTransform m = AffineTransform.getScaleInstance(-1, 1);
        Set<Atom> all = Collections.newSetFromMap(new IdentityHashMap<>());
        all.addAll(pending.atoms);
        Ops.mirror(pending, all, m);
        for (Fig f : pending.figs) if (f.on == null) f.transform(m);
        pending.place();
    }

    void deleteSelection() {
        if (page().hasSelection()) edit(() -> page().deleteSelected());
    }

    // ---- painting ------------------------------------------------------------------------------

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        boolean dark = Settings.dark && Settings.darkPage;
        Color paper = paper(), ink = ink();
        g.setColor(Settings.dark ? new Color(0x2B2E33) : new Color(0xCFD6DB));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(zoom, zoom);
        g.translate(left, top);
        g.setColor(new Color(0, 0, 0, 50));
        // Only the parts of the shadow that can be seen; filling all of it is slow.
        g.fill(new Rectangle2D.Double(doc.width, 0.6, 0.6, doc.height));
        g.fill(new Rectangle2D.Double(0.6, doc.height, doc.width - 0.6, 0.6));
        g.setColor(paper);
        g.fill(new Rectangle2D.Double(0, 0, doc.width, doc.height));
        Color faint = dark ? new Color(255, 255, 255, 38) : new Color(0, 0, 0, 34);
        float hair = (float) (1 / zoom);
        g.setStroke(new BasicStroke(hair));
        g.setColor(faint);
        if (Settings.grid) {
            for (double x = Settings.GRID; x < doc.width; x += Settings.GRID) g.draw(new Line2D.Double(x, 0, x, doc.height));
            for (double y = Settings.GRID; y < doc.height; y += Settings.GRID) g.draw(new Line2D.Double(0, y, doc.width, y));
        }
        g.setStroke(dash(hair));
        double m = doc.margin;
        // Line by line: a smooth outline costs as much as the area it encloses.
        double right = doc.width - m, bottom = doc.height - m;
        g.draw(new Line2D.Double(m, m, right, m));
        g.draw(new Line2D.Double(m, bottom, right, bottom));
        g.draw(new Line2D.Double(m, m, m, bottom));
        g.draw(new Line2D.Double(right, m, right, bottom));

        Painter t = new Painter();
        t.ink = ink;
        t.paper = paper;
        t.screen = true;
        t.aromaticCircles = doc.aromatic;
        if (doc.stereoLabels) {
            if (stale && !down) label();
            t.descriptors = descriptors;
        }
        if (editor != null) {
            // The editor draws the letters, the page everything around them.
            Page p = page().copy();
            int at = page().figs.indexOf(editing);
            if (at >= 0) p.figs.set(at, editor.shell());
            else p.figs.add(editor.shell());
            t.paint(g, p);
        } else t.paint(g, page());
        paintOverlay(g, hair, faint);
        g.dispose();
    }

    private static Color paper() {
        return Settings.dark && Settings.darkPage ? new Color(0x1F2226) : Color.WHITE;
    }

    private static Color ink() {
        return Settings.dark && Settings.darkPage ? new Color(0xE8EAED) : Color.BLACK;
    }

    private static BasicStroke dash(float w) {
        return new BasicStroke(w, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{w * 4, w * 4}, 0);
    }

    private void paintOverlay(Graphics2D g, float hair, Color faint) {
        Color a = Painter.ACCENT;
        Painter ghost = new Painter();
        ghost.ink = new Color(a.getRed(), a.getGreen(), a.getBlue(), 150);
        ghost.paper = new Color(0, 0, 0, 0);
        g.setColor(a);
        g.setStroke(new BasicStroke(hair * 1.6f));
        if (pending != null && mx > -1e3 && editor == null) {
            Placement at = placement();
            Graphics2D q = (Graphics2D) g.create();
            q.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.45f));
            Painter grey = new Painter();
            grey.ink = ink();
            grey.paper = new Color(0, 0, 0, 0);
            grey.aromaticCircles = doc.aromatic;
            grey.paint(q, at.page);
            q.dispose();
            // Atoms that will become one.
            for (Atom e : at.joined.values()) g.draw(new Ellipse2D.Double(e.x - 1.6, e.y - 1.6, 3.2, 3.2));
        } else if (!down && mx > -1e3 && editor == null) {
            Atom h = atomAt(mx, my);
            Bond b = h == null ? bondAt(mx, my) : null;
            Note n = tool == Tool.NOTE ? noteAt(mx, my) : null;
            if (n != null) for (Slot s : Slot.notes(n.f)) {
                Shape area = s.area(n.f, 0.6);
                if (s.equals(n.slot)) {
                    g.setColor(new Color(a.getRed(), a.getGreen(), a.getBlue(), 50));
                    g.fill(area);
                }
                g.setColor(a);
                g.setStroke(dash(hair * 1.2f));
                g.draw(area);
            }
            if (tool == Tool.NOTE) {
                h = null;
                b = null;
            }
            if (tool == Tool.TEMPLATE && template != null) {
                Page p = template.preview(page(), mx, my, h, b, shift, mirror);
                ghost.paint(g, p);
                if (h != null && !shift) {
                    Atom q = p.atoms.get(template.attach);
                    g.draw(new Line2D.Double(h.x, h.y, q.x, q.y));
                }
            }
            if (h != null) g.draw(new Ellipse2D.Double(h.x - 1.6, h.y - 1.6, 3.2, 3.2));
            else if (b != null) {
                double x = (b.a.x + b.b.x) / 2, y = (b.a.y + b.b.y) / 2;
                g.draw(new Ellipse2D.Double(x - 1.1, y - 1.1, 2.2, 2.2));
            }
        }
        if (active != null) g.draw(new Rectangle2D.Double(active.x - 1.5, active.y - 1.5, 3, 3));
        if (down && dragging) {
            if (tool.drawsBonds()) {
                double x = startX(), y = startY();
                double[] e = bondEnd(x, y);
                g.setStroke(new BasicStroke((float) Look.base.line * 1.4f));
                g.draw(new Line2D.Double(x, y, e[0], e[1]));
            } else if (tool == Tool.CHAIN) {
                Path2D p = new Path2D.Double();
                p.moveTo(startX(), startY());
                List<double[]> pts = Ops.chain(startX(), startY(), mx, my, chainFlip, ctrl, shift);
                for (double[] q : pts) p.lineTo(q[0], q[1]);
                g.setStroke(new BasicStroke((float) Look.base.line * 1.4f));
                g.draw(p);
                g.fill(Text.at(String.valueOf(pts.size() + (hitAtom == null ? 1 : 0)), mx + 3, my - 2, 3.5, Font.BOLD, false));
            } else if (tool == Tool.MAP && hitAtom != null) {
                g.draw(new Line2D.Double(hitAtom.x, hitAtom.y, mx, my));
            } else if (tool == Tool.TEXT) {
                g.setStroke(dash(hair * 1.5f));
                g.draw(new Rectangle2D.Double(Math.min(px, mx), Math.min(py, my), Math.abs(mx - px), Math.max(Fig.base.fontSize * Fig.base.spacing, Math.abs(my - py))));
            } else if (tool == Tool.ARROW || tool.ordinal() >= Tool.LINE.ordinal() || tool == Tool.BRACKETS) {
                Fig f = shape(true);
                if (f != null) {
                    Page p = new Page();
                    p.figs.add(f);
                    ghost.paint(g, p);
                }
            }
        }
        if (building != null) {
            Page p = new Page();
            Fig f = building.copy();
            f.pts.add(new Point2D.Double(snap(mx), snap(my)));
            p.figs.add(f);
            ghost.paint(g, p);
        }
        if (band != null) {
            g.setStroke(dash(hair * 1.5f));
            g.draw(band);
        }
        if (tool == Tool.NODES) {
            for (Fig f : page().figs)
                if ((!f.boxLike() || f.kind == Fig.Kind.CALLOUT) && f.on == null) for (var p : f.pts) {
                    double r = 3.5 / zoom;
                    g.draw(new Rectangle2D.Double(p.x - r, p.y - r, 2 * r, 2 * r));
                }
        }
        Rectangle2D f = selectionFrame();
        if (f != null && band == null && editor == null) {
            g.setStroke(dash(hair));
            g.draw(f);
            double r = 3.5 / zoom;
            for (double[] h : HANDLES) {
                double x = f.getX() + f.getWidth() * h[0], y = f.getY() + f.getHeight() * h[1];
                g.fill(tool == Tool.ROTATE ? new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r) : new Rectangle2D.Double(x - r, y - r, 2 * r, 2 * r));
            }
            Point2D b = down ? null : badge();
            if (b != null) {
                r = (onBadge(mx, my) ? 10.5 : 9) / zoom;
                g.fill(new Ellipse2D.Double(b.getX() - r, b.getY() - r, 2 * r, 2 * r));
                g.setColor(Color.WHITE);
                double u = 1 / zoom;
                g.fill(new Ellipse2D.Double(b.getX() - 1.4 * u, b.getY() - 5.6 * u, 2.8 * u, 2.8 * u));
                g.fill(new RoundRectangle2D.Double(b.getX() - 1.2 * u, b.getY() - 1.4 * u, 2.4 * u, 7 * u, u, u));
            }
        }
    }
}
