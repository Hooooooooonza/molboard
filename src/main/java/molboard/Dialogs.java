package molboard;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

/** Secondary windows. */
final class Dialogs {
    static JPanel form(Object... rows) {
        JPanel p = new JPanel(new GridBagLayout());
        GridBagConstraints c = new GridBagConstraints();
        c.insets = new Insets(3, 4, 3, 4);
        c.fill = GridBagConstraints.HORIZONTAL;
        for (int i = 0; i < rows.length; i += 2) {
            c.gridy = i / 2;
            c.gridx = 0;
            c.weightx = 0;
            if (rows[i] != null) {
                c.gridwidth = 1;
                JLabel l = new JLabel((String) rows[i]);
                l.setLabelFor((Component) rows[i + 1]);
                p.add(l, c);
                c.gridx = 1;
            } else c.gridwidth = 2;
            c.weightx = 1;
            p.add((Component) rows[i + 1], c);
        }
        p.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
        return p;
    }

    private static boolean ok(Component parent, String title, JComponent c) {
        return JOptionPane.showConfirmDialog(parent, c, title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) == JOptionPane.OK_OPTION;
    }

    /** The button of the same row that lies the given number of places further; goes round at the ends. */
    static JButton neighbour(JButton from, int step) {
        List<JButton> row = new ArrayList<>();
        for (Component c : from.getParent().getComponents())
            if (c instanceof JButton b && b.isVisible() && b.isEnabled() && b.isFocusable() && Math.abs(b.getY() - from.getY()) < Math.max(1, from.getHeight() / 2)) row.add(b);
        row.sort(Comparator.comparingInt(Component::getX));
        return row.isEmpty() ? from : row.get(Math.floorMod(row.indexOf(from) + step, row.size()));
    }

    /** In dialogs the arrows move between buttons and Enter presses the one that has the focus. */
    static boolean buttonKeys(KeyEvent e) {
        if (e.getID() != KeyEvent.KEY_PRESSED || e.getModifiersEx() != 0 || !(e.getComponent() instanceof JButton b)
                || !(SwingUtilities.getWindowAncestor(b) instanceof JDialog)) return false;
        int k = e.getKeyCode();
        if (k == KeyEvent.VK_ENTER) {
            e.consume();
            b.doClick();
            return true;
        }
        if (k != KeyEvent.VK_LEFT && k != KeyEvent.VK_RIGHT) return false;
        JButton n = neighbour(b, k == KeyEvent.VK_LEFT ? -1 : 1);
        n.requestFocusInWindow();
        // The highlighted button is always the one Enter presses.
        if (n.isDefaultCapable()) n.getRootPane().setDefaultButton(n);
        e.consume();
        return true;
    }

    static void closeOnEscape(JDialog d) {
        d.getRootPane().registerKeyboardAction(e -> d.setVisible(false), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    /** Modeless periodic table. */
    static JDialog periodicTable(Window owner, Consumer<String> pick) {
        JDialog d = new JDialog(owner, "Periodic Table");
        JPanel grid = new JPanel(new GridBagLayout());
        JLabel info = new JLabel("Point at an element");
        info.setFont(info.getFont().deriveFont(15f));
        info.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.insets = new Insets(1, 1, 1, 1);
        for (Elements.Info e : Elements.ALL.values()) {
            JButton b = new JButton("<html><center><font size=2>" + e.z() + "</font><br><b>" + e.sym() + "</b></center></html>");
            b.setMargin(new Insets(1, 1, 1, 1));
            b.setPreferredSize(new Dimension(42, 40));
            b.setFocusPainted(false);
            int rgb = switch (e.family()) {
                case "noble" -> 0xC9B8E8;
                case "halogen" -> 0xF3D27A;
                case "metalloid" -> 0xB9DDB0;
                case "nonmetal" -> 0xF4B79B;
                default -> 0xB5D3DE;
            };
            b.setBackground(new Color(rgb));
            b.setForeground(new Color(0x1E2A30));
            b.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent ev) {
                    info.setText(e.z() + "  " + e.sym() + "  –  " + e.name() + ",  " + e.mass() + " g/mol"
                            + (e.ion() > 0 ? ",  common ion " + e.sym() + (e.ion() > 1 ? e.ion() : "") + "+" : ""));
                }
            });
            b.addActionListener(ev -> {
                pick.accept(e.sym());
                d.setVisible(false);
            });
            c.gridx = e.col();
            c.gridy = e.row() > 8 ? e.row() + 1 : e.row();
            grid.add(b, c);
        }
        c.gridx = 1;
        c.gridy = 8;
        grid.add(Box.createVerticalStrut(10), c);
        d.add(info, BorderLayout.NORTH);
        d.add(grid);
        d.pack();
        d.setLocationRelativeTo(owner);
        closeOnEscape(d);
        return d;
    }

    /** A structure preview; the click position chooses the attachment atom or fusing bond. */
    private static final class Thumb extends JButton {
        private final Template template;
        private double scale, ox, oy;

        Thumb(Template t, Consumer<Template> pick) {
            template = t;
            setPreferredSize(new Dimension(128, 122));
            setToolTipText(t.name + " – click the atom or bond to attach by");
            setBackground(Color.WHITE);
            setForeground(new Color(0x333333));
            setText(t.name);
            setFont(getFont().deriveFont(11f));
            setVerticalAlignment(BOTTOM);
            setMargin(new Insets(2, 2, 3, 2));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || scale == 0) return;
                    double x = (e.getX() - ox) / scale, y = (e.getY() - oy) / scale;
                    Atom a = Ops.nearest(template.page, x, y, 0.35, null);
                    Bond b = a == null ? Ops.nearestBond(template.page, x, y, 0.3) : null;
                    if (a != null) {
                        template.attach = template.page.atoms.indexOf(a);
                        template.out = Ops.newBondAngle(a);
                    } else if (b != null) template.fuse = template.page.bonds.indexOf(b);
                }
            });
            addActionListener(e -> pick.accept(t));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = (Graphics2D) g0.create();
            var b = template.page.bounds(false);
            double w = getWidth() - 34, h = getHeight() - 46;
            scale = Math.min(26, Math.min(w / Math.max(0.5, b.getWidth()), h / Math.max(0.5, b.getHeight())));
            ox = getWidth() / 2.0 - b.getCenterX() * scale;
            oy = (getHeight() - 16) / 2.0 - b.getCenterY() * scale;
            // The painter works in millimetres with standard bonds.
            Page p = template.page.copy();
            p.transform(java.awt.geom.AffineTransform.getScaleInstance(Look.base.bond, Look.base.bond), false);
            g.translate(ox, oy);
            g.scale(scale / Look.base.bond, scale / Look.base.bond);
            Painter t = new Painter();
            t.ink = new Color(0x20262B);
            t.paint(g, p);
            g.dispose();
        }
    }

    private static JScrollPane gallery(List<Template> list, Consumer<Template> pick) {
        JPanel p = new JPanel(new GridLayout(0, 5, 4, 4));
        for (Template t : list) p.add(new Thumb(t, pick));
        JPanel top = new JPanel(new BorderLayout());
        top.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        top.add(p, BorderLayout.NORTH);
        JScrollPane s = new JScrollPane(top);
        s.getVerticalScrollBar().setUnitIncrement(24);
        return s;
    }

    static List<Template> userTemplates() {
        List<Template> l = new ArrayList<>();
        Path dir = Settings.dataDir().resolve("templates");
        if (!Files.isDirectory(dir)) return l;
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir, "*." + FileIO.EXT)) {
            for (Path f : s) {
                try {
                    Page p = FileIO.fromBytes(Files.readAllBytes(f)).pages.get(0);
                    if (!p.atoms.isEmpty()) l.add(Template.fromPage(f.getFileName().toString().replaceFirst("\\.[^.]*$", ""), p, null));
                } catch (Exception e) {
                    System.err.println("Skipping damaged template " + f + ": " + e.getMessage());
                }
            }
        } catch (java.io.IOException e) {
            System.err.println("Cannot list templates: " + e.getMessage());
        }
        l.sort(Comparator.comparing(t -> t.name.toLowerCase(Locale.ROOT)));
        return l;
    }

    static JDialog templates(Window owner, Consumer<Template> pick, boolean user) {
        JDialog d = new JDialog(owner, "Templates");
        JTabbedPane tabs = new JTabbedPane(JTabbedPane.LEFT);
        List<String> names = new ArrayList<>(Library.ALL.keySet());
        names.add("My templates");
        for (String n : names) tabs.addTab(n, new JPanel());
        Consumer<Template> go = t -> {
            pick.accept(t);
            d.setVisible(false);
        };
        Runnable fill = () -> {
            int i = tabs.getSelectedIndex();
            if (tabs.getComponentAt(i) instanceof JScrollPane) return;
            if (i == names.size() - 1) {
                List<Template> l = userTemplates();
                tabs.setComponentAt(i, l.isEmpty()
                        ? new JLabel("Select a structure and choose Templates > Save as User Template.", SwingConstants.CENTER) : gallery(l, go));
            } else {
                List<Template> l = new ArrayList<>();
                Library.ALL.get(names.get(i)).forEach((n, s) -> l.add(Template.fromSmiles(n, s)));
                tabs.setComponentAt(i, gallery(l, go));
            }
        };
        tabs.addChangeListener(e -> fill.run());
        if (user) tabs.setSelectedIndex(names.size() - 1);
        fill.run();
        d.add(tabs);
        d.setSize(860, 580);
        d.setLocationRelativeTo(owner);
        closeOnEscape(d);
        return d;
    }

    static JDialog radicals(Window owner, Consumer<String> pick) {
        JDialog d = new JDialog(owner, "Table of Radicals");
        JPanel p = new JPanel(new GridLayout(0, 8, 3, 3));
        p.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));
        for (String s : Labels.SMILES.keySet()) {
            JButton b = new JButton(Icons.text(s));
            b.setToolTipText(s);
            b.addActionListener(e -> {
                pick.accept(s);
                d.setVisible(false);
            });
            p.add(b);
        }
        d.add(p);
        d.pack();
        d.setLocationRelativeTo(owner);
        closeOnEscape(d);
        return d;
    }

    /** Structure from an English name; the built-in library answers first. */
    /** A name that is not understood can be searched for in databases. */
    static Page fromName(Component parent, Consumer<String> databases) {
        JTextField f = new JTextField(32);
        List<String> known = new ArrayList<>();
        Library.ALL.values().forEach(m -> known.addAll(m.keySet()));
        known.sort(String.CASE_INSENSITIVE_ORDER);
        DefaultListModel<String> model = new DefaultListModel<>();
        JList<String> list = new JList<>(model);
        list.setVisibleRowCount(9);
        Runnable filter = () -> {
            model.clear();
            for (String s : known) if (s.toLowerCase(Locale.ROOT).contains(f.getText().trim().toLowerCase(Locale.ROOT))) model.addElement(s);
        };
        f.getDocument().addDocumentListener(new Simple.OnChange(filter));
        filter.run();
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && list.getSelectedValue() != null) {
                String s = list.getSelectedValue();
                SwingUtilities.invokeLater(() -> f.setText(s));
            }
        });
        JPanel p = new JPanel(new BorderLayout(6, 6));
        p.add(f, BorderLayout.NORTH);
        p.add(new JScrollPane(list));
        p.add(new JLabel("Systematic and common English names work, e.g. 2-methylpropan-1-ol."), BorderLayout.SOUTH);
        focus(f);
        if (!ok(parent, "Structure from Name", p) || f.getText().isBlank()) return null;
        String name = f.getText().trim();
        try {
            for (var m : Library.ALL.values())
                for (var e : m.entrySet()) if (e.getKey().equalsIgnoreCase(name)) return Chem.fromSmiles(e.getValue());
            return Chem.fromName(name);
        } catch (Exception e) {
            Object[] o = {"Search in Databases", "Cancel"};
            if (JOptionPane.showOptionDialog(parent, "\"" + (name.length() > 60 ? name.substring(0, 60) + "…" : name) + "\" is not a systematic name that can be drawn.\nPubChem and ChEBI know trivial and trade names. Search there?",
                    "Structure from Name", JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[0]) == 0) databases.accept(name);
            return null;
        }
    }

    static void focus(JComponent c) {
        c.addHierarchyListener(e -> {
            if (c.isShowing()) SwingUtilities.invokeLater(c::requestFocusInWindow);
        });
    }

    static void error(Component parent, Throwable e) {
        String m = e.getMessage() == null ? e.toString() : e.getMessage();
        JOptionPane.showMessageDialog(parent, m.length() > 400 ? m.substring(0, 400) + "…" : m, "MolBoard", JOptionPane.ERROR_MESSAGE);
    }

    static String askLabel(Component parent, String current) {
        JComboBox<String> b = new JComboBox<>(Labels.SMILES.keySet().toArray(new String[0]));
        b.setEditable(true);
        b.setSelectedItem(current);
        JTextField t = (JTextField) b.getEditor().getEditorComponent();
        focus(t);
        SwingUtilities.invokeLater(t::selectAll);
        return ok(parent, "Group Label", form("Label", b, null, new JLabel("Labels from the list can be expanded and count in calculations.")))
                ? b.getEditor().getItem().toString() : null;
    }

    static void atomProperties(Canvas c, Atom a) {
        JSpinner q = new JSpinner(new SpinnerNumberModel(Elements.charge(a), -8, 8, 1));
        JSpinner iso = new JSpinner(new SpinnerNumberModel(a.isotope, 0, 300, 1));
        JComboBox<String> h = new JComboBox<>(new String[]{"Automatic", "0", "1", "2", "3", "4"});
        h.setSelectedIndex(Math.min(5, a.hydrogens + 1));
        JComboBox<String> r = new JComboBox<>(new String[]{"None", "Radical", "Singlet biradical", "Triplet biradical"});
        r.setSelectedIndex(a.radical);
        JTextField n = new JTextField(a.number, 8);
        if (!ok(c, "Atom Properties – " + a.sym, form("Charge", q, "Isotope mass (0 = natural)", iso, "Hydrogens", h, "Unpaired electrons", r, "Number", n))) return;
        c.edit(() -> {
            if ((int) q.getValue() != Elements.charge(a)) {
                a.charge = (int) q.getValue();
                a.autoIon = false;
            }
            a.isotope = (int) iso.getValue();
            a.hydrogens = h.getSelectedIndex() - 1;
            a.radical = r.getSelectedIndex();
            a.number = n.getText().trim();
        });
    }

    /** Start and prefix for the numbering tool. */
    static boolean numbering(Canvas c) {
        JSpinner n = new JSpinner(new SpinnerNumberModel(c.firstNumber, 0, 9999, 1));
        JTextField p = new JTextField(c.numberPrefix, 6);
        if (!ok(c, "Numbering", form("Start at", n, "Text before the number", p))) return false;
        c.firstNumber = (int) n.getValue();
        c.numberPrefix = p.getText();
        return true;
    }

    /** @param setBase receives the new default style of structures */
    static boolean preferences(Component parent, Consumer<Look> setBase) {
        JCheckBox err = new JCheckBox("Underline impossible valences", Settings.showErrors), fix = new JCheckBox("Standard length and 15° angles when dragging (Shift inverts)", Settings.fixedBonds),
                page = new JCheckBox("Dark page in the dark theme", Settings.darkPage), scale = new JCheckBox("Resizing a structure also scales its text and lines", Settings.scaleLook);
        JComboBox<String> unit = new JComboBox<>(new String[]{"mm", "cm", "pt", "in"});
        unit.setSelectedItem(Settings.unit);
        Map<String, Look> looks = new LinkedHashMap<>(Look.BUILT_IN);
        looks.putAll(Look.saved());
        JComboBox<String> style = new JComboBox<>(new String[]{"Current default"});
        looks.keySet().forEach(style::addItem);
        looks.forEach((n, l) -> {
            if (l.equals(Look.base)) style.setSelectedItem(n);
        });
        Object was = style.getSelectedItem();
        JTabbedPane t = new JTabbedPane();
        t.addTab("General", form("Unit of length", unit, null, err, null, fix, null, scale, null, page));
        t.addTab("New structures", form("Style", style, null, new JLabel("<html>To make your own style, select a structure, set it up in<br>Properties and press Set as Default there.</html>")));
        Map<String, Color> colors = new TreeMap<>(Settings.ELEMENT_COLORS);
        JPanel swatches = new JPanel(new GridLayout(0, 5, 4, 4));
        JTextField add = new JTextField(4);
        Runnable[] fill = {null};
        fill[0] = () -> {
            swatches.removeAll();
            colors.forEach((s, c) -> {
                JButton b = new JButton(s);
                b.setForeground(c);
                b.setFont(b.getFont().deriveFont(Font.BOLD));
                b.addActionListener(e -> {
                    Color n = JColorChooser.showDialog(t, "Colour of " + s, c);
                    if (n == null) return;
                    colors.put(s, n);
                    fill[0].run();
                });
                swatches.add(b);
            });
            swatches.revalidate();
            swatches.repaint();
        };
        fill[0].run();
        JButton plus = new JButton("Add");
        plus.addActionListener(e -> {
            String s = add.getText().trim();
            if (!Elements.isElement(s)) return;
            Color n = JColorChooser.showDialog(t, "Colour of " + s, colors.getOrDefault(s, Color.BLACK));
            if (n != null) colors.put(s, n);
            fill[0].run();
        });
        JPanel ap = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        ap.add(add);
        ap.add(plus);
        t.addTab("Element colours", form(null, swatches, "Another element", ap, null, new JLabel("Used where Colour atoms by element is on.")));
        if (!ok(parent, "Preferences", t)) return false;
        Settings.showErrors = err.isSelected();
        Settings.fixedBonds = fix.isSelected();
        Settings.darkPage = page.isSelected();
        Settings.scaleLook = scale.isSelected();
        Settings.unit = (String) unit.getSelectedItem();
        Settings.ELEMENT_COLORS.clear();
        Settings.ELEMENT_COLORS.putAll(colors);
        if (style.getSelectedItem() != was && looks.containsKey(style.getSelectedItem())) setBase.accept(looks.get(style.getSelectedItem()));
        Settings.save();
        return true;
    }

    static void pageSetup(Canvas c) {
        String[] names = {"A5", "A4", "A3", "Letter", "Custom"};
        double[][] size = {{148, 210}, {210, 297}, {297, 420}, {215.9, 279.4}};
        Doc d = c.doc();
        double w0 = Math.min(d.width, d.height), h0 = Math.max(d.width, d.height);
        JComboBox<String> s = new JComboBox<>(names);
        s.setSelectedIndex(4);
        for (int i = 0; i < size.length; i++) if (Math.abs(size[i][0] - w0) < 0.1 && Math.abs(size[i][1] - h0) < 0.1) s.setSelectedIndex(i);
        JSpinner w = new JSpinner(new SpinnerNumberModel(w0, 30, 1500, 1.0)), h = new JSpinner(new SpinnerNumberModel(h0, 30, 1500, 1.0));
        JSpinner m = new JSpinner(new SpinnerNumberModel(d.margin, 0, 60, 0.1));
        JCheckBox land = new JCheckBox("Landscape", d.width > d.height);
        s.addActionListener(e -> {
            int i = s.getSelectedIndex();
            if (i < size.length) {
                w.setValue(size[i][0]);
                h.setValue(size[i][1]);
            }
        });
        if (!ok(c, "Page Setup", form("Paper", s, "Short side, mm", w, "Long side, mm", h, "Margin, mm", m, null, land))) return;
        double a = ((Number) w.getValue()).doubleValue(), b = ((Number) h.getValue()).doubleValue();
        c.edit(() -> {
            d.width = land.isSelected() ? Math.max(a, b) : Math.min(a, b);
            d.height = land.isSelected() ? Math.min(a, b) : Math.max(a, b);
            d.margin = ((Number) m.getValue()).doubleValue();
        });
        c.updateSize();
    }

    // ---- tables, brackets, sequences -----------------------------------------------------------

    static int[] newTable(Component parent) {
        JSpinner r = new JSpinner(new SpinnerNumberModel(3, 1, 100, 1)), c = new JSpinner(new SpinnerNumberModel(3, 1, 30, 1));
        return ok(parent, "Insert Table", form("Rows", r, "Columns", c)) ? new int[]{(int) r.getValue(), (int) c.getValue()} : null;
    }

    static void editTable(Canvas canvas, Fig f) {
        String[][] cells = Painter.cells(f);
        var model = new javax.swing.table.DefaultTableModel(cells, new Object[cells[0].length]);
        JTable t = new JTable(model);
        t.setTableHeader(null);
        t.setRowHeight(24);
        t.setShowGrid(true);
        t.setCellSelectionEnabled(true);
        t.putClientProperty("terminateEditOnFocusLost", true);
        // Typing replaces nothing by accident: a click starts editing where the cursor is.
        ((DefaultCellEditor) t.getDefaultEditor(Object.class)).setClickCountToStart(1);
        JCheckBox head = new JCheckBox("First row is a heading", f.header);
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        Object[][] b = {
            {"+ Row", (Runnable) () -> model.insertRow(t.getSelectedRow() < 0 ? model.getRowCount() : t.getSelectedRow() + 1, new Object[model.getColumnCount()])},
            {"− Row", (Runnable) () -> {
                if (model.getRowCount() > 1) model.removeRow(t.getSelectedRow() < 0 ? model.getRowCount() - 1 : t.getSelectedRow());
            }},
            {"+ Column", (Runnable) () -> model.addColumn("")},
            {"− Column", (Runnable) () -> {
                if (model.getColumnCount() > 1) model.setColumnCount(model.getColumnCount() - 1);
            }}};
        for (Object[] x : b) {
            JButton k = new JButton((String) x[0]);
            k.addActionListener(e -> {
                if (t.isEditing()) t.getCellEditor().stopCellEditing();
                ((Runnable) x[1]).run();
            });
            tools.add(k);
        }
        JPanel p = new JPanel(new BorderLayout(0, 6));
        JScrollPane s = new JScrollPane(t);
        s.setPreferredSize(new Dimension(560, 260));
        p.add(tools, BorderLayout.NORTH);
        p.add(s);
        p.add(head, BorderLayout.SOUTH);
        if (!ok(canvas, "Table", p)) return;
        if (t.isEditing()) t.getCellEditor().stopCellEditing();
        StringBuilder o = new StringBuilder();
        for (int i = 0; i < model.getRowCount(); i++) {
            if (i > 0) o.append('\n');
            for (int k = 0; k < model.getColumnCount(); k++) {
                Object v = model.getValueAt(i, k);
                o.append(k > 0 ? "\t" : "").append(v == null ? "" : v.toString().replaceAll("[\t\n]", " "));
            }
        }
        canvas.edit(() -> {
            Rich.retext(f, o.toString());
            f.header = head.isSelected();
            // Shrink to the contents again; a larger frame can be dragged by its handles.
            f.pts.get(1).setLocation(f.pts.get(0));
            Painter.fitText(f);
        });
    }

    /** Polymer and repeating unit brackets around the selection. */
    static void brackets(Canvas canvas) {
        if (canvas.page().isEmpty()) return;
        String[] names = {"Repeating unit", "Monomer", "Copolymer", "Random copolymer", "Alternating copolymer", "Block copolymer", "Mer unit", "Cross-linked", "Mixture", "Multiple group"};
        String[] index = {"n", "mon", "co", "ran", "alt", "blk", "mer", "xl", "mix", "2"};
        JComboBox<String> type = new JComboBox<>(names), link = new JComboBox<>(new String[]{"Not stated", "Head to tail (ht)", "Head to head (hh)", "Either (eu)"});
        JComboBox<String> shape = new JComboBox<>(new String[]{"Square", "Round", "Curly"});
        JTextField t = new JTextField("n", 6);
        type.addActionListener(e -> t.setText(index[type.getSelectedIndex()]));
        if (!ok(canvas, "Brackets", form("Type", type, "Index", t, "Connection", link, "Shape", shape))) return;
        String[] up = {"", "ht", "hh", "eu"};
        canvas.edit(() -> Ops.enclose(canvas.page(), Fig.Bracket.values()[shape.getSelectedIndex()], t.getText().trim(), up[link.getSelectedIndex()]));
    }

    /** Asks for a peptide sequence; null when cancelled. */
    static Page sequence(Component parent) {
        JTextArea s = new JTextArea(Settings.PREFS.get("sequence", ""), 4, 40);
        s.setLineWrap(true);
        JComboBox<String> as = new JComboBox<>(new String[]{"Full structure", "Residues as labels (Gly–Ala–…)", "One-letter text"});
        JComboBox<String> start = new JComboBox<>(new String[]{"H", "Ac", "Boc", "Fmoc"}), end = new JComboBox<>(new String[]{"OH", "NH2", "OMe"});
        JCheckBox ring = new JCheckBox("Cyclic");
        JTextField bridges = new JTextField(16);
        bridges.setToolTipText("Pairs of cysteines, for example 1-6, 3-12");
        JSpinner line = new JSpinner(new SpinnerNumberModel(10, 2, 100, 1));
        focus(s);
        while (ok(parent, "Peptide Sequence", form("Sequence", new JScrollPane(s), null, new JLabel("GAVL or Gly-Ala-Val-Leu; lower case (g, a) or D-Ala for D residues"),
                "Draw as", as, "Start", start, "End", end, null, ring, "Disulfide bridges", bridges, "Residues in a row", line)))
            try {
                List<String> r = Sequence.parse(s.getText());
                List<int[]> l = new ArrayList<>();
                for (String x : bridges.getText().trim().split("[,;\\s]+")) {
                    if (x.isEmpty()) continue;
                    if (!x.matches("\\d{1,3}-\\d{1,3}")) throw new IllegalArgumentException("Bridges are written as pairs, for example 1-6, 3-12");
                    l.add(new int[]{Integer.parseInt(x.split("-")[0]), Integer.parseInt(x.split("-")[1])});
                }
                Settings.PREFS.put("sequence", s.getText().length() > 2000 ? "" : s.getText());
                int per = (int) line.getValue();
                if (as.getSelectedIndex() == 0) return Sequence.structure(r, (String) start.getSelectedItem(), (String) end.getSelectedItem(), ring.isSelected(), l);
                if (as.getSelectedIndex() == 1) return Sequence.labels(r, (String) start.getSelectedItem(), (String) end.getSelectedItem(), ring.isSelected(), l, per);
                Fig f = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
                f.family = Font.MONOSPACED;
                f.text = Sequence.text(r, Math.max(10, per));
                Painter.fitText(f);
                Page p = new Page();
                p.figs.add(f);
                return p;
            } catch (Exception e) {
                error(parent, e);
            }
        return null;
    }

    // ---- choosing from drawings ----------------------------------------------------------------

    /** Picture of a page scaled to fit. */
    static Icon thumbnail(Page p, int w, int h) {
        var r = Painter.inkBounds(p);
        return new Icon() {
            public int getIconWidth() {
                return w;
            }

            public int getIconHeight() {
                return h;
            }

            public void paintIcon(Component c, Graphics g0, int x, int y) {
                if (r == null) return;
                Graphics2D g = (Graphics2D) g0.create();
                g.setColor(Color.WHITE);
                g.fillRect(x, y, w, h);
                double k = Math.min(4, Math.min((w - 10) / r.getWidth(), (h - 10) / r.getHeight()));
                g.translate(x + w / 2.0, y + h / 2.0);
                g.scale(k, k);
                g.translate(-r.getCenterX(), -r.getCenterY());
                new Painter().paint(g, p);
                g.dispose();
            }
        };
    }

    record Choice(int index, int action) {}

    /** Shows drawings side by side; null when closed. */
    static Choice choose(Component parent, String title, List<Page> pages, List<String> names, String... actions) {
        JList<Integer> l = new JList<>();
        DefaultListModel<Integer> m = new DefaultListModel<>();
        for (int i = 0; i < pages.size(); i++) m.addElement(i);
        l.setModel(m);
        List<Icon> icons = pages.stream().map(p -> thumbnail(p, 190, 140)).toList();
        l.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> x, Object v, int i, boolean sel, boolean focus) {
                JLabel c = (JLabel) super.getListCellRendererComponent(x, v, i, sel, focus);
                c.setText(names == null ? String.valueOf(i + 1) : names.get(i));
                c.setIcon(icons.get(i));
                c.setHorizontalTextPosition(CENTER);
                c.setVerticalTextPosition(BOTTOM);
                c.setHorizontalAlignment(CENTER);
                c.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
                return c;
            }
        });
        l.setLayoutOrientation(JList.HORIZONTAL_WRAP);
        l.setVisibleRowCount(-1);
        l.setSelectedIndex(0);
        JScrollPane s = new JScrollPane(l);
        s.setPreferredSize(new Dimension(650, 380));
        Object[] o = Arrays.copyOf(actions, actions.length + 1, Object[].class);
        o[actions.length] = "Close";
        int r = JOptionPane.showOptionDialog(parent, s, title, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]);
        return r < 0 || r >= actions.length || l.getSelectedIndex() < 0 ? null : new Choice(l.getSelectedIndex(), r);
    }

    // ---- search in files -----------------------------------------------------------------------

    static JDialog search(Window owner, Canvas canvas, Consumer<Search.Hit> open) {
        JDialog d = new JDialog(owner, "Search for Structure in Files");
        JTextField folder = new JTextField(Settings.PREFS.get("searchDir", Settings.PREFS.get("dir", System.getProperty("user.home"))), 34);
        JButton browse = new JButton("Browse…"), go = new JButton("Search");
        JCheckBox deep = new JCheckBox("Subfolders too", true);
        JComboBox<String> how = new JComboBox<>(new String[]{"Structures containing the drawing", "Exactly the drawn structure"});
        JLabel state = new JLabel("Searches in mbd, mol, sdf, smi and inchi files.");
        DefaultListModel<Search.Hit> m = new DefaultListModel<>();
        JList<Search.Hit> list = new JList<>(m);
        Map<Search.Hit, Icon> icons = new IdentityHashMap<>();
        list.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> x, Object v, int i, boolean sel, boolean focus) {
                Search.Hit h = (Search.Hit) v;
                JLabel c = (JLabel) super.getListCellRendererComponent(x, h.file().getName() + ", no. " + h.page(), i, sel, focus);
                c.setIcon(icons.computeIfAbsent(h, k -> thumbnail(k.content(), 130, 90)));
                c.setToolTipText(h.file().getPath());
                c.setBorder(BorderFactory.createEmptyBorder(3, 4, 3, 4));
                return c;
            }
        });
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) open.accept(list.getSelectedValue());
            }
        });
        browse.addActionListener(e -> {
            JFileChooser c = new JFileChooser(folder.getText());
            c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if (c.showOpenDialog(d) == JFileChooser.APPROVE_OPTION) folder.setText(c.getSelectedFile().getPath());
        });
        SwingWorker<?, ?>[] running = {null};
        go.addActionListener(e -> {
            if (running[0] != null) {
                running[0].cancel(false);
                return;
            }
            Search s;
            Path dir = Path.of(folder.getText().trim());
            try {
                if (!Files.isDirectory(dir)) throw new java.io.IOException("This folder does not exist: " + dir);
                s = new Search(canvas.page(), how.getSelectedIndex() == 1);
            } catch (Exception x) {
                error(d, x);
                return;
            }
            Settings.PREFS.put("searchDir", dir.toString());
            m.clear();
            icons.clear();
            go.setText("Stop");
            SwingWorker<Search.Summary, Object> w = new SwingWorker<>() {
                @Override
                protected Search.Summary doInBackground() throws Exception {
                    int[] n = {0};
                    return s.run(dir, deep.isSelected(), () -> isCancelled() || n[0] >= 2000, h -> {
                        n[0]++;
                        publish(h);
                    }, f -> publish(f));
                }

                @Override
                protected void process(List<Object> l) {
                    for (Object o : l)
                        if (o instanceof Search.Hit h) m.addElement(h);
                        else state.setText("Reading " + ((Path) o).getFileName());
                }

                @Override
                protected void done() {
                    running[0] = null;
                    go.setText("Search");
                    if (isCancelled()) {
                        state.setText("Stopped. " + m.size() + " found.");
                        return;
                    }
                    try {
                        Search.Summary r = get();
                        // Results published last arrive after this method.
                        SwingUtilities.invokeLater(() -> state.setText(m.size() + (m.size() >= 2000 ? " or more" : "") + " found in " + r.files() + " files."
                                + (r.unreadable().isEmpty() ? "" : " " + r.unreadable().size() + " could not be read (point here).")));
                        state.setToolTipText(r.unreadable().isEmpty() ? null : "<html>" + String.join("<br>", r.unreadable().subList(0, Math.min(20, r.unreadable().size())))
                                .replace("&", "&amp;").replace("<", "&lt;").replace("&lt;br>", "<br>"));
                    } catch (InterruptedException x) {
                        Thread.currentThread().interrupt();
                    } catch (java.util.concurrent.ExecutionException x) {
                        error(d, x.getCause());
                    }
                }
            };
            running[0] = w;
            w.execute();
        });
        JPanel f = new JPanel(new BorderLayout(4, 0));
        f.add(folder);
        f.add(browse, BorderLayout.EAST);
        JPanel b = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        b.add(deep);
        b.add(go);
        d.add(form("Folder", f, "Find", how, null, b), BorderLayout.NORTH);
        d.add(new JScrollPane(list));
        state.setBorder(BorderFactory.createEmptyBorder(5, 10, 6, 10));
        d.add(state, BorderLayout.SOUTH);
        d.setSize(620, 560);
        d.setLocationRelativeTo(owner);
        closeOnEscape(d);
        d.getRootPane().setDefaultButton(go);
        return d;
    }
}
