package molboard;

import org.openscience.cdk.interfaces.IAtomContainer;
import com.formdev.flatlaf.FlatLaf;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.awt.print.*;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** The application window: menus, toolbars, status bar and document handling. */
final class MainWindow extends JFrame implements Canvas.Host {
    private final List<Doc> docs = new ArrayList<>(List.of(new Doc()));
    final Canvas canvas = new Canvas(docs.get(0), this);
    private final JScrollPane scroll = new JScrollPane(canvas);
    private final JToolBar general = bar(false), structure = bar(false), editing = bar(false), atoms = bar(true), drawing = bar(true), references = bar(true);
    private final JPanel left = new JPanel(new CardLayout()), second = new JPanel(new CardLayout());
    private final Map<Tool, List<AbstractButton>> toolButtons = new EnumMap<>(Tool.class);
    private final Map<String, JToggleButton> elementButtons = new LinkedHashMap<>();
    private final List<Component> structureOnly = new ArrayList<>();
    private final JToggleButton structureMode = new JToggleButton("Structure", true), drawModeButton = new JToggleButton("Draw");
    private final JComboBox<String> zoomBox = new JComboBox<>(new String[]{"Page width", "Whole page", "50 %", "75 %", "100 %", "150 %", "200 %", "300 %", "400 %"});
    private final JLabel fileLabel = new JLabel(), pageLabel = new JLabel(), formulaLabel = new JLabel(), hint = new JLabel();
    private final JMenu documentsMenu = new JMenu("Documents");
    private JButton undoButton, redoButton, cutButton, copyButton;
    private JButton arrowButton, bracketButton;
    private boolean zooming;
    private JDialog periodic, radicals;
    private Properties properties;
    private JDialog search;
    private final JMenu recent = new JMenu("Open Recent");
    private final javax.swing.Timer formulaTimer = new javax.swing.Timer(120, e -> updateFormula());

    private static final String[] ELEMENTS = {"C", "H", "N", "O", "F", "Na", "Si", "P", "S", "Cl", "K", "Br", "I", "Mg", "Fe"};
    private static final double SCREEN = 96 / 25.4;
    private static final int[] PALETTE = {0x000000, 0x4D4D4D, 0x808080, 0xB3B3B3, 0xFFFFFF, 0xC0392B, 0xE74C3C, 0xE67E22, 0xF1C40F, 0x9ACD32, 0x27AE60, 0x145A32,
            0x16A085, 0x48C9B0, 0x5DADE2, 0x2471A3, 0x1B2A80, 0x6C3483, 0xAF7AC5, 0xE84393, 0xF5B7B1, 0x7B4B2A, 0xD2B48C};
    private final TextBar textBar = new TextBar(PALETTE, this::showSymbols, () -> run(() -> canvas.setTool(Tool.SELECT)));
    private final JPopupMenu symbols = new JPopupMenu();

    MainWindow() {
        super("MolBoard");
        setIconImages(List.of(appIcon(16), appIcon(32), appIcon(64), appIcon(128)));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                exit();
            }
        });
        formulaTimer.setRepeats(false);
        buildGeneral();
        buildStructure();
        buildEditing();
        buildAtoms();
        buildDrawing();
        buildReferences();
        second.add(structure, "structure");
        second.add(editing, "draw");
        second.add(textBar, "text");
        left.add(atoms, "structure");
        left.add(drawing, "draw");
        setJMenuBar(menu());
        canvas.setTransferHandler(new Drop());

        scroll.setColumnHeaderView(new Ruler(canvas, false));
        scroll.setRowHeaderView(new Ruler(canvas, true));
        JLabel mm = new JLabel("mm", SwingConstants.CENTER);
        mm.setFont(mm.getFont().deriveFont(9f));
        scroll.setCorner(ScrollPaneConstants.UPPER_LEFT_CORNER, mm);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(30);
        scroll.getHorizontalScrollBar().setUnitIncrement(30);
        scroll.setWheelScrollingEnabled(false);
        scroll.addMouseWheelListener(this::wheel);
        scroll.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (zoomBox.getSelectedIndex() < 2) applyZoom();
            }
        });

        JPanel top = new JPanel(new BorderLayout());
        top.add(general, BorderLayout.NORTH);
        top.add(second, BorderLayout.SOUTH);
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.add(palette(), BorderLayout.NORTH);
        bottom.add(status(), BorderLayout.SOUTH);
        add(top, BorderLayout.NORTH);
        add(fit(left), BorderLayout.WEST);
        add(fit(references), BorderLayout.EAST);
        add(scroll);
        add(bottom, BorderLayout.SOUTH);
        setMinimumSize(new Dimension(720, 520));
        setSize(1280, 860);
        setLocationRelativeTo(null);
        setExtendedState(MAXIMIZED_BOTH);
        toolChanged();
        documentChanged();

        javax.swing.Timer auto = new javax.swing.Timer(45_000, e -> autosave());
        auto.start();
    }

    /** Side bars scroll when the window is too low for them. */
    private static JComponent fit(JComponent c) {
        JScrollPane s = new JScrollPane(c, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.getVerticalScrollBar().setPreferredSize(new Dimension(7, 0));
        s.getVerticalScrollBar().setUnitIncrement(20);
        return s;
    }

    static BufferedImage appIcon(int n) {
        BufferedImage im = new BufferedImage(n, n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = im.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.scale(n / 64.0, n / 64.0);
        g.setColor(Painter.ACCENT);
        g.fillRoundRect(2, 2, 60, 60, 16, 16);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke(5, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.drawPolyline(new int[]{12, 24, 38, 50}, new int[]{42, 24, 40, 20}, 4);
        g.setColor(new Color(0xF2A65A));
        g.fillOval(43, 13, 14, 14);
        g.dispose();
        return im;
    }

    // ---- building blocks -----------------------------------------------------------------------

    private static JToolBar bar(boolean vertical) {
        JToolBar b = new JToolBar(vertical ? SwingConstants.VERTICAL : SwingConstants.HORIZONTAL);
        b.setFloatable(false);
        b.setBorder(BorderFactory.createEmptyBorder(1, 3, 1, 3));
        return b;
    }

    private static <T extends AbstractButton> T style(T b, String tip) {
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.setMargin(new Insets(2, 2, 2, 2));
        b.setAlignmentX(0.5f);
        return b;
    }

    private JButton action(JToolBar bar, String icon, String tip, Runnable r) {
        JButton b = style(new JButton(Icons.get(icon)), tip);
        b.addActionListener(e -> run(r));
        bar.add(b);
        return b;
    }

    private void run(Runnable r) {
        canvas.finishText();
        r.run();
        // Some actions open a text for typing.
        if (canvas.textEditor() == null) canvas.requestFocusInWindow();
    }

    private JToggleButton tool(JToolBar bar, Tool t) {
        JToggleButton b = style(new JToggleButton(Icons.get(t.name())), t.title);
        b.addActionListener(e -> run(() -> canvas.setTool(t)));
        toolButtons.computeIfAbsent(t, k -> new ArrayList<>()).add(b);
        bar.add(b);
        return b;
    }

    /** Gives a tool button a menu, opened with the right button or by clicking the corner triangle. */
    private void options(AbstractButton b, JPopupMenu m) {
        b.setIcon(Icons.withOptions(b.getIcon()));
        b.setToolTipText(b.getToolTipText() + " – right click for options");
        b.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                boolean corner = e.getX() > b.getWidth() - 11 && e.getY() > b.getHeight() - 11;
                if (!SwingUtilities.isRightMouseButton(e) && !corner) return;
                if (b.getParent() == structure || b.getParent() == editing) m.show(b, 0, b.getHeight());
                else m.show(b, b.getWidth(), 0);
            }
        });
    }

    private void choice(JPopupMenu m, ButtonGroup g, String text, Icon icon, boolean on, Runnable r) {
        JRadioButtonMenuItem i = new JRadioButtonMenuItem(text, icon, on);
        i.addActionListener(e -> run(r));
        g.add(i);
        m.add(i);
    }

    /** Curved arrow with its height, side and ending; the same settings serve both modes. */
    private void arcTool(JToolBar bar) {
        JToggleButton b = tool(bar, Tool.ARC);
        JPopupMenu m = new JPopupMenu();
        m.addPopupMenuListener(new Simple.OnOpen(() -> {
            m.removeAll();
            ButtonGroup bend = new ButtonGroup(), side = new ButtonGroup(), head = new ButtonGroup();
            String[] names = {"Slightly curved", "Curved", "Half circle", "Strongly curved"};
            double[] k = {0.15, 0.35, 0.5, 0.9};
            double sign = Math.signum(canvas.arcBend);
            for (int i = 0; i < k.length; i++) {
                double v = k[i];
                choice(m, bend, names[i], null, Math.abs(Math.abs(canvas.arcBend) - v) < 1e-6, () -> bend(v * sign, false));
            }
            m.addSeparator();
            choice(m, side, "Choose the side automatically", null, canvas.arcAuto, () -> {
                canvas.arcAuto = true;
                bend(Math.abs(canvas.arcBend), true);
            });
            choice(m, side, "Bend to the left", null, !canvas.arcAuto && sign > 0, () -> {
                canvas.arcAuto = false;
                bend(Math.abs(canvas.arcBend), true);
            });
            choice(m, side, "Bend to the right", null, !canvas.arcAuto && sign < 0, () -> {
                canvas.arcAuto = false;
                bend(-Math.abs(canvas.arcBend), true);
            });
            m.addSeparator();
            String[] ends = {"Electron pair", "Single electron", "Both ends", "No arrow head"};
            Fig.Head[] h = {Fig.Head.END, Fig.Head.HALF, Fig.Head.BOTH, Fig.Head.NONE};
            for (int i = 0; i < h.length; i++) {
                Fig.Head v = h[i];
                choice(m, head, ends[i], Icons.get("arrow-" + v), canvas.arcHead == v, () -> {
                    canvas.arcHead = v;
                    changeArcs(f -> f.head = v);
                    canvas.setTool(Tool.ARC);
                });
            }
        }));
        options(b, m);
    }

    /** Sets the height of curved arrows; selected ones keep their side unless a side was chosen. */
    private void bend(double v, boolean side) {
        canvas.arcBend = v;
        changeArcs(f -> f.setBend(!side ? Math.copySign(v, f.bend()) : canvas.arcAuto ? v * Ops.bendSide(canvas.page(), f, v, 0) : v));
        canvas.setTool(Tool.ARC);
    }

    /** Options also apply to selected arcs. */
    private void changeArcs(java.util.function.Consumer<Fig> c) {
        List<Fig> l = canvas.page().figs.stream().filter(f -> f.sel && f.kind == Fig.Kind.ARC).toList();
        if (!l.isEmpty()) canvas.edit(() -> l.forEach(c));
    }

    /** Lone pairs as dots or lines: for the selection or the whole page, and for everything drawn later. */
    private void pairTool(JToolBar bar) {
        JToggleButton b = tool(bar, Tool.PAIR);
        JPopupMenu m = new JPopupMenu();
        m.addPopupMenuListener(new Simple.OnOpen(() -> {
            m.removeAll();
            ButtonGroup g = new ButtonGroup();
            for (boolean line : new boolean[]{false, true})
                choice(m, g, line ? "Line" : "Two dots", null, Look.base.pairLines == line, () -> pairLines(line));
        }));
        options(b, m);
    }

    void pairLines(boolean line) {
        Look l = Look.base.copy();
        l.pairLines = line;
        setBase(l);
        if (!canvas.page().atoms.isEmpty()) canvas.edit(() -> Look.apply(canvas.page(), l, Set.of("pairLines"), true, false));
        canvas.setTool(Tool.PAIR);
    }

    private void rGroupTool(JToolBar bar) {
        JToggleButton b = tool(bar, Tool.RGROUP);
        JPopupMenu m = new JPopupMenu();
        ButtonGroup g = new ButtonGroup();
        choice(m, g, "R", null, true, () -> rGroup("R"));
        choice(m, g, "R¹, R², R³… one after another", null, false, () -> {
            canvas.autoR = true;
            canvas.setTool(Tool.RGROUP);
        });
        m.addSeparator();
        JPanel grid = new JPanel(new GridLayout(0, 4, 2, 2));
        for (String s : new String[]{"R1", "R2", "R3", "R4", "R5", "R6", "R7", "R8", "R'", "R''", "X", "Y", "Z", "Ar", "X1", "X2"}) {
            JButton k = style(new JButton(Icons.text(Labels.markup(s))), s);
            k.addActionListener(e -> {
                m.setVisible(false);
                g.clearSelection();
                run(() -> rGroup(s));
            });
            grid.add(k);
        }
        m.add(grid);
        m.addSeparator();
        choice(m, g, "Other…", null, false, () -> {
            String s = JOptionPane.showInputDialog(this, "Label, e.g. R12", canvas.rGroup);
            if (s != null && !s.isBlank()) rGroup(s.trim());
        });
        options(b, m);
    }

    private void rGroup(String s) {
        canvas.autoR = false;
        canvas.rGroup = s;
        canvas.setTool(Tool.RGROUP);
    }

    /** Line width and dashes for new figures and the selected ones. */
    private JPopupMenu penMenu(Tool t) {
        JPopupMenu m = new JPopupMenu();
        m.addPopupMenuListener(new Simple.OnOpen(() -> {
            m.removeAll();
            ButtonGroup g = new ButtonGroup(), d = new ButtonGroup();
            for (double w : new double[]{0.15, 0.25, 0.5, 0.8, 1.2})
                choice(m, g, w + " mm", null, canvas.penWidth == w, () -> pen(t, f -> f.width = w, () -> canvas.penWidth = w));
            m.addSeparator();
            for (boolean on : new boolean[]{false, true})
                choice(m, d, on ? "Dashed" : "Solid", null, canvas.penDashed == on, () -> pen(t, f -> f.dashed = on, () -> canvas.penDashed = on));
        }));
        return m;
    }

    private void pen(Tool t, java.util.function.Consumer<Fig> c, Runnable set) {
        set.run();
        List<Fig> l = canvas.page().figs.stream().filter(f -> f.sel && f.kind != Fig.Kind.TEXT && f.kind != Fig.Kind.IMAGE).toList();
        if (!l.isEmpty()) canvas.edit(() -> l.forEach(c));
        canvas.setTool(t);
    }

    private JButton drop(JToolBar bar, String tip, JPopupMenu menu) {
        JButton b = style(new JButton("▾"), tip);
        b.setFont(b.getFont().deriveFont(10f));
        b.setMargin(new Insets(2, 0, 2, 0));
        b.addActionListener(e -> menu.show(b, 0, b.getHeight()));
        bar.add(b);
        return b;
    }

    private void buildGeneral() {
        ButtonGroup g = new ButtonGroup();
        for (JToggleButton b : new JToggleButton[]{structureMode, drawModeButton}) {
            b.setFocusable(false);
            b.setFont(b.getFont().deriveFont(Font.BOLD));
            g.add(b);
            general.add(b);
            b.addActionListener(e -> run(() -> setDrawMode(b == drawModeButton)));
        }
        structureMode.setToolTipText("Draw and edit chemical structures");
        drawModeButton.setToolTipText("Draw shapes, arrange whole objects");
        general.addSeparator();
        action(general, "new", "New document (Ctrl+N)", this::newDoc);
        action(general, "open", "Open (Ctrl+O)", this::openDialog);
        action(general, "save", "Save (Ctrl+S)", () -> save(canvas.doc(), false));
        action(general, "export", "Export picture or structure (Ctrl+E)", this::export);
        action(general, "print", "Print (Ctrl+P)", this::print);
        general.addSeparator();
        undoButton = action(general, "undo", "Undo (Ctrl+Z)", () -> canvas.undo(false));
        redoButton = action(general, "redo", "Redo (Ctrl+Y)", () -> canvas.undo(true));
        general.addSeparator();
        tool(general, Tool.ERASE);
        cutButton = action(general, "cut", "Cut (Ctrl+X)", this::cut);
        copyButton = action(general, "copy", "Copy (Ctrl+C)", this::copy);
        action(general, "paste", "Paste (Ctrl+V)", () -> paste(false));
        general.addSeparator();
        tool(general, Tool.FORMAT);
        action(general, "search", "Search for structure in files (Ctrl+Shift+U)", this::searchFiles);
        general.addSeparator();
        action(general, "zoomin", "Zoom in (Ctrl + wheel)", () -> zoomBy(1.25, null));
        action(general, "zoomout", "Zoom out", () -> zoomBy(0.8, null));
        zoomBox.setEditable(true);
        zoomBox.setMaximumSize(new Dimension(120, 28));
        zoomBox.setPreferredSize(new Dimension(120, 26));
        zoomBox.addActionListener(e -> {
            if (!zooming) run(() -> {
                applyZoom();
                if (zoomBox.getSelectedIndex() < 2) toPage();
            });
        });
        general.add(zoomBox);
        general.addSeparator();
        action(general, "template", "Template window (F5)", () -> showTemplates(false));
        action(general, "table", "Periodic table (F7)", this::showPeriodic);
        action(general, "name", "Structure from name (F8)", this::fromName);
        action(general, "naming", "Name for structure (Ctrl+Shift+I)", this::nameStructure);
        action(general, "database", "Find the drawn compound in databases: names, hazards, toxicity (Ctrl+Shift+D)", this::lookUp);
        action(general, "calc", "Calculate properties (Ctrl+Shift+P)", this::calculate);
        action(general, "properties", "Properties of the selection", this::showProperties);
    }

    private void buildStructure() {
        JToolBar b = structure;
        tool(b, Tool.SELECT);
        tool(b, Tool.ROTATE);
        tool(b, Tool.ROTATE3D);
        lasso(b);
        b.addSeparator();
        for (Tool t : new Tool[]{Tool.DRAW, Tool.CONTINUOUS, Tool.CHAIN}) tool(b, t);
        b.addSeparator();
        for (Tool t : new Tool[]{Tool.UP, Tool.DOWN, Tool.WAVY, Tool.BOLD, Tool.COORD, Tool.HBOND}) tool(b, t);
        specialBonds(b);
        delocalisation(b);
        multiCentre(b);
        tool(b, Tool.STEREO);
        JToggleButton rs = style(new JToggleButton(Icons.get("stereo")), "Show R/S and E/Z descriptors");
        rs.addActionListener(e -> run(() -> {
            canvas.doc().stereoLabels = rs.isSelected();
            canvas.doc().touched();
            canvas.changed();
        }));
        b.add(rs);
        stereoButton = rs;
        b.addSeparator();
        action(b, "numbers", "Number atoms automatically / remove numbers", () -> {
            boolean has = canvas.targetAtoms().stream().anyMatch(a -> !a.number.isEmpty());
            canvas.edit(() -> {
                if (has) canvas.targetAtoms().forEach(a -> a.number = "");
                else Ops.number(canvas.page(), canvas.targetAtoms());
            });
        });
        JToggleButton ar = style(new JToggleButton(Icons.get("aromatic")), "Show aromatic rings with circles (Ctrl+Shift+A)");
        ar.addActionListener(e -> run(() -> {
            canvas.doc().aromatic = ar.isSelected();
            canvas.doc().touched();
            canvas.changed();
        }));
        b.add(ar);
        aromaticButton = ar;
        b.addSeparator();
        tool(b, Tool.PLUS);
        arrowTool(b);
        noteTool(b);
        arcTool(b);
        tool(b, Tool.MAP);
        action(b, "scales", "Reaction calculator (Ctrl+Shift+Q)", this::reactionCalculator);
        tool(b, Tool.SCISSORS);
        bracketTool(b);
        b.addSeparator();
        for (Tool t : new Tool[]{Tool.CHANGE, Tool.SETH, Tool.SETV, Tool.FLIPBOND}) tool(b, t);
        action(b, "fliph", "Flip left to right", () -> canvas.edit(() -> Ops.flip(canvas.page(), true)));
        action(b, "flipv", "Flip top to bottom", () -> canvas.edit(() -> Ops.flip(canvas.page(), false)));
        b.addSeparator();
        tool(b, Tool.INSTANT);
        action(b, "clean", "Clean structure (F9)", this::clean);
        action(b, "view3d", "Show in 3D (Ctrl+Shift+3)", this::show3d);
    }

    private void specialBonds(JToolBar bar) {
        JToggleButton b = tool(bar, Tool.DASHED);
        for (Tool t : new Tool[]{Tool.DELOC, Tool.QUERY}) toolButtons.computeIfAbsent(t, k -> new ArrayList<>()).add(b);
        b.removeActionListener(b.getActionListeners()[0]);
        Tool[] now = {Tool.DASHED};
        b.addActionListener(e -> run(() -> canvas.setTool(now[0])));
        b.setToolTipText("Partial, delocalised and query bonds");
        JPopupMenu m = new JPopupMenu();
        for (Tool t : new Tool[]{Tool.DASHED, Tool.DELOC})
            m.add(new JMenuItem(t.title, Icons.get(t.name()))).addActionListener(e -> run(() -> {
                now[0] = t;
                b.setIcon(Icons.withOptions(Icons.get(t.name())));
                canvas.setTool(t);
            }));
        m.addSeparator();
        Search.BONDS.forEach((key, names) -> m.add(new JMenuItem("Query: " + names[1].toLowerCase(Locale.ROOT))).addActionListener(e -> run(() -> {
            now[0] = Tool.QUERY;
            canvas.query = key;
            b.setIcon(Icons.withOptions(Icons.get("QUERY")));
            canvas.setTool(Tool.QUERY);
        })));
        options(b, m);
    }

    private void delocalisation(JToolBar bar) {
        JButton b = action(bar, "delocalise", "Delocalisation curve in the selected rings and chains", () -> delocalise(true));
        JPopupMenu m = new JPopupMenu();
        m.add("Dashed curve").addActionListener(e -> run(() -> delocalise(true)));
        m.add("Solid curve").addActionListener(e -> run(() -> delocalise(false)));
        m.addSeparator();
        m.add("Remove curves").addActionListener(e -> run(() -> canvas.edit(() -> {
            List<Atom> t = canvas.targetAtoms();
            canvas.page().figs.removeIf(f -> f.on != null && t.containsAll(f.on));
        })));
        options(b, m);
    }

    private void delocalise(boolean dashed) {
        if (canvas.page().atoms.isEmpty()) return;
        Page p = canvas.page();
        List<Atom> t = canvas.targetAtoms();
        int[] n = {0};
        canvas.edit(() -> {
            // An existing curve is replaced, so the other kind can be chosen.
            p.figs.removeIf(f -> f.on != null && f.dashed != dashed && t.containsAll(f.on));
            n[0] = Ops.delocalise(p, t, dashed);
        });
        if (n[0] == 0) {
            canvas.doc().undoEmpty();
            canvas.changed();
            tell("Select a ring or at least three atoms in a row");
        }
    }

    private void multiCentre(JToolBar bar) {
        JButton b = action(bar, "multicentre", "Bond to the middle of the selected atoms: metal complexes and variable positions", () -> multiCentre("R"));
        JPopupMenu m = new JPopupMenu();
        m.add("Variable position of R").addActionListener(e -> run(() -> multiCentre("R")));
        m.add("Variable position of the chosen element").addActionListener(e -> run(() -> multiCentre(canvas.element)));
        m.addSeparator();
        for (String x : new String[]{"Fe", "Ru", "Co", "Ni", "Pd", "Cr", "Ti", "Zr"})
            m.add("Metal complex, " + x).addActionListener(e -> run(() -> multiCentre(x)));
        options(b, m);
    }

    private void multiCentre(String element) {
        Page p = canvas.page();
        Atom[] end = {null};
        canvas.edit(() -> {
            end[0] = Ops.multiCentre(p, element);
            if (end[0] == null) return;
            p.selectAll(false);
        });
        if (end[0] == null) {
            canvas.doc().undoEmpty();
            canvas.changed();
            tell("First select the atoms the bond should belong to together, for example a ring");
        }
    }

    private JToggleButton aromaticButton, stereoButton;

    private void lasso(JToolBar b) {
        JToggleButton l = style(new JToggleButton(Icons.get("lasso")), "Lasso / rectangle selection");
        l.addActionListener(e -> run(() -> canvas.lasso = l.isSelected()));
        b.add(l);
    }

    private void arrowTool(JToolBar b) {
        JToggleButton t = tool(b, Tool.ARROW);
        JPopupMenu m = new JPopupMenu();
        String[] names = {null, "Forward", "Resonance", "Equilibrium", "Retrosynthesis", "No reaction", "Single electron"};
        for (Fig.Head h : Fig.Head.values()) {
            if (h == Fig.Head.NONE) continue;
            m.add(names[h.ordinal()]).addActionListener(e -> run(() -> {
                canvas.head = h;
                toolButtons.get(Tool.ARROW).forEach(x -> x.setIcon(Icons.get("arrow-" + h)));
                canvas.setTool(Tool.ARROW);
            }));
            ((JMenuItem) m.getComponent(m.getComponentCount() - 1)).setIcon(Icons.get("arrow-" + h));
        }
        drop(b, "Arrow type", m);
    }

    private void noteTool(JToolBar b) {
        JToggleButton t = style(new JToggleButton(Icons.get("NOTE")), "Text above and below an arrow, with the text editor");
        t.addActionListener(e -> run(canvas::noteTool));
        toolButtons.computeIfAbsent(Tool.NOTE, k -> new ArrayList<>()).add(t);
        b.add(t);
    }

    private void bracketTool(JToolBar b) {
        tool(b, Tool.BRACKETS);
        JPopupMenu m = new JPopupMenu();
        for (Fig.Bracket k : Fig.Bracket.values()) {
            JMenuItem i = new JMenuItem(k.name().charAt(0) + k.name().substring(1).toLowerCase(Locale.ROOT), Icons.get("bracket-" + k));
            i.addActionListener(e -> run(() -> {
                canvas.bracket = k;
                toolButtons.get(Tool.BRACKETS).forEach(x -> x.setIcon(Icons.get("bracket-" + k)));
                canvas.setTool(Tool.BRACKETS);
            }));
            m.add(i);
        }
        m.addSeparator();
        m.add("Around the selection…").addActionListener(e -> run(() -> Dialogs.brackets(canvas)));
        drop(b, "Bracket type", m);
    }

    private void buildEditing() {
        JToolBar b = editing;
        tool(b, Tool.SELECT);
        tool(b, Tool.ROTATE);
        tool(b, Tool.NODES);
        lasso(b);
        b.addSeparator();
        action(b, "front", "Bring to front", () -> reorder(true));
        action(b, "back", "Send to back", () -> reorder(false));
        b.addSeparator();
        for (Ops.Align a : Ops.Align.values())
            action(b, "align-" + a, "Align " + a.name().toLowerCase(Locale.ROOT), () -> {
                if (canvas.page().hasSelection()) canvas.edit(() -> Ops.align(canvas.page(), a));
            });
        b.addSeparator();
        action(b, "fliph", "Flip left to right", () -> canvas.edit(() -> Ops.flip(canvas.page(), true)));
        action(b, "flipv", "Flip top to bottom", () -> canvas.edit(() -> Ops.flip(canvas.page(), false)));
        action(b, "distribute-h", "Equal horizontal gaps", () -> distribute(true));
        action(b, "distribute-v", "Equal vertical gaps", () -> distribute(false));
        b.addSeparator();
        action(b, "group", "Group / ungroup (Ctrl+G)", this::group);
        b.addSeparator();
        noteTool(b);
        action(b, "rot90", "Rotate by 90°", () -> canvas.edit(() -> Ops.rotate(canvas.page(), Math.PI / 2, canvas.page().hasSelection())));
    }

    private void buildAtoms() {
        action(atoms, "table", "Periodic table (F7)", this::showPeriodic);
        atoms.addSeparator();
        for (String s : ELEMENTS) addElement(s);
        atoms.addSeparator();
        tool(atoms, Tool.TEXT);
        tool(atoms, Tool.LABEL);
        rGroupTool(atoms);
        for (Tool t : new Tool[]{Tool.CHARGE_UP, Tool.CHARGE_DOWN, Tool.RADICAL}) tool(atoms, t);
        pairTool(atoms);
        tool(atoms, Tool.PROPS);
        JPopupMenu m = new JPopupMenu();
        m.add("Start and prefix…").addActionListener(e -> run(() -> {
            if (Dialogs.numbering(canvas)) canvas.setTool(Tool.NUMBER);
        }));
        options(tool(atoms, Tool.NUMBER), m);
    }

    private void addElement(String s) {
        if (elementButtons.containsKey(s)) return;
        Elements.Info i = Elements.ALL.get(s);
        JToggleButton b = style(new JToggleButton(Icons.text(s)), i == null ? s : i.name());
        b.addActionListener(e -> run(() -> {
            canvas.setElement(s);
            toolChanged();
        }));
        int at = elementButtons.size() + 2;
        elementButtons.put(s, b);
        atoms.add(b, Math.min(at, atoms.getComponentCount()));
        atoms.revalidate();
    }

    private void buildDrawing() {
        options(tool(drawing, Tool.LINE), penMenu(Tool.LINE));
        arcTool(drawing);
        for (Tool t : new Tool[]{Tool.CURVE, Tool.POLYLINE}) options(tool(drawing, t), penMenu(t));
        JPopupMenu m = new JPopupMenu();
        for (Fig.Head h : Fig.Head.values()) {
            JMenuItem i = new JMenuItem(h == Fig.Head.NONE ? "Plain line" : h.name().charAt(0) + h.name().substring(1).toLowerCase(Locale.ROOT), Icons.get("arrow-" + h));
            i.addActionListener(e -> run(() -> {
                canvas.head = h;
                arrowButton.setIcon(Icons.get("arrow-" + h));
            }));
            m.add(i);
        }
        arrowButton = style(new JButton(Icons.get("arrow-END")), "Line ending for lines, curves and polylines");
        arrowButton.addActionListener(e -> m.show(arrowButton, arrowButton.getWidth(), 0));
        drawing.add(arrowButton);
        drawing.addSeparator();
        for (Tool t : new Tool[]{Tool.RECT, Tool.ROUNDRECT, Tool.ELLIPSE, Tool.POLYGON, Tool.CALLOUT}) options(tool(drawing, t), penMenu(t));
        tool(drawing, Tool.TABLE);
        drawing.addSeparator();
        tool(drawing, Tool.TEXT);
        bracketButton = style(new JButton(Icons.get("BRACKETS")), "Brackets");
        bracketButton.addActionListener(e -> run(() -> canvas.setTool(Tool.BRACKETS)));
        drawing.add(bracketButton);
        action(drawing, "image", "Insert picture", this::insertImage);
        action(drawing, "shapes", "Orbitals, projections and diagrams", this::insertShape);
        JButton sym = style(new JButton(Icons.text("Ω")), "Insert a symbol into text");
        JPanel grid = new JPanel(new GridLayout(0, 10, 1, 1));
        for (String x : "° · • × ± ∓ − ≈ ≠ ≤ ≥ ∞ ∝ √ ∑ ∫ ∂ ∆ ∇ ‰ α β γ δ ε ζ η θ κ λ μ ν ξ π ρ σ τ φ χ ψ ω Γ Δ Θ Λ Π Σ Φ Ψ Ω → ← ↑ ↓ ⇌ ⇒ ↔ ⟶ ‡ † ′ ″ Å ℃ ½ ¼ ¾ – — … § ★".split(" ")) {
            if (new Font(Font.SANS_SERIF, Font.PLAIN, 12).canDisplayUpTo(x) >= 0) continue;
            JButton k = style(new JButton(x), null);
            k.addActionListener(e -> {
                symbols.setVisible(false);
                canvas.insertSymbol(x);
            });
            grid.add(k);
        }
        symbols.add(grid);
        sym.addActionListener(e -> symbols.show(sym, sym.getWidth(), 0));
        drawing.add(sym);
    }

    private void buildReferences() {
        action(references, "name", "Structure from name (F8)", this::fromName);
        action(references, "radicals", "Table of radicals (F6)", this::showRadicals);
        references.addSeparator();
        ring("benzene", "Benzene", 6, true);
        String[] names = {"Cyclopropane", "Cyclobutane", "Cyclopentane", "Cyclohexane", "Cycloheptane", "Cyclooctane"};
        for (int n : new int[]{6, 5, 4, 3, 7, 8}) ring("ring" + n, names[n - 3], n, false);
        references.addSeparator();
        for (String s : new String[]{"Ph", "t-Bu", "i-Pr", "OMe", "CHO", "COOH", "COCH3", "CN", "NH2", "NO2", "SO3H", "CF3"}) {
            JButton b = style(new JButton(Icons.text(s)), s + " – click an atom to attach, Shift+click to replace it, Tab to mirror");
            b.addActionListener(e -> run(() -> radical(s)));
            references.add(b);
        }
        references.addSeparator();
        action(references, "user", "My templates", () -> showTemplates(true));
        structureOnly.add(references);
    }

    private void showSymbols() {
        symbols.show(textBar.symbol, 0, textBar.symbol.getHeight());
    }

    private void ring(String icon, String tip, int n, boolean aromatic) {
        action(references, icon, tip + " – click an atom to attach, a bond to fuse", () -> canvas.setTemplate(Template.ring(n, aromatic)));
    }

    private JPanel palette() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(3, 6, 1, 6));
        p.add(swatch(null));
        for (int c : PALETTE) p.add(swatch(new Color(c)));
        JButton more = style(new JButton("More…"), "Any colour");
        more.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, "Colour of the selection", Color.BLACK);
            TextEditor t = canvas.textEditor();
            if (c != null && t != null) t.format(m -> m.color(c));
            else if (c != null) run(() -> paintSelection(c, false));
        });
        p.add(Box.createHorizontalStrut(6));
        p.add(more);
        p.add(Box.createHorizontalGlue());
        hint.setForeground(UIManager.getColor("Label.disabledForeground"));
        p.add(hint);
        return p;
    }

    private JComponent swatch(Color c) {
        JComponent s = new JComponent() {
            @Override
            protected void paintComponent(Graphics g) {
                g.setColor(c == null ? Color.WHITE : c);
                g.fillRect(0, 0, getWidth() - 1, getHeight() - 1);
                g.setColor(Color.GRAY);
                g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                if (c == null) {
                    g.setColor(Painter.ERROR);
                    g.drawLine(2, getHeight() - 3, getWidth() - 3, 2);
                }
            }
        };
        s.setPreferredSize(new Dimension(20, 18));
        s.setMaximumSize(new Dimension(20, 18));
        s.setToolTipText(c == null ? "Default colour (right click: no fill)" : "Colour the selection (right click: fill)");
        s.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                TextEditor t = canvas.textEditor();
                if (t != null && !SwingUtilities.isRightMouseButton(e)) {
                    t.format(m -> m.color(c));
                    t.requestFocusInWindow();
                } else run(() -> paintSelection(c, SwingUtilities.isRightMouseButton(e)));
            }
        });
        return s;
    }

    private void paintSelection(Color c, boolean fill) {
        Page p = canvas.page();
        if (!p.hasSelection()) return;
        canvas.edit(() -> {
            for (Fig f : p.figs)
                if (f.sel) {
                    if (fill) f.fill = c;
                    else f.style("stroke", c);
                }
            if (fill) return;
            for (Atom a : p.atoms) if (a.sel) a.color = c;
            for (Bond b : p.bonds) if (b.sel) b.color = c;
        });
    }

    private JPanel status() {
        JPanel p = new JPanel();
        p.setLayout(new BoxLayout(p, BoxLayout.X_AXIS));
        p.setBorder(BorderFactory.createEmptyBorder(1, 8, 3, 8));
        p.add(fileLabel);
        p.add(Box.createHorizontalStrut(24));
        JToolBar nav = bar(false);
        action(nav, "prev", "Previous page (Page Up)", () -> canvas.goTo(canvas.doc().cur - 1));
        nav.add(pageLabel);
        action(nav, "next", "Next page (Page Down)", () -> canvas.goTo(canvas.doc().cur + 1));
        nav.setMaximumSize(new Dimension(190, 30));
        p.add(nav);
        p.add(Box.createHorizontalGlue());
        p.add(formulaLabel);
        return p;
    }

    // ---- menus ---------------------------------------------------------------------------------

    private JMenuItem item(JMenu m, String text, String key, Runnable r) {
        JMenuItem i = new JMenuItem(text);
        if (key != null) i.setAccelerator(KeyStroke.getKeyStroke(key));
        i.addActionListener(e -> run(r));
        m.add(i);
        return i;
    }

    private JCheckBoxMenuItem check(JMenu m, String text, String key, boolean on, java.util.function.Consumer<Boolean> r) {
        JCheckBoxMenuItem i = new JCheckBoxMenuItem(text, on);
        if (key != null) i.setAccelerator(KeyStroke.getKeyStroke(key));
        i.addActionListener(e -> run(() -> {
            r.accept(i.isSelected());
            Settings.save();
            canvas.repaint();
        }));
        m.add(i);
        return i;
    }

    private static JMenu menu(JMenuBar b, String text, char mnemonic) {
        JMenu m = new JMenu(text);
        m.setMnemonic(mnemonic);
        b.add(m);
        return m;
    }

    private JMenuBar menu() {
        JMenuBar b = new JMenuBar();
        JMenu f = menu(b, "File", 'F');
        item(f, "New", "ctrl N", this::newDoc);
        item(f, "Open…", "ctrl O", this::openDialog);
        f.add(recent);
        fillRecent();
        item(f, "Close", "ctrl W", () -> close(canvas.doc()));
        f.addSeparator();
        item(f, "Save", "ctrl S", () -> save(canvas.doc(), false));
        item(f, "Save As…", "ctrl shift S", () -> save(canvas.doc(), true));
        item(f, "Save All", "shift F12", () -> List.copyOf(docs).forEach(d -> save(d, false)));
        f.addSeparator();
        item(f, "Import Structure…", "ctrl I", this::importFile);
        item(f, "Export…", "ctrl E", this::export);
        f.addSeparator();
        item(f, "Page Setup…", null, () -> Dialogs.pageSetup(canvas));
        item(f, "Print…", "ctrl P", this::print);
        f.addSeparator();
        item(f, "Exit", "alt X", this::exit);

        JMenu e = menu(b, "Edit", 'E');
        item(e, "Undo", "ctrl Z", () -> canvas.undo(false));
        item(e, "Redo", "ctrl Y", () -> canvas.undo(true));
        e.addSeparator();
        item(e, "Cut", "ctrl X", this::cut);
        item(e, "Copy", "ctrl C", this::copy);
        item(e, "Copy as SMILES", "ctrl shift K", () -> copyText(Chem::smiles, true));
        item(e, "Copy as InChI", null, () -> copyText(m -> Chem.inchi(m).getInchi(), false));
        item(e, "Copy as Molfile", null, () -> copyText(Chem::molfile, true));
        item(e, "Paste", "ctrl V", () -> paste(false));
        item(e, "Paste in Place", "ctrl shift V", () -> paste(true));
        item(e, "Delete", null, canvas::deleteSelection);
        e.addSeparator();
        item(e, "Select All", "ctrl A", () -> {
            canvas.page().selectAll(true);
            canvas.setTool(Tool.SELECT);
            selectionChanged();
        });

        JMenu p = menu(b, "Pages", 'P');
        item(p, "New", null, () -> addPage(1));
        item(p, "Insert Before", "shift F3", () -> addPage(0));
        item(p, "Delete", "shift F4", this::deletePage);
        item(p, "Rename…", null, () -> {
            String s = JOptionPane.showInputDialog(this, "Page name", canvas.page().name);
            if (s != null) canvas.edit(() -> canvas.page().name = s.trim());
        });
        item(p, "Move Up", null, () -> movePage(-1));
        item(p, "Move Down", null, () -> movePage(1));
        p.addSeparator();
        item(p, "Previous", "PAGE_UP", () -> canvas.goTo(canvas.doc().cur - 1));
        item(p, "Next", "PAGE_DOWN", () -> canvas.goTo(canvas.doc().cur + 1));
        item(p, "First", "ctrl HOME", () -> canvas.goTo(0));
        item(p, "Last", "ctrl END", () -> canvas.goTo(canvas.doc().pages.size() - 1));

        JMenu t = menu(b, "Tools", 'T');
        item(t, "Properties", "alt shift S", this::showProperties);
        item(t, "Clean Structure", "F9", this::clean);
        item(t, "Rotate…", "ctrl alt R", () -> askNumber("Rotate by (degrees, clockwise)", 90, v -> Ops.rotate(canvas.page(), Math.toRadians(v), canvas.page().hasSelection())));
        item(t, "Resize…", "ctrl R", () -> askNumber("Scale to (percent)", 100, v -> {
            if (v <= 0) return;
            var r = canvas.page().bounds(canvas.page().hasSelection());
            if (r == null) return;
            AffineTransform x = new AffineTransform();
            x.translate(r.getCenterX(), r.getCenterY());
            x.scale(v / 100, v / 100);
            x.translate(-r.getCenterX(), -r.getCenterY());
            canvas.page().transform(x, canvas.page().hasSelection());
            if (Settings.scaleLook) Ops.scaleLooks(canvas.page(), canvas.page().hasSelection(), v / 100);
        }));
        t.addSeparator();
        item(t, "Show / Hide Aromaticity", "ctrl shift A", () -> aromaticButton.doClick());
        item(t, "Expand Group Labels", "ctrl shift F", () -> canvas.edit(() -> Labels.expand(canvas.page(), canvas.targetAtoms())));
        item(t, "Add Explicit Hydrogens", "ctrl shift Y", () -> canvas.edit(() -> Ops.addHydrogens(canvas.page(), canvas.targetAtoms())));
        item(t, "Remove Explicit Hydrogens", "ctrl shift R", () -> canvas.edit(() -> Ops.removeHydrogens(canvas.page(), canvas.targetAtoms())));
        t.addSeparator();
        item(t, "Check Structure", "ctrl shift E", this::checkStructure);
        item(t, "Tautomeric Forms…", "ctrl shift T", () -> isomers("Tautomeric Forms", Chem::tautomers, "There are no other tautomers."));
        item(t, "Stereoisomers…", null, () -> isomers("Stereoisomers", Chem::stereoisomers, "All stereocentres are defined, or there are none."));
        item(t, "Fragment Masses (Scissors)", null, () -> canvas.setTool(Tool.SCISSORS));
        t.addSeparator();
        item(t, "Bring Bonds to Front", "ctrl F", () -> reorder(true));
        item(t, "Send Bonds to Back", "ctrl K", () -> reorder(false));
        item(t, "Auto Numbering", "ctrl shift N", () -> canvas.edit(() -> Ops.number(canvas.page(), canvas.targetAtoms())));
        item(t, "Clear Numbering", "ctrl shift L", () -> canvas.edit(() -> canvas.targetAtoms().forEach(a -> a.number = "")));
        item(t, "Clear Atom Mapping", null, () -> canvas.edit(() -> canvas.targetAtoms().forEach(a -> a.map = 0)));
        t.addSeparator();
        item(t, "3D Structure", "ctrl shift 3", this::show3d);
        item(t, "Export 3D Structure…", null, this::export3d);
        t.addSeparator();
        JMenu g = new JMenu("Generate");
        item(g, "Name for Structure", "ctrl shift I", this::nameStructure);
        item(g, "SMILES", null, () -> show("SMILES", Chem::smiles, true));
        item(g, "InChI", null, () -> show("InChI", m -> {
            var i = Chem.inchi(m);
            return i.getInchi() + "\n" + i.getInchiKey();
        }, false));
        item(g, "Structure from Name…", "ctrl shift G", this::fromName);
        item(g, "Structure from SMILES or InChI…", "ctrl shift M", this::fromText);
        t.add(g);
        item(t, "Search for Structure in Files…", "ctrl shift U", this::searchFiles);
        item(t, "Find Drawn Compound in Databases", "ctrl shift D", this::lookUp);
        item(t, "Find Compound by Name in Databases…", "ctrl shift B", this::findCompound);
        item(t, "Peptide Sequence…", null, this::sequence);
        item(t, "Reaction Calculator…", "ctrl shift Q", this::reactionCalculator);
        item(t, "Calculate…", "ctrl shift P", this::calculate);

        JMenu ob = menu(b, "Object", 'b');
        item(ob, "Properties", "ctrl shift O", this::showProperties);
        item(ob, "Text above and below Arrow", null, canvas::noteTool);
        item(ob, "Copy Style to Others", null, () -> canvas.setTool(Tool.FORMAT));
        ob.addSeparator();
        item(ob, "Group / Ungroup", "ctrl G", this::group);
        item(ob, "Bring to Front", null, () -> reorder(true));
        item(ob, "Send to Back", null, () -> reorder(false));
        ob.addSeparator();
        for (Ops.Align a : Ops.Align.values())
            item(ob, "Align " + a.name().charAt(0) + a.name().substring(1).toLowerCase(Locale.ROOT), null, () -> {
                if (canvas.page().hasSelection()) canvas.edit(() -> Ops.align(canvas.page(), a));
            });
        item(ob, "Distribute Horizontally", null, () -> distribute(true));
        item(ob, "Distribute Vertically", null, () -> distribute(false));
        ob.addSeparator();
        item(ob, "Fit to Page Width", null, () -> fit(true));
        item(ob, "Fit to Page Height", null, () -> fit(false));
        item(ob, "Flip Left to Right", null, () -> canvas.edit(() -> Ops.flip(canvas.page(), true)));
        item(ob, "Flip Top to Bottom", null, () -> canvas.edit(() -> Ops.flip(canvas.page(), false)));
        item(ob, "Rotate by 90°", null, () -> canvas.edit(() -> Ops.rotate(canvas.page(), Math.PI / 2, canvas.page().hasSelection())));
        ob.addSeparator();
        item(ob, "Connect Lines", null, () -> maybe(Ops::connect, "Select at least two lines"));
        item(ob, "Convert to Polyline", null, () -> maybe(p1 -> Ops.toPolyline(p1) > 0, "Select lines, arcs or shapes"));
        item(ob, "Brackets around Selection…", null, () -> Dialogs.brackets(canvas));

        JMenu m = menu(b, "Templates", 'm');
        item(m, "Template Window", "F5", () -> showTemplates(false));
        item(m, "Table of Radicals", "F6", this::showRadicals);
        item(m, "Periodic Table", "F7", this::showPeriodic);
        item(m, "Structure from Name", "F8", this::fromName);
        item(m, "Orbitals and Diagrams…", null, this::insertShape);
        m.addSeparator();
        item(m, "Save as User Template…", null, this::saveTemplate);
        item(m, "My Templates", null, () -> showTemplates(true));

        JMenu o = menu(b, "Options", 'O');
        check(o, "Show Grid", "ctrl shift W", Settings.grid, v -> Settings.grid = v);
        check(o, "Snap on Grid", "ctrl Q", Settings.snap, v -> Settings.snap = v);
        check(o, "Colour Atoms by Element", null, Look.base.colors, v -> {
            Look l = Look.base.copy();
            l.colors = v;
            setBase(l);
            canvas.edit(() -> canvas.doc().pages.forEach(x -> x.atoms.forEach(a -> a.look = Look.of(a).with(l, Set.of("colors")))));
        });
        check(o, "Dark Theme", null, Settings.dark, v -> {
            Settings.dark = v;
            Main.theme();
            FlatLaf.updateUI();
            for (Tool x : toolButtons.keySet()) toolButtons.get(x).forEach(Component::repaint);
        });
        o.addSeparator();
        item(o, "Preferences…", "ctrl COMMA", () -> {
            if (Dialogs.preferences(this, this::setBase)) canvas.repaint();
            if (properties != null) properties.refresh();
        });

        documentsMenu.setMnemonic('D');
        b.add(documentsMenu);
        JMenu h = menu(b, "Help", 'H');
        item(h, "Mouse and Keyboard", "F1", this::help);
        item(h, "Check for Updates", null, () -> checkUpdates(true));
        check(h, "Update Automatically", null, Settings.updates, v -> Settings.updates = v);
        item(h, "About MolBoard", null, () -> JOptionPane.showMessageDialog(this,
                "MolBoard " + (Updater.VERSION == null ? "(development)" : Updater.VERSION) + "\nA free structure editor.\n\nChemistry by the Chemistry Development Kit (LGPL),\nnames by OPSIN and Orthonym (MIT), look by FlatLaf (Apache 2.0),",
                "About", JOptionPane.PLAIN_MESSAGE, new ImageIcon(appIcon(64))));
        return b;
    }

    private void askNumber(String q, double dflt, java.util.function.DoubleConsumer r) {
        String s = JOptionPane.showInputDialog(this, q, String.valueOf((int) dflt));
        if (s == null) return;
        try {
            double v = Double.parseDouble(s.trim().replace(',', '.'));
            canvas.edit(() -> r.accept(v));
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "\"" + s + "\" is not a number");
        }
    }

    // ---- state shown in the window -------------------------------------------------------------

    void setDrawMode(boolean draw) {
        canvas.drawMode = draw;
        (draw ? drawModeButton : structureMode).setSelected(true);
        String card = draw ? "draw" : "structure";
        ((CardLayout) left.getLayout()).show(left, card);
        ((CardLayout) second.getLayout()).show(second, canvas.textEditor() != null ? "text" : card);
        for (Component c : structureOnly) c.setVisible(!draw);
        canvas.setTool(draw ? Tool.SELECT : Tool.DRAW);
        revalidate();
    }

    @Override
    public void textEditing(TextEditor e) {
        boolean start = e != null && !editingText;
        if (start) textBar.edit(e);
        else if (e == null) textBar.edit(null);
        else textBar.refresh();
        if (start || e == null) {
            editingText = e != null;
            ((CardLayout) second.getLayout()).show(second, start ? "text" : canvas.drawMode ? "draw" : "structure");
            hint.setText(start && e.slot != null && e.slot.part() == Slot.Part.CELL ? "Tab goes to the next cell, after the last one it adds a row. Enter goes down, Esc ends"
                    : start && e.slot != null ? "Tab goes to the other text. Numbers in formulas go down by themselves, Ctrl+Z takes it back; Esc or a click outside ends"
                    : start ? "Ctrl+↓ subscript, Ctrl+↑ superscript, Ctrl+B bold. Select a part to change just that; Esc or a click outside ends" : hintFor(canvas.tool));
        }
    }

    private boolean editingText;

    @Override
    public void toolChanged() {
        // One button can stand for several tools.
        toolButtons.values().forEach(l -> l.forEach(b -> b.setSelected(false)));
        toolButtons.getOrDefault(canvas.tool, List.of()).forEach(b -> b.setSelected(true));
        if (!elementButtons.containsKey(canvas.element)) addElement(canvas.element);
        elementButtons.forEach((s, b) -> b.setSelected(canvas.tool.usesElement() && s.equals(canvas.element)));
        hint.setText(hintFor(canvas.tool));
        canvas.setCursor(Cursor.getPredefinedCursor(switch (canvas.tool) {
            case SELECT, ROTATE, ROTATE3D, NODES -> Cursor.DEFAULT_CURSOR;
            case TEXT -> Cursor.TEXT_CURSOR;
            default -> Cursor.CROSSHAIR_CURSOR;
        }));
    }

    private String hintFor(Tool t) {
        return switch (t) {
            case SELECT -> "Drag to move, Ctrl+drag to copy, double-click for properties. Right click: rotate";
            case ROTATE -> "Drag to rotate, Shift for 15° steps, handles resize. Right click: move";
            case DRAW -> "Click an atom to add a bond, a bond to change its order. Right click: continuous drawing";
            case CONTINUOUS -> "Click from atom to atom, Esc to stop. Right click: draw bond by bond";
            case CHAIN -> "Drag to draw a chain, Tab flips it, Ctrl makes it straight";
            case TEMPLATE -> "Click an atom to attach, Shift+click to replace it, a bond to fuse, Tab to mirror. Right click ends";
            case INSTANT -> "Click an atom or bond of the structure to pick it up";
            case CHANGE -> "Click a double bond, hydrogens or a label to move it; a single bond to bring it to front";
            case ARC -> "Drag from start to end. " + (canvas.arcAuto ? "The side is chosen by the free space, Tab turns it over" : "Tab turns it over") + ". Right click the button for curvature, side and ending";
            case NOTE -> "Click above or below an arrow and type; Tab goes to the other side. Works at brackets too";
            case RGROUP -> "Click an atom to replace it with " + (canvas.autoR ? "R1, R2, R3…" : canvas.rGroup) + ". Right click the button for indices";
            case MAP -> "Drag from a reactant atom to the matching product atom; click clears";
            case DASHED, DELOC -> "Click an atom to add the bond, click a bond to change it. Right click the button for other kinds";
            case QUERY -> "Click bonds that may differ when searching in files; click again to clear";
            case STEREO -> "Click a stereocentre to go through R, S and none; click a double bond to swap E and Z";
            case SCISSORS -> "Click a bond to show the formula and exact mass of both fragments";
            case PAIR -> "Click an atom to add lone pairs, up to four; one more click removes them. Right click the button for dots or lines";
            case FORMAT -> "Click the object to take the style from, then the objects to change";
            case PASTE -> "Click to place, near an atom it joins (Shift: does not). Ctrl+click places more, ← → turn, Tab mirrors, Esc cancels. Drag to size a picture";
            case TEXT -> "Click and type, or drag a box in which the lines will be broken. Click a text to edit it";
            case TABLE -> "Drag to outline the table";
            case CALLOUT -> "Drag the box and type. Move the tip with Edit nodes";
            case CURVE, POLYLINE, POLYGON -> "Click to add points, double-click or right click to finish";
            case ARROW -> "Drag or click to place. The next button adds the text above and below it";
            case UP, DOWN, WAVY, BOLD, COORD, HBOND -> "Click an atom to add the bond, click a bond to change it, again to turn it round";
            default -> t.title;
        };
    }

    @Override
    public void documentChanged() {
        Doc d = canvas.doc();
        setTitle((d.dirty ? "● " : "") + d.name() + " – MolBoard");
        fileLabel.setText(d.name());
        String n = d.page().name;
        pageLabel.setText(" Page " + (d.cur + 1) + "/" + d.pages.size() + (n.isEmpty() ? " " : ": " + n + " "));
        aromaticButton.setSelected(d.aromatic);
        stereoButton.setSelected(d.stereoLabels);
        undoButton.setEnabled(d.canUndo());
        redoButton.setEnabled(d.canRedo());
        documentsMenu.removeAll();
        item(documentsMenu, "Next", "ctrl TAB", () -> cycle(1));
        item(documentsMenu, "Previous", "ctrl shift TAB", () -> cycle(-1));
        documentsMenu.addSeparator();
        for (Doc x : docs) {
            JRadioButtonMenuItem i = new JRadioButtonMenuItem(x.name() + (x.dirty ? " ●" : ""), x == d);
            i.addActionListener(e -> run(() -> show(x)));
            documentsMenu.add(i);
        }
        scroll.getColumnHeader().getView().repaint();
        scroll.getRowHeader().getView().repaint();
    }

    @Override
    public void selectionChanged() {
        boolean s = canvas.page().hasSelection();
        cutButton.setEnabled(s);
        copyButton.setEnabled(!canvas.page().isEmpty());
        if (properties != null) properties.refreshSoon();
        formulaTimer.restart();
    }

    private final Latest<String> formula = new Latest<>();

    /** Formula and mass of the selection in the status bar, worked out in the background. */
    private void updateFormula() {
        Page p = canvas.page().copy();
        formula.ask(() -> {
            if (p.atoms.isEmpty()) return "";
            try {
                var f = Chem.sum(p);
                return f.text() + "    " + String.format(Locale.ROOT, "%.3f g/mol", Chem.mass(f.formula())) + f.note();
            } catch (Exception e) {
                return e.getMessage() == null ? "" : e.getMessage();
            }
        }, formulaLabel::setText);
    }

    @Override
    public String askLabel(String current) {
        return Dialogs.askLabel(this, current);
    }

    @Override
    public void editProperties(Atom a) {
        Dialogs.atomProperties(canvas, a);
    }

    @Override
    public void showProperties() {
        if (properties == null) properties = new Properties(this, canvas);
        properties.setVisible(true);
        properties.refresh();
    }

    // ---- zoom ----------------------------------------------------------------------------------

    /** Moves the view sideways to the page, away from things lying next to it. */
    private void toPage() {
        JViewport v = scroll.getViewport();
        canvas.look(v, new Point((int) ((canvas.left - Canvas.PAD) * canvas.zoom), v.getViewPosition().y));
    }

    private void applyZoom() {
        Dimension v = scroll.getViewport().getExtentSize();
        if (v.width < 50) return;
        Point o = scroll.getViewport().getViewPosition();
        double x = canvas.toMmX(o.x), y = canvas.toMmY(o.y);
        Doc d = canvas.doc();
        Object s = zoomBox.getSelectedItem();
        double w = v.width / (d.width + 2 * Canvas.PAD);
        if ("Page width".equals(s)) canvas.setZoom(w);
        else if ("Whole page".equals(s)) canvas.setZoom(Math.min(w, v.height / (d.height + 2 * Canvas.PAD)));
        else
            try {
                canvas.setZoom(Double.parseDouble(String.valueOf(s).replaceAll("[^0-9.]", "")) / 100 * SCREEN);
            } catch (NumberFormatException e) {
                // keep the current zoom
            }
        canvas.look(scroll.getViewport(), new Point((int) Math.round((x + canvas.left) * canvas.zoom), (int) Math.round((y + canvas.top) * canvas.zoom)));
        syncRulers();
    }

    private void syncRulers() {
        for (JViewport h : new JViewport[]{scroll.getColumnHeader(), scroll.getRowHeader()}) {
            h.getView().revalidate();
            h.getView().repaint();
        }
    }

    /** Zooms around the given point of the viewport, or its centre. */
    private void zoomBy(double k, Point at) {
        JViewport v = scroll.getViewport();
        if (at == null) at = new Point(v.getWidth() / 2, v.getHeight() / 2);
        Point o = v.getViewPosition();
        double x = canvas.toMmX(o.x + at.x), y = canvas.toMmY(o.y + at.y);
        canvas.setZoom(canvas.zoom * k);
        zooming = true;
        zoomBox.setSelectedItem(Math.round(canvas.zoom / SCREEN * 100) + " %");
        zooming = false;
        scroll.validate();
        int nx = (int) ((x + canvas.left) * canvas.zoom - at.x), ny = (int) ((y + canvas.top) * canvas.zoom - at.y);
        v.setViewPosition(new Point(Math.max(0, Math.min(nx, canvas.getWidth() - v.getWidth())), Math.max(0, Math.min(ny, canvas.getHeight() - v.getHeight()))));
        syncRulers();
    }

    private final Swipe.Lock lock = new Swipe.Lock();
    private double rest;

    private void wheel(MouseWheelEvent e) {
        if (e.isControlDown()) {
            zoomBy(Math.pow(1.12, -e.getPreciseWheelRotation()), SwingUtilities.convertPoint(scroll, e.getPoint(), scroll.getViewport()));
            return;
        }
        if (!lock.allows(e.isShiftDown(), e.getPreciseWheelRotation(), e.getWhen())) return;
        JScrollBar b = e.isShiftDown() ? scroll.getHorizontalScrollBar() : scroll.getVerticalScrollBar();
        double way = e.getPreciseWheelRotation() * 70 + rest; // touchpads on Windows send parts of a pixel
        b.setValue(b.getValue() + (int) way);
        rest = way - (int) way;
    }

    // ---- documents and files -------------------------------------------------------------------

    private void show(Doc d) {
        canvas.setDoc(d);
        applyZoom();
        toolChanged();
    }

    private void cycle(int step) {
        show(docs.get(Math.floorMod(docs.indexOf(canvas.doc()) + step, docs.size())));
    }

    private void newDoc() {
        Doc d = new Doc();
        docs.add(d);
        show(d);
    }

    /** An untouched empty document gives way to the opened one. */
    private void addDoc(Doc d) {
        Doc old = canvas.doc();
        if (old.file == null && !old.dirty) docs.remove(old);
        docs.add(d);
        show(d);
    }

    void open(File f) {
        for (Doc d : docs)
            if (f.equals(d.file)) {
                show(d);
                return;
            }
        try {
            addDoc(FileIO.open(f));
            remember(f);
            Settings.PREFS.put("dir", String.valueOf(f.getParent()));
        } catch (Exception e) {
            Dialogs.error(this, new Exception("Cannot open " + f.getName() + ": " + e.getMessage()));
        }
    }

    private JFileChooser chooser() {
        return new JFileChooser(Settings.PREFS.get("dir", System.getProperty("user.home")));
    }

    private static final FileNameExtensionFilter STRUCTURES = new FileNameExtensionFilter("Structures (mol, sdf, smi, inchi)", "mol", "sdf", "sd", "smi", "smiles", "inchi", "txt");

    private void openDialog() {
        JFileChooser c = chooser();
        c.setMultiSelectionEnabled(true);
        c.setFileFilter(new FileNameExtensionFilter("Documents and structures", "mbd", "mol", "sdf", "sd", "smi", "smiles", "inchi", "txt"));
        if (c.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) for (File f : c.getSelectedFiles()) open(f);
    }

    private void importFile() {
        JFileChooser c = chooser();
        c.setFileFilter(STRUCTURES);
        if (c.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            canvas.insert(FileIO.open(c.getSelectedFile()).page(), false);
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    private boolean confirmOverwrite(File f) {
        return !f.exists() || JOptionPane.showConfirmDialog(this, f.getName() + " already exists. Replace it?", "MolBoard",
                JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.YES_OPTION;
    }

    private boolean save(Doc d, boolean as) {
        canvas.finishText();
        File f = d.file;
        if (f == null || as) {
            JFileChooser c = chooser();
            c.setFileFilter(new FileNameExtensionFilter("MolBoard document (*.mbd)", FileIO.EXT));
            c.setSelectedFile(new File(d.name().replaceFirst("\\.mbd$", "") + "." + FileIO.EXT));
            if (c.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return false;
            f = c.getSelectedFile();
            if (!FileIO.extension(f).equals(FileIO.EXT)) f = new File(f.getPath() + "." + FileIO.EXT);
            if (!confirmOverwrite(f)) return false;
        }
        try {
            FileIO.write(f.toPath(), FileIO.toBytes(d));
        } catch (Exception e) {
            Dialogs.error(this, new Exception("Cannot save: " + e.getMessage()));
            return false;
        }
        d.file = f;
        d.dirty = false;
        Settings.PREFS.put("dir", String.valueOf(f.getParent()));
        dropAutosave(d);
        remember(f);
        documentChanged();
        return true;
    }

    /** Offers to save; false means the user changed their mind. */
    private boolean settle(Doc d) {
        if (!d.dirty) return true;
        show(d);
        String[] o = {"Save", "Don't Save", "Cancel"};
        int r = JOptionPane.showOptionDialog(this, "Save changes to " + d.name() + "?", "MolBoard", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[0]);
        return r == 0 ? save(d, false) : r == 1;
    }

    private void close(Doc d) {
        if (!settle(d)) return;
        dropAutosave(d);
        int i = docs.indexOf(d);
        docs.remove(d);
        if (docs.isEmpty()) docs.add(new Doc());
        show(docs.get(Math.min(i, docs.size() - 1)));
    }

    /** Downloads a new version in the background. Unless asked for, it stays silent when there is none or no connection. */
    void checkUpdates(boolean asked) {
        if (updating) return;
        updating = true;
        if (asked) tell("Looking for a new version…");
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() throws Exception {
                return Updater.update();
            }

            @Override
            protected void done() {
                updating = false;
                try {
                    String v = get();
                    if (v != null) offerRestart(v);
                    if (asked) tell(v == null ? "This is the newest version" : "MolBoard " + v + " is ready, it will start next time");
                } catch (Exception e) {
                    if (asked) tell("Could not look for updates: " + (e.getCause() == null ? e : e.getCause()).getMessage());
                }
            }
        }.execute();
    }

    private boolean updating;
    private JButton restartButton;

    private void offerRestart(String version) {
        if (restartButton == null) {
            restartButton = new JButton();
            restartButton.setFocusable(false);
            restartButton.setToolTipText("The new version is downloaded. It starts by itself next time, or right now with this button");
            restartButton.addActionListener(e -> {
                restarting = true;
                exit();
                restarting = false;
            });
            getJMenuBar().add(Box.createHorizontalGlue());
            getJMenuBar().add(restartButton);
        }
        restartButton.setText("Restart to Update to " + version);
        getJMenuBar().revalidate();
    }

    private boolean restarting;

    private void exit() {
        canvas.finishText();
        for (Doc d : List.copyOf(docs)) if (!settle(d)) return;
        docs.forEach(this::dropAutosave);
        Settings.save();
        dispose();
        if (restarting)
            try {
                Updater.restart();
            } catch (java.io.IOException e) {
                // the user can start it by hand
            }
        System.exit(0);
    }

    // ---- autosave ------------------------------------------------------------------------------

    private final Map<Doc, Path> autosaves = new IdentityHashMap<>();
    private final Map<Doc, Long> savedRevision = new IdentityHashMap<>();
    private int autosaveCounter;

    void autosave() {
        for (Doc d : docs) {
            if (!d.dirty || Objects.equals(savedRevision.get(d), d.revision)) continue;
            try {
                Path dir = Files.createDirectories(Settings.dataDir().resolve("autosave"));
                Path f = autosaves.computeIfAbsent(d, x -> dir.resolve(ProcessHandle.current().pid() + "-" + (++autosaveCounter) + "." + FileIO.EXT));
                FileIO.write(f, FileIO.toBytes(d));
                savedRevision.put(d, d.revision);
            } catch (Exception e) {
                System.err.println("Autosave failed: " + e.getMessage());
            }
        }
    }

    private void dropAutosave(Doc d) {
        Path f = autosaves.remove(d);
        savedRevision.remove(d);
        if (f != null)
            try {
                Files.deleteIfExists(f);
            } catch (java.io.IOException e) {
                System.err.println("Cannot remove " + f);
            }
    }

    /** Offers documents left behind by a session that ended unexpectedly. */
    void recover() {
        Path dir = Settings.dataDir().resolve("autosave");
        if (!Files.isDirectory(dir)) return;
        List<Path> lost = new ArrayList<>();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*-*." + FileIO.EXT)) {
            for (Path f : s) {
                String pid = f.getFileName().toString().replaceFirst("-.*", "");
                if (pid.matches("\\d+") && ProcessHandle.of(Long.parseLong(pid)).isEmpty()) lost.add(f);
            }
        } catch (java.io.IOException e) {
            return;
        }
        if (lost.isEmpty()) return;
        int r = JOptionPane.showConfirmDialog(this, "MolBoard did not close properly last time. Recover " + lost.size() + " unsaved document(s)?",
                "Recovery", JOptionPane.YES_NO_OPTION);
        for (Path f : lost)
            try {
                if (r == JOptionPane.YES_OPTION) {
                    Doc d = FileIO.fromBytes(Files.readAllBytes(f));
                    d.title = "recovered " + d.title;
                    d.dirty = true;
                    d.revision = 1;
                    addDoc(d);
                    autosave();
                }
                if (r != JOptionPane.CLOSED_OPTION) Files.deleteIfExists(f);
            } catch (Exception e) {
                Dialogs.error(this, new Exception("Cannot recover " + f + ": " + e.getMessage()));
            }
    }

    // ---- export, print, clipboard --------------------------------------------------------------

    private Painter painterFor(Page p) {
        return FileIO.exportPainter(p, canvas.doc().aromatic, canvas.doc().stereoLabels);
    }

    /** What export and copy work with: the selection, or the whole page. */
    private Page output() {
        Page p = canvas.page(), q = p.hasSelection() ? p.copySelected() : p.copy();
        q.selectAll(false);
        return q;
    }

    private void export() {
        String[][] kinds = {{"PNG picture, 300 dpi", "png"}, {"PNG picture, 600 dpi, transparent", "png"}, {"SVG vector picture", "svg"}, {"PDF, all pages", "pdf"},
            {"MDL Molfile", "mol"}, {"SMILES", "smi"}, {"InChI", "inchi"}};
        JFileChooser c = chooser();
        c.setDialogTitle("Export");
        c.setAcceptAllFileFilterUsed(false);
        List<FileNameExtensionFilter> filters = new ArrayList<>();
        for (String[] k : kinds) {
            filters.add(new FileNameExtensionFilter(k[0] + " (*." + k[1] + ")", k[1]));
            c.addChoosableFileFilter(filters.get(filters.size() - 1));
        }
        c.setFileFilter(filters.get(Math.max(0, Math.min(kinds.length - 1, Settings.PREFS.getInt("export", 0)))));
        c.setSelectedFile(new File(canvas.doc().name().replaceFirst("\\.[^.]*$", "")));
        if (c.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        int i = filters.indexOf(c.getFileFilter());
        File f = c.getSelectedFile();
        // A typed extension wins over the list.
        for (int k = 0; k < kinds.length; k++) if (FileIO.extension(f).equals(kinds[k][1]) && !kinds[i][1].equals(kinds[k][1])) i = k;
        if (!FileIO.extension(f).equals(kinds[i][1])) f = new File(f.getPath() + "." + kinds[i][1]);
        if (!confirmOverwrite(f)) return;
        try {
            Page p = output();
            byte[] data = switch (i) {
                case 0 -> FileIO.png(p, painterFor(p), 300, false);
                case 1 -> FileIO.png(p, painterFor(p), 600, true);
                case 2 -> FileIO.svg(p, painterFor(p));
                case 3 -> FileIO.pdf(canvas.doc(), this::painterFor);
                case 4 -> Chem.molfile(Chem.generic(canvas.page())).getBytes();
                case 5 -> (Chem.smiles(Chem.generic(canvas.page())) + "\n").getBytes();
                default -> (Chem.inchi(Chem.selection(canvas.page())).getInchi() + "\n").getBytes();
            };
            FileIO.write(f.toPath(), data);
            Settings.PREFS.putInt("export", i);
            Settings.PREFS.put("dir", String.valueOf(f.getParent()));
            hint.setText("Exported " + f.getName());
        } catch (Exception e) {
            Dialogs.error(this, new Exception("Export failed: " + e.getMessage()));
        }
    }

    private void print() {
        Doc d = canvas.doc();
        PrinterJob j = PrinterJob.getPrinterJob();
        PageFormat pf = j.defaultPage();
        Paper paper = new Paper();
        double k = 72 / 25.4;
        boolean land = d.width > d.height;
        double w = Math.min(d.width, d.height) * k, h = Math.max(d.width, d.height) * k;
        paper.setSize(w, h);
        paper.setImageableArea(0, 0, w, h);
        pf.setPaper(paper);
        pf.setOrientation(land ? PageFormat.LANDSCAPE : PageFormat.PORTRAIT);
        Book book = new Book();
        for (Page p : d.pages)
            book.append((g, f, i) -> {
                Graphics2D x = (Graphics2D) g.create();
                x.scale(k, k);
                painterFor(p).paint(x, p);
                x.dispose();
                return Printable.PAGE_EXISTS;
            }, pf);
        j.setPageable(book);
        j.setJobName(d.name());
        try {
            if (j.printDialog()) j.print();
        } catch (PrinterException e) {
            Dialogs.error(this, new Exception("Printing failed: " + e.getMessage()));
        }
    }

    private boolean copy() {
        Page p = output();
        if (p.isEmpty()) return false;
        try {
            getToolkit().getSystemClipboard().setContents(new Clip(p, painterFor(p)), null);
            return true;
        } catch (Exception e) {
            Dialogs.error(this, new Exception("Copy failed: " + e.getMessage()));
            return false;
        }
    }

    private void cut() {
        if (canvas.page().hasSelection() && copy()) canvas.deleteSelection();
    }

    private void paste(boolean inPlace) {
        try {
            var t = getToolkit().getSystemClipboard().getContents(null);
            Page p = t == null ? null : Clip.paste(t);
            if (p == null) return;
            if (inPlace) canvas.insert(p, true);
            else canvas.place(p);
        } catch (Exception e) {
            Dialogs.error(this, new Exception("Nothing usable on the clipboard: " + e.getMessage()));
        }
    }

    private interface Describe {
        String of(org.openscience.cdk.interfaces.IAtomContainer m) throws Exception;
    }

    private void copyText(Describe d, boolean generic) {
        try {
            getToolkit().getSystemClipboard().setContents(new StringSelection(d.of(generic ? Chem.generic(canvas.page()) : Chem.selection(canvas.page()))), null);
            hint.setText("Copied");
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    private void show(String title, Describe d, boolean generic) {
        try {
            JTextArea t = new JTextArea(d.of(generic ? Chem.generic(canvas.page()) : Chem.selection(canvas.page())), 4, 50);
            t.setLineWrap(true);
            t.setEditable(false);
            JOptionPane.showMessageDialog(this, new JScrollPane(t), title, JOptionPane.PLAIN_MESSAGE);
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    /** Files dragged from a file manager: pictures land where they are dropped, documents open. */
    private final class Drop extends TransferHandler {
        @Override
        public boolean canImport(TransferSupport s) {
            return s.isDrop() && s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor);
        }

        @Override
        public boolean importData(TransferSupport s) {
            if (!canImport(s)) return false;
            List<File> l = new ArrayList<>();
            try {
                for (Object o : (List<?>) s.getTransferable().getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) l.add((File) o);
            } catch (Exception e) {
                Dialogs.error(MainWindow.this, e);
                return false;
            }
            Point at = s.getDropLocation().getDropPoint();
            // The file manager waits until this method returns, so nothing that may open a window happens in it.
            SwingUtilities.invokeLater(() -> dropFiles(l, at));
            return true;
        }
    }

    void dropFiles(List<File> l, Point at) {
        for (File f : l) {
            if (!List.of("png", "jpg", "jpeg", "gif", "bmp").contains(FileIO.extension(f))) {
                open(f);
                continue;
            }
            try {
                BufferedImage im = javax.imageio.ImageIO.read(f);
                if (im == null) throw new java.io.IOException("Unknown picture format");
                canvas.drop(Clip.picture(im, 150), at);
                at = new Point(at.x + 30, at.y + 30);
            } catch (java.io.IOException e) {
                Dialogs.error(this, new Exception(f.getName() + ": " + e.getMessage()));
            }
        }
    }

    private void insertImage() {
        JFileChooser c = chooser();
        c.setFileFilter(new FileNameExtensionFilter("Pictures", "png", "jpg", "jpeg", "gif", "bmp"));
        if (c.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            BufferedImage im = javax.imageio.ImageIO.read(c.getSelectedFile());
            if (im == null) throw new java.io.IOException("Unknown picture format");
            canvas.place(Clip.picture(im, 150));
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    // ---- commands ------------------------------------------------------------------------------

    private void addPage(int after) {
        Doc d = canvas.doc();
        canvas.edit(() -> {
            d.pages.add(d.cur + after, new Page());
            d.cur += after;
        });
    }

    private void deletePage() {
        Doc d = canvas.doc();
        canvas.edit(() -> {
            d.pages.remove(d.cur);
            if (d.pages.isEmpty()) d.pages.add(new Page());
            d.cur = Math.min(d.cur, d.pages.size() - 1);
        });
    }

    private void movePage(int by) {
        Doc d = canvas.doc();
        int to = d.cur + by;
        if (to < 0 || to >= d.pages.size()) return;
        canvas.edit(() -> {
            Collections.swap(d.pages, d.cur, to);
            d.cur = to;
        });
    }

    private void clean() {
        if (canvas.page().atoms.size() < 2) return;
        canvas.edit(() -> {
            try {
                Chem.clean(canvas.page(), canvas.targetAtoms());
            } catch (Exception e) {
                Dialogs.error(this, new Exception("This structure could not be cleaned: " + e.getMessage()));
            }
        });
    }

    /** Works out the 3D shape in the background and hands it over on the event thread. */
    private void with3d(java.util.function.Consumer<IAtomContainer> then) {
        if (shaping) return;
        if (canvas.page().atoms.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Draw a structure first.");
            return;
        }
        // Work on a copy: the user may go on drawing meanwhile.
        Page p = canvas.page().hasSelection() && !canvas.page().selectedAtoms().isEmpty() ? canvas.page().copySelected() : canvas.page().copy();
        shaping = true;
        hint.setText("Calculating the 3D structure…");
        new SwingWorker<IAtomContainer, Void>() {
            @Override
            protected IAtomContainer doInBackground() throws Exception {
                return Viewer3D.shape(p);
            }

            @Override
            protected void done() {
                shaping = false;
                hint.setText(hintFor(canvas.tool));
                try {
                    then.accept(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    Dialogs.error(MainWindow.this, e.getCause());
                }
            }
        }.execute();
    }

    private boolean shaping;
    private Viewer3D viewer;

    private String plainName() {
        return canvas.doc().name().replaceFirst("\\.[^.]*$", "");
    }

    void show3d() {
        with3d(m -> {
            if (viewer == null) {
                viewer = new Viewer3D();
                viewer.setIconImages(getIconImages());
            }
            viewer.show(m, plainName(), this);
        });
    }

    private void export3d() {
        with3d(m -> Viewer3D.save(this, m, plainName()));
    }


    private void reorder(boolean front) {
        Page p = canvas.page();
        if (!p.hasSelection()) return;
        canvas.edit(() -> {
            Comparator<Boolean> c = front ? Comparator.naturalOrder() : Comparator.reverseOrder();
            p.figs.sort(Comparator.comparing(f -> f.sel, c));
            p.bonds.sort(Comparator.comparing(b -> b.sel, c));
        });
    }

    private void showTemplates(boolean user) {
        Dialogs.templates(this, canvas::setTemplate, user).setVisible(true);
    }

    private void showPeriodic() {
        if (periodic == null) periodic = Dialogs.periodicTable(this, s -> run(() -> canvas.setElement(s)));
        periodic.setVisible(true);
    }

    private void showRadicals() {
        if (radicals == null) radicals = Dialogs.radicals(this, s -> run(() -> radical(s)));
        radicals.setVisible(true);
    }

    private void radical(String s) {
        canvas.setTemplate(Template.fromSmiles(s, Labels.SMILES.get(s)));
    }

    private void saveTemplate() {
        Page p = canvas.page().hasSelection() ? canvas.page().copySelected() : canvas.page().copy();
        p.figs.clear();
        if (p.atoms.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Draw or select a structure first.");
            return;
        }
        String s = JOptionPane.showInputDialog(this, "Template name");
        if (s == null || s.isBlank()) return;
        try {
            Path f = Files.createDirectories(Settings.dataDir().resolve("templates")).resolve(s.trim().replaceAll("[/\\\\:*?\"<>|]", "_") + "." + FileIO.EXT);
            if (confirmOverwrite(f.toFile())) FileIO.write(f, FileIO.toBytes(List.of(p), 210, 297, 12.7));
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    private void fromName() {
        Page p = Dialogs.fromName(this, s -> {
            compounds().ask();
            compounds().search(s);
        });
        if (p != null) canvas.insert(p, false);
    }

    private void fromText() {
        String s = JOptionPane.showInputDialog(this, "SMILES or InChI");
        if (s == null || s.isBlank()) return;
        try {
            canvas.insert(FileIO.parseText(s), false);
        } catch (Exception e) {
            Dialogs.error(this, new Exception("Not a valid SMILES or InChI: " + e.getMessage()));
        }
    }

    private boolean naming;

    private void nameStructure() {
        if (naming) return;
        Page p = canvas.page().selectedAtoms().isEmpty() ? canvas.page().copy() : canvas.page().copySelected();
        if (p.atoms.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Draw a structure first.");
            return;
        }
        Path install = Namer.locate();
        if (install == null) {
            installNaming();
            return;
        }
        naming = true;
        Page target = canvas.page();
        hint.setText("Naming the structure…");
        new SwingWorker<List<Namer.Result>, Void>() {
            @Override
            protected List<Namer.Result> doInBackground() throws Exception {
                return Namer.name(p, p.atoms, install);
            }

            @Override
            protected void done() {
                naming = false;
                hint.setText(hintFor(canvas.tool));
                try {
                    showNames(get(), target);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    Dialogs.error(MainWindow.this, e.getCause());
                }
            }
        }.execute();
    }

    private CompoundWindow compounds;

    private CompoundWindow compounds() {
        if (compounds == null) compounds = new CompoundWindow(this);
        return compounds;
    }

    private void findCompound() {
        compounds().ask();
    }

    /** Shows what databases know about the selected molecules, or about everything drawn on the page. */
    @Override
    public void lookUp() {
        Page p = canvas.page().copy();
        List<Atom> sel = p.selectedAtoms();
        // Part of a molecule means the whole of it.
        List<List<Atom>> l = p.components(sel.isEmpty() ? p.atoms : sel);
        if (l.isEmpty()) {
            findCompound();
            return;
        }
        compounds().setVisible(true);
        compounds().find(canvas.page(), p, l);
    }

    /** Hangs a structure on the cursor of the page. */
    void hang(Page p) {
        if (compounds != null) compounds.setVisible(false);
        toFront();
        canvas.place(p);
        canvas.requestFocus();
    }

    void browse(String url) {
        try {
            Desktop.getDesktop().browse(java.net.URI.create(url));
        } catch (java.io.IOException | RuntimeException e) {
            JOptionPane.showInputDialog(this, "The browser could not be opened. The address is:", url);
        }
    }

    /** Offers to download the naming program and names the structure when it is there. */
    private void installNaming() {
        String[] o = {"Download and Install", "Cancel"};
        if (JOptionPane.showOptionDialog(this, "Naming uses the free program Orthonym, which is not installed yet.\nIt needs Python 3.10 or newer, about 320 MB of disk space, and the internet just this once.\n"
                + "It will be in " + Settings.dataDir().resolve("orthonym"), "Name for Structure", JOptionPane.DEFAULT_OPTION, JOptionPane.INFORMATION_MESSAGE, null, o, o[0]) != 0) return;
        JDialog d = new JDialog(this, "Installing Orthonym", true);
        JLabel line = new JLabel(" ");
        line.setPreferredSize(new Dimension(520, line.getPreferredSize().height));
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        JButton cancel = new JButton("Cancel");
        boolean[] done = new boolean[1];
        Thread t = Thread.ofPlatform().daemon().unstarted(() -> {
            Exception problem = null;
            try {
                Namer.install(s -> SwingUtilities.invokeLater(() -> line.setText(s)));
            } catch (Exception e) {
                problem = e;
            }
            Exception p = problem;
            SwingUtilities.invokeLater(() -> {
                d.dispose();
                done[0] = p == null;
                if (p != null && !(p instanceof InterruptedException)) Dialogs.error(this, p);
            });
        });
        cancel.addActionListener(e -> t.interrupt());
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        d.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                t.interrupt();
            }
        });
        JPanel p = new JPanel(new BorderLayout(8, 8)), south = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        p.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        south.add(cancel);
        p.add(line, BorderLayout.NORTH);
        p.add(bar, BorderLayout.CENTER);
        p.add(south, BorderLayout.SOUTH);
        d.add(p);
        d.pack();
        d.setLocationRelativeTo(this);
        t.start();
        d.setVisible(true);
        if (done[0]) nameStructure();
    }

    private void showNames(List<Namer.Result> names, Page target) {
        StringBuilder all = new StringBuilder(), plain = new StringBuilder();
        for (Namer.Result r : names) {
            all.append(all.isEmpty() ? "" : "\n\n").append(r.formula()).append('\n');
            if (r.name() == null) all.append("No name: ").append(r.reason());
            else {
                all.append(r.name());
                if (!r.verified()) all.append("\n(this name could not be fully checked)");
                plain.append(plain.isEmpty() ? "" : "\n").append(r.name());
            }
        }
        JTextArea t = new JTextArea(all.toString(), Math.min(16, 3 * names.size() + 2), 58);
        t.setLineWrap(true);
        t.setEditable(false);
        t.setCaretPosition(0);
        Object[] options = plain.isEmpty() ? new Object[]{"Close"} : new Object[]{"Copy", "Insert below Structure", "Close"};
        int c = JOptionPane.showOptionDialog(this, new JScrollPane(t), "Name for Structure", JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (plain.isEmpty()) return;
        if (c == 0) getToolkit().getSystemClipboard().setContents(new StringSelection(plain.toString()), null);
        if (c != 1) return;
        if (canvas.page() != target) {
            JOptionPane.showMessageDialog(this, "The page has changed meanwhile. Name the structure again.");
            return;
        }
        Map<java.awt.geom.Rectangle2D, String> m = new LinkedHashMap<>();
        for (Namer.Result r : names) if (r.name() != null) m.put(r.bounds(), r.name());
        label(m);
    }

    /** Writes names below the structures with the given bounds. */
    void label(Map<? extends java.awt.geom.Rectangle2D, String> names) {
        canvas.edit(() -> {
            names.forEach((r, name) -> {
                Fig f = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
                f.text = Namer.wrap(name, 42);
                f.fontSize = 3.5;
                Painter.fitText(f);
                var b = f.frame();
                double x = Math.max(2, Math.min(canvas.doc().width - b.width - 2, r.getCenterX() - b.width / 2));
                f.transform(AffineTransform.getTranslateInstance(x, r.getMaxY() + 5));
                canvas.page().figs.add(f);
            });
        });
    }

    private void reactionCalculator() {
        try {
            new ReactionDialog(this, Reaction.read(canvas.page()), s -> {
                Fig f = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
                f.text = s;
                f.fontSize = 3.5;
                Painter.fitText(f);
                Page p = new Page();
                p.figs.add(f);
                canvas.insert(p, false);
            }).setVisible(true);
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    private void calculate() {
        try {
            Chem.Sum sum = Chem.sum(canvas.page());
            if (!sum.rest().isEmpty()) {
                JOptionPane.showMessageDialog(this, String.format(Locale.ROOT, "Formula: %s%nMolar mass%s: %.4f g/mol%n%nThe other properties need a structure without open substituents.",
                        sum.text(), sum.note(), Chem.mass(sum.formula())), "Calculated Properties", JOptionPane.PLAIN_MESSAGE);
                return;
            }
            var p = Chem.properties(Chem.selection(canvas.page()));
            JTextArea t = new JTextArea(String.format(Locale.ROOT, """
                    Formula:             %s
                    Molar mass:          %.4f g/mol
                    Monoisotopic mass:   %.5f
                    Composition:         %s
                    Rings + pi bonds:    %.1f
                    logP (XLogP):        %s
                    Polar surface area:  %s""", p.formula(), p.mass(), p.mono(), p.composition(), p.unsaturation(),
                    p.logP() == null ? "not available" : String.format(Locale.ROOT, "%.2f (estimate)", p.logP()),
                    p.tpsa() == null ? "not available" : String.format(Locale.ROOT, "%.1f Å²", p.tpsa())));
            t.setEditable(false);
            t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 13));
            JOptionPane.showMessageDialog(this, t, "Calculated Properties", JOptionPane.PLAIN_MESSAGE);
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    // ---- structure tools with results ------------------------------------------------------------

    @Override
    public int[] askTable() {
        return Dialogs.newTable(this);
    }

    @Override
    public void editTable(Fig f) {
        Dialogs.editTable(canvas, f);
    }

    /** Existing drawings keep their look; only new structures follow the new default. */
    @Override
    public void setBase(Look l) {
        docs.forEach(d -> d.freeze(Look.base));
        Look.setBase(l);
        canvas.repaint();
    }

    @Override
    public void tell(String s) {
        hint.setText(s);
    }

    private void remember(File f) {
        List<String> l = new ArrayList<>(List.of(Settings.PREFS.get("recent", "").split("\n")));
        l.remove(f.getAbsolutePath());
        l.add(0, f.getAbsolutePath());
        l.removeIf(String::isBlank);
        String all = String.join("\n", l.subList(0, Math.min(10, l.size())));
        while (all.length() > java.util.prefs.Preferences.MAX_VALUE_LENGTH) all = all.substring(0, all.lastIndexOf('\n'));
        Settings.PREFS.put("recent", all);
        fillRecent();
    }

    private void fillRecent() {
        recent.removeAll();
        for (String x : Settings.PREFS.get("recent", "").split("\n")) if (!x.isBlank()) item(recent, new File(x).getName(), null, () -> open(new File(x))).setToolTipText(x);
        recent.setEnabled(recent.getItemCount() > 0);
    }

    private void maybe(java.util.function.Predicate<Page> op, String otherwise) {
        boolean[] ok = {false};
        canvas.edit(() -> ok[0] = op.test(canvas.page()));
        if (ok[0]) return;
        canvas.doc().undoEmpty();
        canvas.changed();
        tell(otherwise);
    }

    private void group() {
        Page p = canvas.page();
        if (!p.hasSelection()) return;
        Set<Integer> g = new HashSet<>();
        p.atoms.stream().filter(a -> a.sel).forEach(a -> g.add(a.gid));
        p.figs.stream().filter(f -> f.sel).forEach(f -> g.add(f.gid));
        boolean one = g.size() == 1 && !g.contains(0);
        canvas.edit(() -> {
            if (one) Ops.ungroup(p);
            else Ops.group(p);
        });
        tell(one ? "Ungrouped" : "Grouped: in Draw mode the objects now move together");
    }

    private void distribute(boolean horizontal) {
        if (canvas.page().hasSelection()) canvas.edit(() -> Ops.distribute(canvas.page(), horizontal));
    }

    /** Resizes the selection in proportion so that it fills the width or height between the margins. */
    private void fit(boolean width) {
        Page p = canvas.page();
        Doc d = canvas.doc();
        var r = p.bounds(p.hasSelection());
        double size = r == null ? 0 : width ? r.getWidth() : r.getHeight(), room = (width ? d.width : d.height) - 2 * d.margin;
        if (size < 0.5) return;
        boolean sel = p.hasSelection();
        double k = room / size;
        canvas.edit(() -> {
            AffineTransform t = new AffineTransform();
            t.translate(width ? d.margin : r.getCenterX(), width ? r.getCenterY() : d.margin);
            t.scale(k, k);
            t.translate(width ? -r.getMinX() : -r.getCenterX(), width ? -r.getCenterY() : -r.getMinY());
            p.transform(t, sel);
            if (Settings.scaleLook) Ops.scaleLooks(p, sel, k);
        });
    }

    private interface Isomers {
        List<Page> of(org.openscience.cdk.interfaces.IAtomContainer m) throws Exception;
    }

    private boolean working;

    private void isomers(String title, Isomers what, String nothing) {
        if (working) return;
        List<Atom> target = canvas.targetAtoms();
        Page page = canvas.page();
        org.openscience.cdk.interfaces.IAtomContainer m;
        try {
            if (page.components(target).size() > 1) throw new Exception("Select one molecule.");
            m = Chem.selection(page);
        } catch (Exception e) {
            Dialogs.error(this, e);
            return;
        }
        working = true;
        tell("Working…");
        new SwingWorker<List<Page>, Void>() {
            @Override
            protected List<Page> doInBackground() throws Exception {
                return what.of(m);
            }

            @Override
            protected void done() {
                working = false;
                hint.setText(hintFor(canvas.tool));
                try {
                    List<Page> l = get();
                    if (l.isEmpty()) {
                        JOptionPane.showMessageDialog(MainWindow.this, nothing, title, JOptionPane.PLAIN_MESSAGE);
                        return;
                    }
                    Dialogs.Choice c = Dialogs.choose(MainWindow.this, title + " (" + l.size() + ")", l, null, "Insert", "Insert All", "Replace the Drawn One");
                    if (c == null) return;
                    if (c.action() == 1) canvas.insert(arrange(l), false);
                    else if (c.action() == 0 || canvas.page() != page || !page.atoms.containsAll(target)) canvas.insert(l.get(c.index()), false);
                    else replace(target, l.get(c.index()));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (java.util.concurrent.ExecutionException e) {
                    Dialogs.error(MainWindow.this, e.getCause());
                }
            }
        }.execute();
    }

    private static Page arrange(List<Page> l) {
        Page all = new Page();
        double x = 0, y = 0, row = 0;
        for (Page p : l) {
            var b = p.bounds(false);
            if (x > 0 && x + b.getWidth() > 175) {
                x = 0;
                y += row + 12;
                row = 0;
            }
            p.transform(AffineTransform.getTranslateInstance(x - b.getX(), y - b.getY()), false);
            all.append(p, false);
            x += b.getWidth() + 12;
            row = Math.max(row, b.getHeight());
        }
        return all;
    }

    private void replace(List<Atom> old, Page by) {
        Page p = canvas.page();
        canvas.edit(() -> {
            double x = old.stream().mapToDouble(a -> a.x).average().orElse(0), y = old.stream().mapToDouble(a -> a.y).average().orElse(0);
            Set<Atom> gone = Collections.newSetFromMap(new IdentityHashMap<>());
            gone.addAll(old);
            p.selectAll(false);
            p.bonds.removeIf(b -> gone.contains(b.a) || gone.contains(b.b));
            p.atoms.removeIf(gone::contains);
            p.reindex();
            var b = by.bounds(false);
            by.transform(AffineTransform.getTranslateInstance(x - b.getCenterX(), y - b.getCenterY()), false);
            by.selectAll(true);
            p.append(by, false);
        });
    }

    private void checkStructure() {
        if (canvas.page().atoms.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Draw a structure first.");
            return;
        }
        List<Atom> where = new ArrayList<>();
        List<String> l = Chem.check(canvas.page(), canvas.targetAtoms(), where);
        if (!where.isEmpty()) {
            canvas.page().selectAll(false);
            where.forEach(a -> a.sel = true);
            canvas.setTool(Tool.SELECT);
            selectionChanged();
        }
        JOptionPane.showMessageDialog(this, l.isEmpty() ? "No problems found." : String.join("\n", l.subList(0, Math.min(20, l.size()))) + (where.isEmpty() ? "" : "\n\nThe atoms concerned are selected."),
                "Check Structure", JOptionPane.PLAIN_MESSAGE);
    }

    private void searchFiles() {
        if (search == null) search = Dialogs.search(this, canvas, h -> {
            if (FileIO.extension(h.file()).equals(FileIO.EXT)) {
                open(h.file());
                if (h.file().equals(canvas.doc().file)) canvas.goTo(h.page() - 1);
            } else canvas.insert(h.content().copy(), false);
        });
        search.setVisible(true);
    }

    private void sequence() {
        Page p = Dialogs.sequence(this);
        if (p != null) canvas.insert(p, false);
    }

    private void insertShape() {
        List<String> names = List.copyOf(Shapes.ALL.keySet());
        List<Page> l = names.stream().map(n -> Shapes.ALL.get(n).get()).toList();
        Dialogs.Choice c = Dialogs.choose(this, "Orbitals and Diagrams", l, names, "Insert");
        if (c != null) canvas.insert(l.get(c.index()), false);
    }

    private void help() {
        JTextArea t = new JTextArea("""
                Drawing
                  Click an empty place      new atom of the chosen element
                  Click an atom             add a bond, or change the element if it differs
                  Drag                      bond in any direction; Shift frees or fixes length and angle
                  Click a bond              single / double / triple; keys 1 2 3 set it directly
                  Letters                   C H N O F P S K I B V W U Y D T, L = Cl, R = Br
                  Esc                       switch between Select and Draw
                  Right click               switch to the partner tool

                Templates
                  Click an atom             attach with a new bond
                  Shift + click an atom     replace that atom
                  Click a bond              fuse the ring
                  Tab                       mirror

                Selecting
                  Drag / Shift              select an area / add or remove
                  Ctrl + drag               copy
                  Ctrl + V                  the copy hangs on the cursor: click to place it, near an
                                            atom it joins; Ctrl+click places more, ← → turn, Tab mirrors
                  Shift + drag              move straight; rotate in 15° steps
                  Arrow keys                nudge, with Shift in larger steps
                  Double click              properties, edit text

                Style
                  Properties                own font, sizes, widths and colours of what is selected;
                                            lengths can be typed as 2 pt, 0.5 mm, 1 cm
                  Set as Default            new drawings follow, existing ones keep their look
                  Brush button              first click takes a style, further clicks apply it
                  Right click a tool button options, where it has a corner triangle

                Special structures
                  Select a ring, then the centre bond button    metal complex or variable position
                  Labels A, Q, X, M, [N,O], ![C,H]              query atoms for searching in files
                  Ctrl + G in Draw mode                         group and ungroup

                View
                  Ctrl + wheel              zoom
                  Shift + wheel             scroll sideways; also two fingers on a touchpad

                Text
                  Click / Drag              type / draw a box in which the lines are broken
                  Ctrl + ↓, Ctrl + ↑        subscript, superscript (also Ctrl + = and Ctrl + Shift + =)
                  Ctrl + B, I, U            bold, italic, underlined
                  Ctrl + L, E, R            align left, centre, right
                  Ctrl + Space              clear formatting
                  Ctrl + Shift + V          paste without formatting
                  Esc                       finish
                  H2O, SO4^2-, Ca2+, 13C NMR, pKa, ->    get their indices and arrows while typing;
                                            Ctrl + Z takes them back
                  _{lower}, ^{upper}        work everywhere
                  Ctrl+Shift+D              what PubChem and ChEBI know about the drawn compound: names, hazards,
                                            toxicity, properties; also the round i next to a selected molecule
                  Ctrl+Shift+B              finds compounds by a common or trade name and puts them on the page
                  Arrow text button         text above and below an arrow, Tab goes to the other one;
                                            double click a text at an arrow, at brackets or in a table to edit it""");
        t.setEditable(false);
        t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        JOptionPane.showMessageDialog(this, new JScrollPane(t), "Mouse and Keyboard", JOptionPane.PLAIN_MESSAGE);
    }
}
