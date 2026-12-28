package molboard;

import javax.swing.*;
import javax.swing.plaf.basic.BasicComboBoxRenderer;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Toolbar shown while a text is being edited. */
final class TextBar extends JPanel {
    private static final double PT = 25.4 / 72;
    private static final Integer[] SIZES = {6, 7, 8, 9, 10, 11, 12, 14, 16, 18, 20, 24, 28, 32, 36, 48, 72};
    private static final int[] SPACINGS = {100, 120, 150, 200};

    private TextEditor editor;
    private boolean showing;
    private final JToolBar bar = new JToolBar();
    private final JComboBox<String> font = new JComboBox<>();
    private final JComboBox<Object> size = new JComboBox<>(SIZES);
    private final Map<JToggleButton, Function<TextEditor, Boolean>> toggles = new LinkedHashMap<>();
    private final JButton colour, undo, redo;
    private Color shown;

    TextBar(int[] palette, Runnable symbols, Runnable done) {
        super(new BorderLayout());
        bar.setFloatable(false);
        bar.setBorder(BorderFactory.createEmptyBorder(1, 3, 1, 3));
        undo = button("undo", "Undo (Ctrl+Z)", TextEditor::undo);
        redo = button("redo", "Redo (Ctrl+Y)", TextEditor::redo);
        bar.addSeparator();

        fonts();
        font.setToolTipText("Font");
        font.setMaximumRowCount(18);
        font.setPrototypeDisplayValue("The name of a fairly long font");
        font.setRenderer(new Sample());
        fix(font, 170);
        font.addActionListener(e -> {
            Object f = font.getSelectedItem();
            if (!showing && f != null) editor.format(m -> m.family(f.toString()));
        });
        back(font);
        bar.add(font);
        bar.add(Box.createHorizontalStrut(4));
        size.setEditable(true);
        size.setMaximumRowCount(SIZES.length);
        size.setToolTipText("Size in points");
        fix(size, 66);
        size.addActionListener(e -> {
            if (showing || size.getSelectedItem() == null) return;
            double v = points(size.getSelectedItem().toString());
            if (v > 0) editor.format(m -> m.size(v * PT));
            else refresh();
            if (!size.isPopupVisible()) editor.requestFocusInWindow();
        });
        back(size);
        bar.add(size);
        bar.addSeparator();

        toggle("bold", "Bold (Ctrl+B)", TextEditor::bold, e -> Boolean.TRUE.equals(e.common(Rich.Mark::bold)));
        toggle("italic", "Italic (Ctrl+I)", TextEditor::italic, e -> Boolean.TRUE.equals(e.common(Rich.Mark::italic)));
        toggle("underline", "Underline (Ctrl+U)", TextEditor::underline, e -> Boolean.TRUE.equals(e.common(Rich.Mark::underline)));
        toggle("strike", "Strike out", TextEditor::strike, e -> Boolean.TRUE.equals(e.common(Rich.Mark::strike)));
        colour = new JButton(new Letter());
        style(colour, "Text colour");
        colour.addActionListener(e -> colours(palette));
        bar.add(colour);
        bar.addSeparator();
        toggle("lower", "Subscript (Ctrl+↓)", e -> e.script(1), e -> script(e) == 1);
        toggle("upper", "Superscript (Ctrl+↑)", e -> e.script(-1), e -> script(e) == -1);
        button("formula", "Format the selection or the word as a chemical formula; again to undo it", TextEditor::formula);
        JButton sym = new JButton(Icons.text("Ω"));
        style(sym, "Insert a symbol");
        sym.addActionListener(e -> symbols.run());
        symbol = sym;
        bar.add(sym);
        bar.addSeparator();
        String[] sides = {"Align left (Ctrl+L)", "Centre (Ctrl+E)", "Align right (Ctrl+R)"};
        for (int i = 0; i < 3; i++) {
            int k = i;
            toggle("text-" + i, sides[i], e -> e.align(k), e -> e.align() == k);
        }
        JButton space = new JButton(Icons.withOptions(Icons.get("spacing")));
        style(space, "Line spacing");
        space.addActionListener(e -> spacing(space));
        bar.add(space);
        bar.addSeparator();
        button("clear", "Clear formatting (Ctrl+Space)", TextEditor::clear);
        JButton more = new JButton(Icons.withOptions(Icons.get("properties")));
        style(more, "Options");
        more.addActionListener(e -> more(more));
        bar.add(more);
        add(bar);

        JButton ok = new JButton("✓ Done");
        ok.setFocusable(false);
        ok.setToolTipText("Finish the text (Esc)");
        ok.addActionListener(e -> done.run());
        JPanel end = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 2));
        end.add(ok);
        add(end, BorderLayout.EAST);
    }

    /** The symbol button, to open the palette under it. */
    final JButton symbol;

    private static int script(TextEditor e) {
        Integer k = e.getSelectionStart() == e.getSelectionEnd() ? (Integer) e.input().script() : e.common(Rich.Mark::script);
        return k == null ? 0 : k;
    }

    static double points(String s) {
        try {
            double v = Double.parseDouble(s.toLowerCase(Locale.ROOT).replace("pt", "").trim().replace(',', '.'));
            return v >= 1 && v <= 400 ? v : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ---- building ------------------------------------------------------------------------------

    private static void fix(JComponent c, int w) {
        Dimension d = new Dimension(w, 26);
        c.setPreferredSize(d);
        c.setMaximumSize(d);
        c.setMinimumSize(d);
    }

    private static void style(AbstractButton b, String tip) {
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.setMargin(new Insets(2, 2, 2, 2));
    }

    /** Runs an action on the edited text and returns to typing. */
    private void run(Consumer<TextEditor> r) {
        if (editor == null) return;
        r.accept(editor);
        editor.requestFocusInWindow();
    }

    private JButton button(String icon, String tip, Consumer<TextEditor> r) {
        JButton b = new JButton(Icons.get(icon));
        style(b, tip);
        b.addActionListener(e -> run(r));
        bar.add(b);
        return b;
    }

    private void toggle(String icon, String tip, Consumer<TextEditor> r, Function<TextEditor, Boolean> on) {
        JToggleButton b = new JToggleButton(Icons.get(icon));
        style(b, tip);
        b.addActionListener(e -> {
            run(r);
            refresh();
        });
        toggles.put(b, on);
        bar.add(b);
    }

    /** After choosing from a list the user wants to go on typing. */
    private void back(JComboBox<?> b) {
        b.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) { }

            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) { }

            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                SwingUtilities.invokeLater(() -> {
                    if (editor != null) editor.requestFocusInWindow();
                });
            }
        });
    }

    /** Recently used fonts first, then everything there is. */
    private void fonts() {
        boolean before = showing;
        showing = true;
        List<String> l = new ArrayList<>();
        for (String s : Settings.PREFS.get("recentFonts", "").split("\t")) if (Arrays.asList(Properties.FONTS).contains(s)) l.add(s);
        recent = l.size();
        l.addAll(Arrays.asList(Properties.FONTS));
        font.setModel(new DefaultComboBoxModel<>(l.toArray(new String[0])));
        showing = before;
    }

    private int recent;

    private static void remember(String family) {
        List<String> l = new ArrayList<>(List.of(family));
        for (String s : Settings.PREFS.get("recentFonts", "").split("\t")) if (!s.isEmpty() && !l.contains(s) && l.size() < 5) l.add(s);
        Settings.PREFS.put("recentFonts", String.join("\t", l));
    }

    /** Font names written in their own font. */
    private final class Sample extends BasicComboBoxRenderer {
        private final Map<String, Font> cache = new HashMap<>();
        private final Font normal = UIManager.getFont("ComboBox.font");

        @Override
        public Component getListCellRendererComponent(JList list, Object v, int i, boolean sel, boolean focus) {
            super.getListCellRendererComponent(list, v, i, sel, focus);
            String s = v == null ? "" : v.toString();
            setText(s.isEmpty() ? " " : s);
            setFont(i < 0 ? normal : cache.computeIfAbsent(s, k -> {
                Font f = new Font(k, Font.PLAIN, normal.getSize() + 1);
                // Letters of symbol fonts are pictures, their names would be unreadable.
                return f.canDisplayUpTo(k) < 0 && !k.matches("(?i).*(dingbat|symbol|wingding|webding|emoji|icon|D050000L).*") ? f : normal;
            }));
            setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0, 0, i >= 0 && i == recent - 1 ? 1 : 0, 0, UIManager.getColor("Separator.foreground")),
                    BorderFactory.createEmptyBorder(2, 6, 2, 6)));
            return this;
        }
    }

    // ---- popups --------------------------------------------------------------------------------

    private void colours(int[] palette) {
        JPopupMenu m = new JPopupMenu();
        JPanel grid = new JPanel(new GridLayout(0, 8, 3, 3));
        grid.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
        for (int c : palette) {
            JComponent s = new JComponent() {
                @Override
                protected void paintComponent(Graphics g) {
                    g.setColor(new Color(c));
                    g.fillRect(0, 0, getWidth(), getHeight());
                    g.setColor(Color.GRAY);
                    g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
                }
            };
            s.setPreferredSize(new Dimension(20, 20));
            s.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    m.setVisible(false);
                    run(x -> x.format(k -> k.color(new Color(c))));
                }
            });
            grid.add(s);
        }
        m.add("Default Colour").addActionListener(e -> run(x -> x.format(k -> k.color(null))));
        m.add(grid);
        m.add("More…").addActionListener(e -> {
            Color c = JColorChooser.showDialog(this, "Text Colour", shown == null ? Color.BLACK : shown);
            run(x -> {
                if (c != null) x.format(k -> k.color(c));
            });
        });
        m.show(colour, 0, colour.getHeight());
    }

    private void spacing(JButton b) {
        JPopupMenu m = new JPopupMenu();
        for (int k : SPACINGS) {
            JRadioButtonMenuItem i = new JRadioButtonMenuItem(String.format(Locale.ROOT, "%.1f", k / 100.0), Math.round(editor.spacing() * 100) == k);
            i.addActionListener(e -> run(x -> x.spacing(k / 100.0)));
            m.add(i);
        }
        m.show(b, 0, b.getHeight());
    }

    private void more(JButton b) {
        JPopupMenu m = new JPopupMenu();
        JCheckBoxMenuItem s = new JCheckBoxMenuItem("Set Indices While Typing (H2O, SO4^2-, 13C NMR)", Settings.smartText);
        s.addActionListener(e -> {
            Settings.smartText = s.isSelected();
            Settings.save();
        });
        m.add(s);
        m.add("Use This Look for New Texts").addActionListener(e -> run(x -> {
            Rich.Mark k = x.input();
            Fig f = Fig.base;
            f.family = k.family();
            f.fontSize = k.size();
            f.bold = k.bold();
            f.italic = k.italic();
            f.underline = k.underline();
            f.strike = k.strike();
            f.stroke = k.color();
            f.align = x.align();
            f.spacing = x.spacing();
            Fig.saveBase();
        }));
        m.show(b, 0, b.getHeight());
    }

    // ---- state ---------------------------------------------------------------------------------

    void edit(TextEditor e) {
        if (editor != null && e == null) {
            Rich.Mark m = editor.input();
            if (!m.family().equals(Font.SANS_SERIF)) remember(m.family());
        }
        editor = e;
        if (e == null) return;
        fonts();
        refresh();
    }

    void refresh() {
        if (editor == null) return;
        showing = true;
        font.setSelectedItem(editor.common(Rich.Mark::family));
        if (editor.common(Rich.Mark::family) == null) font.setSelectedIndex(-1);
        Double s = editor.common(Rich.Mark::size);
        size.setSelectedItem(s == null ? "" : String.format(Locale.ROOT, "%.1f", s / PT).replace(".0", ""));
        toggles.forEach((b, on) -> b.setSelected(on.apply(editor)));
        shown = editor.common(Rich.Mark::color);
        colour.repaint();
        undo.setEnabled(editor.canUndo());
        redo.setEnabled(editor.canRedo());
        showing = false;
    }

    /** Letter A over a stripe of the current colour. */
    private final class Letter implements Icon {
        private final Icon a = Icons.withOptions(Icons.get("colour"));

        public int getIconWidth() {
            return a.getIconWidth();
        }

        public int getIconHeight() {
            return a.getIconHeight();
        }

        public void paintIcon(Component c, Graphics g, int x, int y) {
            a.paintIcon(c, g, x, y);
            g.setColor(shown == null ? UIManager.getColor("Label.foreground") : shown);
            g.fillRect(x + 4, y + 18, 14, 4);
        }
    }
}
