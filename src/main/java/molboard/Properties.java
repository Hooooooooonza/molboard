package molboard;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.util.*;
import java.util.List;
import java.util.function.*;

/** Modeless window with everything that can be set on the selected objects. Changes show at once and can be undone. */
final class Properties extends JDialog {
    private final Canvas canvas;
    private final JTabbedPane tabs = new JTabbedPane();
    private final JLabel what = new JLabel();
    /** The change comes from this window, so its fields are already right. */
    private boolean own;

    Properties(Window owner, Canvas c) {
        super(owner, "Properties");
        canvas = c;
        later.setRepeats(false);
        what.setBorder(BorderFactory.createEmptyBorder(8, 12, 4, 12));
        add(what, BorderLayout.NORTH);
        add(tabs);
        setSize(390, 600);
        setLocationRelativeTo(owner);
        if (owner != null) setLocation(owner.getX() + owner.getWidth() - 470, owner.getY() + 130);
        Dialogs.closeOnEscape(this);
    }

    // ---- fields --------------------------------------------------------------------------------

    private static final Map<String, Double> UNITS = Map.of("mm", 1.0, "cm", 10.0, "pt", 25.4 / 72, "in", 25.4);

    static String length(double mm) {
        double v = mm / UNITS.get(Settings.unit);
        return String.format(Locale.ROOT, "%.3f", v).replaceAll("\\.?0+$", "") + " " + Settings.unit;
    }

    /** "2 pt", "0,5 mm" or a plain number in the current unit; NaN when it makes no sense. */
    static double parseLength(String s) {
        var m = java.util.regex.Pattern.compile("\\s*(-?[0-9]*[.,]?[0-9]+)\\s*(mm|cm|pt|in|\")?\\s*").matcher(s.toLowerCase(Locale.ROOT));
        if (!m.matches()) return Double.NaN;
        String u = m.group(2) == null ? Settings.unit : m.group(2).equals("\"") ? "in" : m.group(2);
        return Double.parseDouble(m.group(1).replace(',', '.')) * UNITS.get(u);
    }

    private void change(Runnable r) {
        own = true;
        try {
            canvas.edit(r);
        } finally {
            own = false;
        }
    }

    /** Length with a unit; Enter confirms, the up and down keys change it by a tenth. */
    private JTextField size(double now, double lo, double hi, DoubleConsumer set) {
        JTextField t = new JTextField(length(now), 9);
        double[] v = {now};
        DoubleConsumer put = x -> {
            if (Double.isNaN(x)) x = v[0];
            x = Math.max(lo, Math.min(hi, x));
            boolean same = Math.abs(x - v[0]) < 5e-4;
            v[0] = same ? v[0] : x;
            t.setText(length(v[0]));
            if (!same) change(() -> set.accept(v[0]));
        };
        t.addActionListener(e -> put.accept(parseLength(t.getText())));
        t.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (!t.getText().equals(length(v[0]))) put.accept(parseLength(t.getText()));
            }
        });
        t.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                double step = Math.max(0.05, Math.abs(v[0]) * 0.1);
                if (e.getKeyCode() == KeyEvent.VK_UP) put.accept(v[0] + step);
                if (e.getKeyCode() == KeyEvent.VK_DOWN) put.accept(v[0] - step);
            }
        });
        t.setToolTipText("A number, optionally with mm, cm, pt or in. Up and down keys change it");
        return t;
    }

    private JSpinner number(double v, double lo, double hi, double step, DoubleConsumer set) {
        JSpinner s = new JSpinner(new SpinnerNumberModel(Math.max(lo, Math.min(hi, v)), lo, hi, step));
        s.addChangeListener(e -> change(() -> set.accept(((Number) s.getValue()).doubleValue())));
        return s;
    }

    private JCheckBox check(String t, boolean v, Consumer<Boolean> set) {
        JCheckBox b = new JCheckBox(t, v);
        b.addActionListener(e -> change(() -> set.accept(b.isSelected())));
        return b;
    }

    private JComboBox<String> choice(String[] names, int now, IntConsumer set) {
        JComboBox<String> b = new JComboBox<>(names);
        b.setSelectedIndex(now >= 0 && now < names.length ? now : -1);
        b.addActionListener(e -> {
            if (b.getSelectedIndex() >= 0) change(() -> set.accept(b.getSelectedIndex()));
        });
        return b;
    }

    static final String[] FONTS;

    static {
        List<String> l = new ArrayList<>(List.of(Font.SANS_SERIF, Font.SERIF, Font.MONOSPACED));
        for (String s : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames(Locale.ROOT)) if (!l.contains(s) && !s.startsWith("Dialog")) l.add(s);
        FONTS = l.toArray(new String[0]);
    }

    private JComboBox<String> font(String now, Consumer<String> set) {
        JComboBox<String> b = choice(FONTS, Arrays.asList(FONTS).indexOf(now), i -> set.accept(FONTS[i]));
        b.setPrototypeDisplayValue("Some longer font");
        return b;
    }

    /** Colour button with a second one that returns to "none". */
    private JPanel color(Color now, String none, Consumer<Color> set) {
        JButton b = new JButton();
        Color[] v = {now};
        Runnable show = () -> {
            b.setText(v[0] == null ? none : " ");
            b.setBackground(v[0] == null ? UIManager.getColor("Button.background") : v[0]);
        };
        show.run();
        JButton x = new JButton("×");
        x.setToolTipText(none);
        b.addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, "Colour", v[0] == null ? Color.BLACK : v[0]);
            if (c == null) return;
            v[0] = c;
            show.run();
            change(() -> set.accept(c));
        });
        x.addActionListener(e -> {
            v[0] = null;
            show.run();
            change(() -> set.accept(null));
        });
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.add(b);
        p.add(x, BorderLayout.EAST);
        return p;
    }

    private JComponent area(String v, int rows, Consumer<String> set) {
        JTextArea t = new JTextArea(v, rows, 14);
        String[] now = {v};
        t.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (t.getText().equals(now[0])) return;
                now[0] = t.getText();
                change(() -> set.accept(now[0]));
            }
        });
        return new JScrollPane(t);
    }

    private JTextField text(String v, Consumer<String> set) {
        JTextField t = new JTextField(v, 9);
        String[] now = {v};
        Runnable put = () -> {
            if (t.getText().equals(now[0])) return;
            now[0] = t.getText();
            change(() -> set.accept(now[0]));
        };
        t.addActionListener(e -> put.run());
        t.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                put.run();
            }
        });
        return t;
    }

    private static JPanel row(Component... c) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.LEFT, 3, 0));
        for (Component x : c) p.add(x);
        return p;
    }

    private static JButton button(String s, String tip, Runnable r) {
        JButton b = new JButton(s);
        b.setToolTipText(tip);
        b.addActionListener(e -> r.run());
        return b;
    }

    private static final class Rows extends ArrayList<Object> {
        void put(String label, Component c) {
            add(label);
            add(c);
        }
    }

    /** Fields of the window and the look properties behind them. */
    private static final Map<String, String> BEHIND = Map.ofEntries(Map.entry("Bond length", "bond"), Map.entry("Atom size, pt", "size"), Map.entry("Bond width", "line"),
            Map.entry("Font", "family"), Map.entry("Size, pt", "size"), Map.entry("Number size, %", "index"), Map.entry("Line width", "line"), Map.entry("Multiple bond gap", "gap"),
            Map.entry("Second line shorter by", "trim"), Map.entry("Wedge width", "wedge"), Map.entry("Hash distance", "step"), Map.entry("Bold bond width", "thick"),
            Map.entry("Coordination arrow", "arrow"));

    /** Marks fields whose value is not the same everywhere in the selection. */
    private void mark(Rows rows, boolean atoms, boolean bonds) {
        Page p = canvas.page();
        List<Atom> t = canvas.targetAtoms();
        boolean sel = p.hasSelection();
        // Most objects share the same style object, and comparing the contents is slow.
        Set<Look> shared = Collections.newSetFromMap(new IdentityHashMap<>());
        if (atoms) t.forEach(a -> shared.add(Look.of(a)));
        if (bonds) p.bonds.stream().filter(b -> !sel || b.sel).forEach(b -> shared.add(Look.of(b)));
        Set<Look> looks = new HashSet<>(shared);
        if (looks.size() < 2) return;
        for (int i = 0; i < rows.size(); i += 2) {
            String k = rows.get(i) == null ? null : BEHIND.get((String) rows.get(i));
            if (k != null && looks.stream().map(l -> Look.get(l, k)).distinct().count() > 1) rows.set(i, rows.get(i) + " (varies)");
        }
    }

    /** Position in a list of choices, or -1 when the objects differ. */
    private static <T> int same(List<T> l, ToIntFunction<T> f) {
        int v = f.applyAsInt(l.get(0));
        return l.stream().allMatch(x -> f.applyAsInt(x) == v) ? v : -1;
    }

    private static <T> String varies(String label, List<T> l, ToIntFunction<T> f) {
        return same(l, f) < 0 && l.stream().mapToInt(f).distinct().count() > 1 ? label + " (varies)" : label;
    }

    private void tab(String name, Rows rows) {
        JPanel top = new JPanel(new BorderLayout());
        top.add(Dialogs.form(rows.toArray()), BorderLayout.NORTH);
        JScrollPane s = new JScrollPane(top);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.getVerticalScrollBar().setUnitIncrement(20);
        tabs.addTab(name, s);
    }

    // ---- contents ------------------------------------------------------------------------------

    /** Rebuilds the window for the current selection. */
    private final javax.swing.Timer later = new javax.swing.Timer(120, e -> refresh());

    /** Refreshes the window once the changes stop coming; building all its fields takes a while. */
    void refreshSoon() {
        if (isVisible() && !own) later.restart();
    }

    void refresh() {
        later.stop();
        if (!isVisible() || own) return;
        String open = tabs.getSelectedIndex() < 0 ? "" : tabs.getTitleAt(tabs.getSelectedIndex());
        tabs.removeAll();
        Page p = canvas.page();
        List<Fig> figs = p.figs.stream().filter(f -> f.sel).toList();
        List<Atom> atoms = p.selectedAtoms().stream().filter(a -> a.group == null).toList();
        List<Bond> bonds = p.bonds.stream().filter(b -> b.sel).toList();
        boolean none = figs.isEmpty() && atoms.isEmpty() && bonds.isEmpty();
        if (none) what.setText(p.atoms.isEmpty() ? "Nothing is selected" : "Nothing is selected: changes apply to all structures");
        else {
            List<String> l = new ArrayList<>();
            if (!atoms.isEmpty()) l.add(atoms.size() == 1 ? "atom " + atoms.get(0).sym : atoms.size() + " atoms");
            if (!bonds.isEmpty()) l.add(bonds.size() == 1 ? "1 bond" : bonds.size() + " bonds");
            if (!figs.isEmpty()) l.add(figs.size() == 1 ? figs.get(0).kind.name().toLowerCase(Locale.ROOT) : figs.size() + " objects");
            what.setText("Selected: " + String.join(", ", l));
        }
        if (!atoms.isEmpty() || !bonds.isEmpty() || none && !p.atoms.isEmpty()) {
            structure(p, atoms, bonds);
            atom(p, atoms);
            bond(p, bonds);
        }
        if (!figs.isEmpty()) {
            object(figs);
            Set<String> names = new HashSet<>();
            figs.forEach(f -> names.addAll(f.styleNames()));
            if (names.contains("width")) line(figs);
            if (names.contains("fill")) fill(figs);
            if (names.contains("family") || figs.stream().anyMatch(f -> !f.boxLike() && f.kind != Fig.Kind.POLYGON && f.on == null)) words(figs);
        }
        for (int i = 0; i < tabs.getTabCount(); i++) if (tabs.getTitleAt(i).equals(open)) tabs.setSelectedIndex(i);
        tabs.revalidate();
        tabs.repaint();
    }

    private interface Edit {
        void to(Look l);
    }

    /** Sets one property of the looks of the selection, or of everything when nothing is selected. */
    private void look(String name, boolean atoms, boolean bonds, Edit e) {
        Look l = new Look();
        e.to(l);
        Look.apply(canvas.page(), l, Set.of(name), atoms, bonds);
    }

    private static final double PT = 25.4 / 72;

    private void structure(Page p, List<Atom> atoms, List<Bond> bonds) {
        Look k = !atoms.isEmpty() ? Look.of(atoms.get(0)) : !bonds.isEmpty() ? Look.of(bonds.get(0)) : Look.of(p.atoms.get(0));
        Rows r = new Rows();
        JComboBox<String> style = new JComboBox<>();
        Runnable names = () -> {
            style.removeAllItems();
            Look.BUILT_IN.keySet().forEach(style::addItem);
            Look.saved().keySet().stream().filter(s -> !Look.BUILT_IN.containsKey(s)).forEach(style::addItem);
        };
        names.run();
        Supplier<Look> chosen = () -> {
            Look b = Look.BUILT_IN.get(style.getSelectedItem());
            return b != null ? b : Look.saved().get(style.getSelectedItem());
        };
        style.setSelectedIndex(-1);
        for (int i = 0; i < style.getItemCount(); i++) {
            Look l = Look.BUILT_IN.get(style.getItemAt(i));
            if ((l != null ? l : Look.saved().get(style.getItemAt(i))).equals(k)) style.setSelectedIndex(i);
        }
        r.put("Style", style);
        r.put(null, row(button("Apply", "Give the structure this style", () -> {
            Look l = chosen.get();
            if (l == null) return;
            canvas.edit(() -> {
                Look.apply(p, l, Look.ALL, true, true);
                Ops.setBondLength(p, canvas.targetAtoms(), l.bond);
            });
        }), button("Save as…", "Keep the current settings under a name", () -> {
            String s = JOptionPane.showInputDialog(this, "Name of the style");
            if (s == null || s.isBlank()) return;
            s = s.trim();
            if (s.length() > 60 || Look.BUILT_IN.containsKey(s)) {
                JOptionPane.showMessageDialog(this, s.length() > 60 ? "The name is too long." : "This name belongs to a built-in style.");
                return;
            }
            Look.save(s, current(k));
            names.run();
            style.setSelectedItem(s);
        }), button("Delete", "Delete a saved style", () -> {
            Object s = style.getSelectedItem();
            if (s == null || Look.BUILT_IN.containsKey(s.toString())) return;
            Look.delete(s.toString());
            names.run();
        })));
        r.put("Bond length", size(k.bond, 1, 100, v -> {
            look("bond", true, true, l -> l.bond = v);
            Ops.setBondLength(p, canvas.targetAtoms(), v);
        }));
        r.put("Atom size, pt", number(Math.round(k.size / PT * 10) / 10.0, 1, 300, 0.5, v -> look("size", true, true, l -> l.size = v * PT)));
        r.put("Bond width", size(k.line, 0.02, 10, v -> look("line", true, true, l -> l.line = v)));
        r.put("Scale all, %", row(new JTextField("100", 5), new JLabel()));
        JPanel sr = (JPanel) r.get(r.size() - 1);
        JTextField pct = (JTextField) sr.getComponent(0);
        sr.add(button("Scale", "Resize the structure with its text and lines", () -> {
            double v = pct.getText().matches("\\s*\\d+([.,]\\d+)?\\s*") ? Double.parseDouble(pct.getText().trim().replace(',', '.')) / 100 : 0;
            if (v < 0.05 || v > 20) return;
            boolean sel = p.hasSelection();
            var b = p.bounds(sel);
            canvas.edit(() -> {
                AffineTransform x = AffineTransform.getTranslateInstance(b.getCenterX(), b.getCenterY());
                x.scale(v, v);
                x.translate(-b.getCenterX(), -b.getCenterY());
                p.transform(x, sel);
                Ops.scaleLooks(p, sel, v);
            });
        }), 1);
        r.put(null, check("Show CH₃ at chain ends", k.terminal, on -> look("terminal", true, true, l -> l.terminal = on)));
        r.put(null, check("Show all carbons", k.carbons, on -> look("carbons", true, true, l -> l.carbons = on)));
        r.put(null, check("Show hydrogens on atoms", k.hydrogens, on -> look("hydrogens", true, true, l -> l.hydrogens = on)));
        r.put(null, check("Colour atoms by element", k.colors, on -> look("colors", true, true, l -> l.colors = on)));
        r.put(null, row(button("Set as Default", "New structures will look like this", () -> {
            canvas.host().setBase(current(k));
            canvas.host().tell("New structures will have this style");
            refresh();
        }), button("Use Default", "Return to the default style", () -> canvas.edit(() -> {
            List<Atom> t = canvas.targetAtoms();
            Look.apply(p, Look.base, Look.ALL, true, true);
            Ops.setBondLength(p, t, Look.base.bond);
        }))));
        mark(r, true, true);
        tab("Structure", r);
    }

    /** Look of the first selected object after the changes made in this window. */
    private Look current(Look fallback) {
        Page p = canvas.page();
        List<Atom> a = canvas.targetAtoms();
        Look l = a.isEmpty() ? fallback : Look.of(a.get(0));
        // Bonds may have been set separately from atoms.
        Bond b = p.bonds.stream().filter(x -> a.contains(x.a) && a.contains(x.b)).findFirst().orElse(null);
        return b == null ? l : l.with(Look.of(b), Set.of("line", "gap", "trim", "wedge", "step", "thick", "arrow"));
    }

    private void atom(Page p, List<Atom> atoms) {
        if (atoms.isEmpty() && p.hasSelection()) return;
        Atom a = atoms.isEmpty() ? null : atoms.get(0);
        Look k = Look.of(a != null ? a : p.atoms.get(0));
        Rows r = new Rows();
        r.put("Font", font(k.family, s -> look("family", true, false, l -> l.family = s)));
        r.put("Size, pt", number(Math.round(k.size / PT * 10) / 10.0, 1, 300, 0.5, v -> look("size", true, false, l -> l.size = v * PT)));
        r.put(null, row(check("Bold", k.bold, on -> look("bold", true, false, l -> l.bold = on)), check("Italic", k.italic, on -> look("italic", true, false, l -> l.italic = on))));
        r.put("Number size, %", number(Math.round(k.index * 100), 20, 200, 5, v -> look("index", true, false, l -> l.index = v / 100)));
        if (a != null) {
            r.put("Colour", color(a.color, "Default", c -> atoms.forEach(x -> x.color = c)));
            r.put("Symbol", choice(new String[]{"Automatic", "Always shown", "Never shown"}, same(atoms, x -> x.show), i -> atoms.forEach(x -> x.show = i)));
            r.put("Hydrogens stand", choice(new String[]{"Automatic", "Right", "Left", "Above", "Below"}, same(atoms, x -> side(x.hpos)), i -> atoms.forEach(x -> x.hpos = SIDES[i])));
            List<Atom> real = atoms.stream().filter(x -> !x.label).toList();
            if (!real.isEmpty()) {
                Atom e = real.get(0);
                r.put(varies("Charge", real, Elements::charge), number(Elements.charge(e), -8, 8, 1, v -> real.forEach(x -> {
                    x.charge = (int) v;
                    x.autoIon = false;
                })));
                r.put(null, check("Charge next to the symbol", e.chargeAtSymbol, on -> real.forEach(x -> x.chargeAtSymbol = on)));
                r.put("Hydrogens", choice(new String[]{"Automatic", "0", "1", "2", "3", "4"}, same(real, x -> x.hydrogens + 1), i -> real.forEach(x -> x.hydrogens = i - 1)));
                r.put(varies("Isotope mass", real, x -> x.isotope), number(e.isotope, 0, 300, 1, v -> real.forEach(x -> x.isotope = (int) v)));
                r.put("Unpaired electrons", choice(new String[]{"None", "Radical", "Singlet biradical", "Triplet biradical"}, same(real, x -> x.radical), i -> real.forEach(x -> x.radical = i)));
                r.put(varies("Lone pairs", real, x -> x.lonePairs), number(e.lonePairs, 0, 4, 1, v -> real.forEach(x -> x.lonePairs = (int) v)));
                r.put("Lone pairs as", choice(new String[]{"Two dots", "Line"}, same(real, x -> Look.of(x).pairLines ? 1 : 0), i -> look("pairLines", true, false, l -> l.pairLines = i == 1)));
                r.put(null, check("Show valence", e.showValence, on -> real.forEach(x -> x.showValence = on)));
            }
            if (atoms.size() == 1) r.put("Number", text(a.number, s -> a.number = s.trim()));
            r.put("Number shift right", size(a.numberX, -50, 50, v -> atoms.forEach(x -> x.numberX = v)));
            r.put("Number shift down", size(a.numberY, -50, 50, v -> atoms.forEach(x -> x.numberY = v)));
            if (atoms.size() == 1) r.put("Reaction map", number(a.map, 0, 999, 1, v -> a.map = (int) v));
        }
        mark(r, true, false);
        tab("Atom", r);
    }

    private static final int[] SIDES = {Atom.H_AUTO, Atom.H_RIGHT, Atom.H_LEFT, Atom.H_UP, Atom.H_DOWN};

    private static int side(int hpos) {
        for (int i = 0; i < SIDES.length; i++) if (SIDES[i] == hpos) return i;
        return 0;
    }

    private void bond(Page p, List<Bond> bonds) {
        if (bonds.isEmpty() && (p.hasSelection() || p.bonds.isEmpty())) return;
        Bond b = bonds.isEmpty() ? null : bonds.get(0);
        Look k = Look.of(b != null ? b : p.bonds.get(0));
        Rows r = new Rows();
        if (b != null) {
            String[] styles = {"Plain", "Wedge", "Hashed wedge", "Wavy", "Bold", "Coordinating", "Hydrogen", "Partial", "Delocalised"};
            r.put("Type", choice(styles, same(bonds, x -> x.style.ordinal()), i -> bonds.forEach(x -> {
                x.style = Bond.Style.values()[i];
                if (x.style != Bond.Style.PLAIN) x.order = 1;
            })));
            r.put("Order", choice(new String[]{"Single", "Double", "Triple"}, same(bonds, x -> x.order - 1), i -> bonds.forEach(x -> {
                x.order = i + 1;
                if (i > 0) x.style = Bond.Style.PLAIN;
            })));
            r.put("Second line", choice(new String[]{"Automatic", "On one side", "On the other side", "Centred"}, same(bonds, x -> x.side), i -> bonds.forEach(x -> x.side = i)));
            r.put("Colour", color(b.color, "Default", c -> bonds.forEach(x -> x.color = c)));
            List<String> q = new ArrayList<>(Search.BONDS.keySet());
            String[] names = new String[q.size() + 1];
            names[0] = "None";
            for (int i = 0; i < q.size(); i++) names[i + 1] = Search.BONDS.get(q.get(i))[1];
            r.put("Search query", choice(names, same(bonds, x -> q.indexOf(x.query) + 1), i -> bonds.forEach(x -> x.query = i == 0 ? "" : q.get(i - 1))));
        }
        r.put("Line width", size(k.line, 0.02, 10, v -> look("line", false, true, l -> l.line = v)));
        r.put("Multiple bond gap", size(k.gap, 0.1, 20, v -> look("gap", false, true, l -> l.gap = v)));
        r.put("Second line shorter by", size(k.trim, 0, 20, v -> look("trim", false, true, l -> l.trim = v)));
        r.put("Wedge width", size(k.wedge, 0.1, 20, v -> look("wedge", false, true, l -> l.wedge = v)));
        r.put("Hash distance", size(k.step, 0.05, 10, v -> look("step", false, true, l -> l.step = v)));
        r.put("Bold bond width", size(k.thick, 0.05, 20, v -> look("thick", false, true, l -> l.thick = v)));
        r.put("Coordination arrow", size(k.arrow, 0.2, 20, v -> look("arrow", false, true, l -> l.arrow = v)));
        mark(r, false, true);
        tab("Bond", r);
    }

    // ---- objects -------------------------------------------------------------------------------

    private void object(List<Fig> figs) {
        Fig f = figs.get(0);
        Rows r = new Rows();
        var prefs = Settings.PREFS.node("objects");
        JComboBox<String> style = new JComboBox<>();
        Runnable names = () -> {
            style.removeAllItems();
            try {
                for (String s : prefs.keys()) style.addItem(s);
            } catch (java.util.prefs.BackingStoreException e) {
                System.err.println("Cannot read saved styles: " + e.getMessage());
            }
        };
        names.run();
        boolean styled = !f.styleNames().isEmpty();
        if (styled) r.put("Style", style);
        if (styled) r.put(null, row(button("Apply", "Give the objects this style", () -> {
            if (style.getSelectedItem() == null) return;
            Fig s = f.copy();
            Set<String> has = s.decodeStyle(prefs.get(style.getSelectedItem().toString(), ""));
            canvas.edit(() -> figs.forEach(x -> {
                Set<String> n = x.styleNames();
                n.retainAll(has);
                x.copyStyle(s, n);
            }));
        }), button("Save as…", "Keep the current settings under a name", () -> {
            String s = JOptionPane.showInputDialog(this, "Name of the style");
            if (s == null || s.isBlank() || s.trim().length() > 60) return;
            prefs.put(s.trim(), f.encodeStyle(f.styleNames()));
            names.run();
            style.setSelectedItem(s.trim());
        }), button("Delete", "Delete a saved style", () -> {
            if (style.getSelectedItem() == null) return;
            prefs.remove(style.getSelectedItem().toString());
            names.run();
        })));
        if (f.on == null) {
            var b = canvas.page().bounds(true);
            // Position and size always refer to the current frame, also after other changes.
            r.put("Left", size(b.getMinX(), -500, 3000, v -> move(v - canvas.page().bounds(true).getMinX(), 0)));
            r.put("Top", size(b.getMinY(), -500, 3000, v -> move(0, v - canvas.page().bounds(true).getMinY())));
            // Pictures keep their proportions.
            boolean lock = figs.stream().allMatch(x -> x.kind == Fig.Kind.IMAGE);
            if (b.getWidth() > 0.01) r.put("Width", size(b.getWidth(), 0.1, 3000, v -> {
                double k = v / canvas.page().bounds(true).getWidth();
                stretch(k, lock ? k : 1);
            }));
            if (b.getHeight() > 0.01) r.put("Height", size(b.getHeight(), 0.1, 3000, v -> {
                double k = v / canvas.page().bounds(true).getHeight();
                stretch(lock ? k : 1, k);
            }));
            if (lock) r.put(null, button("Restore Proportions", "Undo stretching; the width stays", () -> canvas.edit(() -> figs.forEach(x -> {
                if (x.decoded == null) return;
                var q = x.frame();
                double h = q.width * x.decoded.getHeight() / x.decoded.getWidth();
                x.pts.get(0).setLocation(q.x, q.y);
                x.pts.get(1).setLocation(q.x + q.width, q.y + h);
            }))));
            if (f.boxLike()) r.put("Rotation, °", number(Math.round(Math.toDegrees(f.angle) * 10) / 10.0, -360, 360, 5, v -> figs.forEach(x -> {
                if (x.boxLike()) x.angle = Math.toRadians(v);
            })));
        }
        r.put("Opacity, %", number(Math.round(f.opacity * 100), 0, 100, 5, v -> figs.forEach(x -> x.opacity = v / 100)));
        if (styled) r.put(null, button("Set as Default", "New objects of this kind will look like this", () -> {
            Fig.base.copyStyle(f, f.styleNames());
            Fig.saveBase();
            canvas.penWidth = Fig.base.width;
            canvas.penDashed = Fig.base.dashed;
            canvas.host().tell("New objects will have this style");
        }));
        tab("Object", r);
    }

    private void move(double dx, double dy) {
        canvas.page().transform(AffineTransform.getTranslateInstance(dx, dy), true);
    }

    private void stretch(double sx, double sy) {
        var b = canvas.page().bounds(true);
        AffineTransform t = AffineTransform.getTranslateInstance(b.getMinX(), b.getMinY());
        t.scale(sx, sy);
        t.translate(-b.getMinX(), -b.getMinY());
        canvas.page().transform(t, true);
        canvas.page().figs.stream().filter(f -> f.sel).forEach(Painter::fitText);
    }

    private void line(List<Fig> figs) {
        Fig f = figs.stream().filter(x -> x.styleNames().contains("width")).findFirst().orElseThrow();
        Rows r = new Rows();
        r.put("Colour", color(f.stroke, "Default", c -> figs.forEach(x -> x.style("stroke", c))));
        r.put("Width", size(f.width, 0.02, 20, v -> figs.forEach(x -> x.width = v)));
        r.put("Line", choice(new String[]{"Solid", "Dashed", "Dotted", "Dash and dot"}, f.dashed ? f.pattern + 1 : 0, i -> figs.forEach(x -> {
            x.dashed = i > 0;
            x.pattern = Math.max(0, i - 1);
        })));
        if (f.styleNames().contains("headLength")) {
            List<Fig> open = figs.stream().filter(x -> x.styleNames().contains("headLength")).toList();
            String[] heads = {"None", "Arrow", "Both ends", "Equilibrium", "Retrosynthesis", "Crossed out", "Single electron"};
            r.put("Ending", choice(heads, f.head.ordinal(), i -> open.forEach(x -> x.head = Fig.Head.values()[i])));
            r.put("Head length, %", number(Math.round(f.headLength * 100), 20, 1000, 10, v -> open.forEach(x -> x.headLength = v / 100)));
            r.put("Head width, %", number(Math.round(f.headWidth * 100), 20, 1000, 10, v -> open.forEach(x -> x.headWidth = v / 100)));
            r.put(null, button("Reverse Direction", "Swap the start and the end", () -> canvas.edit(() -> open.forEach(x -> {
                if (x.kind == Fig.Kind.ARC) Collections.swap(x.pts, 0, 1);
                else Collections.reverse(x.pts);
            }))));
            if (f.kind == Fig.Kind.ARC) r.put("Curvature, %", number(Math.round(f.bend() * 100), -300, 300, 5, v -> open.forEach(x -> {
                if (x.kind == Fig.Kind.ARC) x.setBend(v / 100);
            })));
            if (f.kind == Fig.Kind.ARC) r.put(null, row(button("Choose Side", "Bend to the side with more free space", () -> canvas.edit(() -> open.forEach(x -> {
                if (x.kind == Fig.Kind.ARC) x.setBend(Math.abs(x.bend()) * Ops.bendSide(canvas.page(), x, Math.abs(x.bend()), 0));
            }))), button("Other Side", "Bend to the opposite side", () -> canvas.edit(() -> open.forEach(x -> {
                if (x.kind == Fig.Kind.ARC) x.setBend(-x.bend());
            })))));
        }
        if (f.kind == Fig.Kind.BRACKETS)
            r.put("Bracket", choice(new String[]{"Square", "Round", "Curly"}, f.bracket.ordinal(), i -> figs.forEach(x -> x.bracket = Fig.Bracket.values()[i])));
        tab("Line", r);
    }

    private void fill(List<Fig> figs) {
        List<Fig> l = figs.stream().filter(x -> x.styleNames().contains("fill")).toList();
        Fig f = l.get(0);
        Rows r = new Rows();
        r.put("Colour", color(f.fill, "No fill", c -> l.forEach(x -> x.fill = c)));
        r.put("Shade to", color(f.fill2, "No gradient", c -> l.forEach(x -> {
            x.fill2 = c;
            if (x.fill == null) x.fill = Color.WHITE;
        })));
        r.put("Pattern", choice(new String[]{"Plain", "Rising lines", "Falling lines", "Crossed lines", "Horizontal lines"}, f.hatch, i -> l.forEach(x -> {
            x.hatch = i;
            if (i > 0 && x.fill == null) x.fill = Color.GRAY;
        })));
        r.put(null, check("Shadow", f.shadow, on -> l.forEach(x -> x.shadow = on)));
        if (f.kind == Fig.Kind.ROUNDRECT || f.kind == Fig.Kind.CALLOUT)
            r.put("Corner radius, %", number(Math.round(f.corner * 100), 0, 50, 5, v -> l.forEach(x -> x.corner = v / 100)));
        if (f.kind == Fig.Kind.TABLE) {
            r.put(null, check("First row is a heading", f.header, on -> l.forEach(x -> x.header = on)));
            r.put(null, button("Edit Cells…", "Change the contents of the table", () -> canvas.host().editTable(f)));
        }
        tab("Fill", r);
    }

    private JButton onPage(Fig f, Slot s, String name) {
        return button(name, "On the page, with fonts, sizes, colours and indices", () -> canvas.editText(f, s));
    }

    private void words(List<Fig> figs) {
        Fig f = figs.stream().filter(x -> x.styleNames().contains("family") || !x.boxLike()).findFirst().orElseThrow();
        Rows r = new Rows();
        Runnable fit = () -> figs.forEach(Painter::fitText);
        if (figs.size() == 1) {
            if (f.kind == Fig.Kind.TEXT || f.kind == Fig.Kind.CALLOUT) r.put("Text", area(f.text, 4, s -> {
                Rich.retext(f, s);
                fit.run();
            }));
            if (f.kind == Fig.Kind.TEXT || f.kind == Fig.Kind.CALLOUT)
                r.put(null, button("Edit on the Page…", "Fonts, sizes, colours and indices for parts of the text", () -> canvas.editText(f)));
            if (f.kind == Fig.Kind.BRACKETS) {
                r.put("Lower index", text(f.text, s -> Slot.INDEX.retext(f, s)));
                r.put("Upper index", text(f.above, s -> Slot.ABOVE.retext(f, s)));
                r.put(null, row(onPage(f, Slot.INDEX, "Edit Lower…"), onPage(f, Slot.ABOVE, "Edit Upper…")));
            }
            if (!f.boxLike()) {
                r.put("Text above", area(f.above, 2, s -> Slot.ABOVE.retext(f, s)));
                r.put("Text below", area(f.below, 2, s -> Slot.BELOW.retext(f, s)));
                if (Slot.arrow(f)) r.put(null, row(onPage(f, Slot.ABOVE, "Edit Above…"), onPage(f, Slot.BELOW, "Edit Below…")));
            }
        }
        r.put("Font", font(f.family, s -> {
            figs.forEach(x -> x.style("family", s));
            fit.run();
        }));
        r.put("Size, pt", number(Math.round(f.fontSize / PT * 10) / 10.0, 1, 400, 1, v -> {
            figs.forEach(x -> x.style("fontSize", v * PT));
            fit.run();
        }));
        r.put("Colour", color(f.stroke, "Default", c -> figs.forEach(x -> x.style("stroke", c))));
        r.put(null, row(check("Bold", f.bold, on -> {
            figs.forEach(x -> x.style("bold", on));
            fit.run();
        }), check("Italic", f.italic, on -> {
            figs.forEach(x -> x.style("italic", on));
            fit.run();
        })));
        if (f.boxLike()) {
            r.put(null, row(check("Underlined", f.underline, on -> figs.forEach(x -> x.style("underline", on))), check("Struck out", f.strike, on -> figs.forEach(x -> x.style("strike", on)))));
            r.put("Alignment", choice(new String[]{"Left", "Centred", "Right"}, f.align, i -> figs.forEach(x -> x.align = i)));
            r.put("Line spacing, %", number(Math.round(f.spacing * 100), 60, 400, 10, v -> {
                figs.forEach(x -> x.spacing = v / 100);
                fit.run();
            }));
            r.put(null, check("Chemical formula (digits as subscripts)", f.formula, on -> {
                figs.forEach(x -> x.formula = on);
                fit.run();
            }));
            if (f.kind == Fig.Kind.TEXT) {
                r.put(null, check("Break lines at the width of the box", f.wrap > 0, on -> {
                    figs.stream().filter(x -> x.kind == Fig.Kind.TEXT).forEach(x -> x.wrap = on ? x.frame().width : 0);
                    fit.run();
                }));
                r.put(null, check("Frame", f.framed, on -> figs.forEach(x -> x.framed = on)));
                r.put("Background", color(f.fill, "Transparent", c -> figs.forEach(x -> x.fill = c)));
            }
        }
        tab("Text", r);
    }
}
