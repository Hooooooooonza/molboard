package molboard;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

/** Finds a drawn compound in public databases and shows what is known about it, or finds compounds by name. */
final class CompoundWindow extends JDialog {
    private final MainWindow main;
    private final JTextField question = new JTextField(26);
    private final JButton go = new JButton("Search");
    private final CardLayout cards = new CardLayout();
    private final JPanel body = new JPanel(cards), foot = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
    private final JLabel busy = new JLabel("", SwingConstants.CENTER), note = new JLabel(" ");
    private final JTextArea message = new JTextArea();
    private final DefaultListModel<Compound.Hit> hits = new DefaultListModel<>();
    private final JList<Compound.Hit> list = new JList<>(hits);
    private final Map<Compound.Hit, Icon> pictures = new HashMap<>();
    private final Map<String, Compound> known = new LinkedHashMap<>();
    private final JPanel page = new JPanel(new BorderLayout());
    private final Set<String> open = new HashSet<>();
    /** Where the compound was drawn, to put its name there; null when it was found by name. */
    private Page from;
    private Rectangle2D bounds;
    private String drawnKey = "";
    private Compound shown;
    private String card = "text";
    /** Only the answer to the last question counts. */
    private int job;
    Compound.Web web = Compound.INTERNET;

    CompoundWindow(MainWindow main) {
        super(main, "Compound Databases");
        this.main = main;
        question.putClientProperty("JTextField.placeholderText", "Name, trade name or CAS number");
        question.addActionListener(e -> search(question.getText()));
        go.addActionListener(e -> search(question.getText()));
        JButton drawn = new JButton("Drawn Structure");
        drawn.setToolTipText("Finds the selected molecule, or the one on the page");
        drawn.addActionListener(e -> main.lookUp());
        JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 8));
        top.add(question);
        top.add(go);
        top.add(drawn);
        add(top, BorderLayout.NORTH);

        message.setEditable(false);
        message.setLineWrap(true);
        message.setWrapStyleWord(true);
        message.setOpaque(false);
        message.setBorder(BorderFactory.createEmptyBorder(24, 28, 24, 28));
        list.setCellRenderer(new Row());
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e -> buttons());
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && list.getSelectedValue() != null) load(list.getSelectedValue());
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "open");
        list.getActionMap().put("open", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                if (list.getSelectedValue() != null) load(list.getSelectedValue());
            }
        });
        body.add(message, "text");
        body.add(busy, "busy");
        body.add(new JScrollPane(list), "list");
        body.add(page, "page");
        add(body);
        JPanel south = new JPanel(new BorderLayout());
        south.setBorder(BorderFactory.createEmptyBorder(6, 10, 8, 6));
        note.setEnabled(false);
        note.setBorder(BorderFactory.createEmptyBorder(0, 0, 4, 0));
        south.add(note, BorderLayout.NORTH);
        south.add(foot, BorderLayout.EAST);
        add(south, BorderLayout.SOUTH);
        Dialogs.closeOnEscape(this);
        setSize(860, 660);
        setLocationRelativeTo(main);
        say("Type a name and press Enter: a systematic or common one, a trade name or a CAS number. Many names in other languages work too.\n\n"
                + "To learn about a drawn compound, select it and press Drawn Structure.\n\nQuestions are answered by PubChem and ChEBI over the internet. "
                + "For a drawn structure only its InChIKey, a fingerprint of the structure, is sent.");
    }

    void ask() {
        setVisible(true);
        question.requestFocusInWindow();
        question.selectAll();
    }

    private void to(String name) {
        card = name;
        cards.show(body, name);
        buttons();
    }

    private void say(String s) {
        shown = null;
        message.setText(s);
        to("text");
    }

    // ---- questions -----------------------------------------------------------------------------

    private interface Work<T> {
        T run() throws Exception;
    }

    /** Runs a question behind the window. */
    private <T> void work(String what, Work<T> w, Consumer<T> done) {
        int mine = ++job;
        busy.setText(what);
        to("busy");
        new SwingWorker<T, Void>() {
            @Override
            protected T doInBackground() throws Exception {
                return w.run();
            }

            @Override
            protected void done() {
                if (mine != job) return;
                try {
                    done.accept(get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (ExecutionException e) {
                    String m = e.getCause().getMessage();
                    say(m == null || m.isBlank() ? e.getCause().toString() : m);
                }
            }
        }.execute();
    }

    void search(String name) {
        String q = name.strip();
        if (q.isEmpty()) return;
        question.setText(q);
        from = null;
        drawnKey = "";
        work("Searching for " + q + "…", () -> pictured(Compound.named(web, q)), l -> {
            if (l.isEmpty()) say("Nothing like \"" + q + "\" was found. Try the English name or the CAS number.");
            else results(l);
        });
    }

    private record Found(List<Compound.Hit> hits, String key, Rectangle2D bounds, boolean sure) {}

    /** Finds molecules of a page copy; when they are not known together, for example in a reaction, each one is looked for. */
    void find(Page source, Page p, List<List<Atom>> molecules) {
        from = null;
        question.setText("");
        work("Looking for the structure…", () -> {
            List<Atom> all = molecules.stream().flatMap(List::stream).toList();
            String key = key(p, all);
            List<Compound.Hit> l = molecules.size() > 6 ? List.of() : Compound.exact(web, key);
            // Ions make one salt; PubChem also has mixtures, but neutral molecules side by side are mostly a reaction.
            boolean salt = molecules.stream().anyMatch(m -> m.stream().mapToInt(Elements::charge).sum() != 0);
            if (!l.isEmpty() && salt || molecules.size() == 1) return new Found(pictured(l), key, bounds(all), true);
            Map<String, Compound.Hit> each = new LinkedHashMap<>();
            for (List<Atom> m : molecules.subList(0, Math.min(12, molecules.size()))) {
                String k = key(p, m);
                if (!each.containsKey(k)) Compound.exact(web, k).stream().findFirst().ifPresent(h -> each.put(k, h));
            }
            if (!l.isEmpty()) each.putIfAbsent(key, l.get(0));
            return new Found(pictured(List.copyOf(each.values())), "", null, false);
        }, f -> {
            drawnKey = f.key;
            if (f.sure && !f.hits.isEmpty()) {
                from = source;
                bounds = f.bounds;
                hits.clear();
                load(f.hits.get(0));
            } else if (!f.hits.isEmpty()) {
                results(f.hits);
                note.setText(f.hits.size() == 1 ? "Only this one was found" : "Compounds on the page");
            }
            else if (f.sure) forms("Exactly this structure is not in PubChem or ChEBI.");
            else say("None of the molecules was found in PubChem or ChEBI.");
        });
    }

    private static String key(Page p, List<Atom> atoms) throws Exception {
        return Chem.inchi(Chem.toCdk(Chem.isolate(p, atoms))).getInchiKey();
    }

    private static Rectangle2D bounds(List<Atom> l) {
        double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
        for (Atom a : l) {
            x0 = Math.min(x0, a.x);
            y0 = Math.min(y0, a.y);
            x1 = Math.max(x1, a.x);
            y1 = Math.max(y1, a.y);
        }
        return new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0);
    }

    /** Other stereoisomers, isotopes and charges of the compound. */
    private void forms(String why) {
        String key = shown != null ? shown.hit.key() : drawnKey;
        work("Looking for other forms…", () -> pictured(Compound.forms(web, key)), l -> {
            if (l.isEmpty()) say((why.isEmpty() ? "" : why + "\n\n") + "No compound with the same atoms and bonds was found.");
            else {
                results(l);
                note.setText(why.isEmpty() ? "The same atoms and bonds with other stereochemistry, isotopes or charge" : why + " These differ in stereochemistry, isotopes or charge.");
            }
        });
    }

    private void results(List<Compound.Hit> l) {
        hits.clear();
        l.forEach(hits::addElement);
        list.setSelectedIndex(0);
        list.ensureIndexIsVisible(0);
        shown = null;
        to("list");
        note.setText(l.size() == 1 ? "1 compound" : l.size() + " compounds, the most likely first");
        list.requestFocusInWindow();
    }

    /** Draws the results; called behind the window. */
    private List<Compound.Hit> pictured(List<Compound.Hit> l) {
        Map<Compound.Hit, Icon> m = new HashMap<>();
        for (Compound.Hit h : l)
            try {
                if (h.smiles().length() < 400) m.put(h, Dialogs.thumbnail(Chem.fromSmiles(h.smiles()), 150, 96));
            } catch (Exception | LinkageError e) {
                // shown without a picture
            }
        SwingUtilities.invokeLater(() -> pictures.putAll(m));
        return l;
    }

    private void load(Compound.Hit h) {
        String id = h.cid() + h.key();
        Compound c = known.get(id);
        if (c != null) {
            job++;
            show(c);
            return;
        }
        work("Reading about " + h.title() + "…", () -> Compound.load(web, h), x -> {
            // An incomplete answer is asked for again next time.
            if (x.missing.isEmpty()) known.put(id, x);
            if (known.size() > 30) known.remove(known.keySet().iterator().next());
            show(x);
        });
    }

    // ---- results -------------------------------------------------------------------------------

    private final class Row extends JPanel implements ListCellRenderer<Compound.Hit> {
        private final JLabel picture = new JLabel(), text = new JLabel();

        Row() {
            super(new BorderLayout(12, 0));
            setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
            picture.setPreferredSize(new Dimension(150, 96));
            add(picture, BorderLayout.WEST);
            add(text);
        }

        @Override
        public Component getListCellRendererComponent(JList<? extends Compound.Hit> l, Compound.Hit h, int i, boolean sel, boolean focus) {
            setBackground(sel ? l.getSelectionBackground() : l.getBackground());
            text.setForeground(sel ? l.getSelectionForeground() : l.getForeground());
            picture.setIcon(pictures.get(h));
            String name = h.iupac().equalsIgnoreCase(h.title()) ? "" : cut(h.iupac(), 90);
            text.setText("<html><b>" + escape(cut(h.title(), 70)) + "</b>" + (h.found().isEmpty() ? "" : " &nbsp;(" + escape(cut(h.found(), 60)) + ")") + (name.isEmpty() ? "" : "<br>" + escape(name))
                    + "<br>" + formula(h.formula()) + (h.mass().isEmpty() ? "" : " &nbsp; " + escape(h.mass()) + " g/mol") + "</html>");
            return this;
        }
    }

    private Compound.Hit chosen() {
        return card.equals("page") && shown != null ? shown.hit : card.equals("list") ? list.getSelectedValue() : null;
    }

    private void buttons() {
        foot.removeAll();
        note.setText(" ");
        Compound.Hit h = chosen();
        if (card.equals("page") && !hits.isEmpty()) button("‹ Results", "Back to the list", () -> {
            shown = null;
            to("list");
        });
        if (h != null) {
            if (card.equals("list")) button("Show Data", "Names, hazards, toxicity and properties", () -> load(h));
            if (!h.smiles().isEmpty()) {
                button("Copy SMILES", h.smiles().length() > 100 ? null : h.smiles(), () -> {
                    copy(h.smiles());
                    note.setText("SMILES copied, Ctrl+V puts the structure on the page");
                });
                button("Put on Page", "The structure hangs on the cursor until you click", () -> put(h));
            }
        }
        if (card.equals("page") && shown != null) {
            if (!shown.hit.key().isEmpty()) button("Other Forms…", "Other stereoisomers, isotopes and charges", () -> forms(""));
            if (shown.pubchemPage() != null) button("PubChem", "Opens the page in the browser", () -> main.browse(shown.pubchemPage()));
            if (shown.chebiPage() != null) button("ChEBI", "Opens the page in the browser", () -> main.browse(shown.chebiPage()));
        }
        foot.revalidate();
        foot.repaint();
    }

    private void button(String name, String tip, Runnable r) {
        JButton b = new JButton(name);
        b.setToolTipText(tip);
        b.addActionListener(e -> r.run());
        foot.add(b);
    }

    private void copy(String s) {
        getToolkit().getSystemClipboard().setContents(new StringSelection(s), null);
    }

    private void put(Compound.Hit h) {
        try {
            main.hang(Chem.fromSmiles(h.smiles()));
        } catch (Exception e) {
            Dialogs.error(this, e);
        }
    }

    // ---- one compound --------------------------------------------------------------------------

    private void show(Compound c) {
        shown = c;
        open.clear();
        page.removeAll();
        page.add(head(c), BorderLayout.NORTH);
        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Names (" + c.names.size() + ")", names(c));
        for (Compound.Part p : Compound.Part.values()) if (!html(c, p).isEmpty()) tabs.addTab(p.title, text(c, p));
        page.add(tabs);
        page.revalidate();
        to("page");
        note.setText(c.missing.isEmpty() ? "Collected by PubChem and ChEBI. Check the safety data sheet too."
                : String.join(" and ", c.missing) + " did not answer, try it again later");
    }

    private JComponent head(Compound c) {
        JPanel p = new JPanel(new BorderLayout(14, 0));
        p.setBorder(BorderFactory.createEmptyBorder(2, 10, 8, 10));
        Icon i = pictures.get(c.hit);
        if (i != null) p.add(new JLabel(i), BorderLayout.WEST);
        List<String> common = c.names.stream().skip(1).filter(n -> !Compound.code(n) && !n.equalsIgnoreCase(c.hit.iupac())).limit(6).toList();
        String grey = colour("Label.disabledForeground");
        JEditorPane t = pane("<div style='font-size:150%'><b>" + escape(cut(c.hit.title(), 80)) + "</b></div>"
                + (c.hit.iupac().isEmpty() || c.hit.iupac().equalsIgnoreCase(c.hit.title()) ? "" : "<div>" + escape(cut(c.hit.iupac(), 160)) + "</div>")
                + "<div>" + formula(c.hit.formula()) + (c.hit.mass().isEmpty() ? "" : " &nbsp; " + escape(c.hit.mass()) + " g/mol")
                + (c.cas.isEmpty() ? "" : " &nbsp; CAS " + escape(c.cas.get(0))) + "</div>"
                + (common.isEmpty() ? "" : "<div style='color:" + grey + "'>Also " + escape(cut(String.join(", ", common), 200)) + "</div>"));
        p.add(t);
        if (!c.symbols.isEmpty() || !c.signal.isEmpty()) {
            JPanel s = new JPanel(new BorderLayout(0, 2)), row = new JPanel(new FlowLayout(FlowLayout.CENTER, 2, 0));
            c.symbols.forEach((code, meaning) -> {
                JLabel l = new JLabel(new Hazard(code));
                l.setToolTipText(meaning.isEmpty() ? code : meaning + " (" + code + ")");
                row.add(l);
            });
            s.add(row);
            JLabel w = new JLabel(c.signal, SwingConstants.CENTER);
            w.setFont(w.getFont().deriveFont(Font.BOLD));
            s.add(w, BorderLayout.SOUTH);
            JPanel holder = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
            holder.add(s);
            p.add(holder, BorderLayout.EAST);
        }
        return p;
    }

    private JComponent names(Compound c) {
        DefaultListModel<String> m = new DefaultListModel<>();
        JList<String> l = new JList<>(m);
        // Names of thousands of characters would make the list endless.
        l.setCellRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> x, Object v, int i, boolean sel, boolean focus) {
                return super.getListCellRendererComponent(x, cut(((String) v).startsWith("<html") ? " " + v : (String) v, 200), i, sel, focus);
            }
        });
        JTextField filter = new JTextField(18);
        filter.putClientProperty("JTextField.placeholderText", "Filter");
        JCheckBox codes = new JCheckBox("Catalogue numbers too");
        Runnable fill = () -> {
            String f = Compound.flat(filter.getText().strip()).toLowerCase(Locale.ROOT);
            List<String> now = new ArrayList<>();
            for (String n : c.names) if ((codes.isSelected() || !Compound.code(n)) && Compound.flat(n).toLowerCase(Locale.ROOT).contains(f)) now.add(n);
            m.clear();
            m.addAll(now);
        };
        fill.run();
        filter.getDocument().addDocumentListener(new Simple.OnChange(fill));
        codes.addActionListener(e -> fill.run());
        JButton copy = new JButton("Copy"), insert = new JButton("Insert below Structure");
        copy.addActionListener(e -> {
            if (!l.isSelectionEmpty()) copy(String.join("\n", l.getSelectedValuesList()));
        });
        insert.addActionListener(e -> {
            if (l.isSelectionEmpty()) return;
            if (main.canvas.page() != from) note.setText("The compound was drawn on another page");
            else main.label(Map.of(bounds, l.getSelectedValue()));
        });
        Runnable enable = () -> {
            copy.setEnabled(!l.isSelectionEmpty());
            insert.setEnabled(!l.isSelectionEmpty() && from != null);
        };
        l.addListSelectionListener(e -> enable.run());
        enable.run();
        insert.setToolTipText(from == null ? "For compounds found by Drawn Structure" : null);
        JPanel p = new JPanel(new BorderLayout()), row = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 6));
        for (JComponent x : new JComponent[]{filter, codes, copy, insert}) row.add(x);
        p.add(row, BorderLayout.NORTH);
        p.add(new JScrollPane(l));
        return p;
    }

    private JComponent text(Compound c, Compound.Part p) {
        JEditorPane t = pane(html(c, p));
        t.setBorder(BorderFactory.createEmptyBorder(4, 12, 12, 12));
        JScrollPane s = new JScrollPane(t);
        s.getVerticalScrollBar().setUnitIncrement(20);
        t.addHyperlinkListener(e -> {
            if (e.getEventType() != HyperlinkEvent.EventType.ACTIVATED) return;
            String to = e.getDescription();
            if (to.startsWith("more:")) {
                open.add(p + to.substring(5));
                int y = s.getVerticalScrollBar().getValue();
                t.setText("<html><body>" + html(c, p) + "</body></html>");
                SwingUtilities.invokeLater(() -> s.getVerticalScrollBar().setValue(y));
            } else if (to.matches("https?://.*")) main.browse(to);
        });
        return s;
    }

    private static final int FEW = 3, LONG = 600;

    private String html(Compound c, Compound.Part p) {
        StringBuilder b = new StringBuilder();
        String grey = colour("Label.disabledForeground");
        if (p == Compound.Part.SAFETY && !c.hazards.isEmpty()) {
            b.append("<h3>").append(c.signal.isEmpty() ? "Hazard statements" : escape(c.signal)).append("</h3>");
            for (String h : c.hazards) b.append("<div>").append(escape(h.replaceAll("\\s*\\[(Danger|Warning)?\\s*", " [").replace(" []", ""))).append("</div>");
            if (c.hazards.stream().anyMatch(h -> h.contains("%"))) b.append("<div style='color:").append(grey).append("'>The percentage says how many of the companies that reported the substance gave this hazard.</div>");
        }
        List<Compound.Fact> facts = c.facts.get(p);
        for (int i = 0; i < facts.size(); i++) {
            Compound.Fact f = facts.get(i);
            boolean all = open.contains(p + "" + i), more = false;
            b.append("<h3>").append(escape(f.heading())).append("</h3>");
            for (int k = 0; k < f.entries().size() && (all || k < FEW); k++) {
                Compound.Entry e = f.entries().get(k);
                String t = all ? e.text() : cut(e.text(), LONG);
                more |= t.length() < e.text().length();
                b.append("<div style='margin-bottom:5'>").append(e.label().isEmpty() ? "" : "<b>" + escape(e.label()) + ":</b> ").append(escape(t).replace("\n", "<br>"));
                if (!e.source().isEmpty()) b.append(" <span style='color:").append(grey).append("'>– ")
                        .append(e.url().isEmpty() ? escape(e.source()) : "<a style='color:" + grey + "' href=\"" + escape(e.url()) + "\">" + escape(e.source()) + "</a>").append("</span>");
                b.append("</div>");
            }
            int rest = f.entries().size() - FEW;
            if (!all && (rest > 0 || more)) b.append("<div><a href=\"more:").append(i).append("\">").append(rest > 0 ? "Show " + rest + " more" : "Show all").append("</a></div>");
        }
        if (p == Compound.Part.ABOUT && !c.roles.isEmpty()) b.append("<h3>Roles</h3><div>").append(escape(String.join(", ", c.roles))).append(" <span style='color:").append(grey).append("'>– ChEBI</span></div>");
        return b.toString();
    }

    private static JEditorPane pane(String html) {
        JEditorPane t = new JEditorPane();
        t.setContentType("text/html");
        t.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        t.setFont(UIManager.getFont("Label.font"));
        t.setEditable(false);
        t.setOpaque(false);
        t.setText("<html><body>" + html + "</body></html>");
        t.setCaretPosition(0);
        return t;
    }

    private static String colour(String name) {
        Color c = UIManager.getColor(name);
        return String.format("#%06x", (c == null ? Color.GRAY : c).getRGB() & 0xFFFFFF);
    }

    private static String cut(String s, int n) {
        return s.length() <= n ? s : s.substring(0, n).stripTrailing() + "…";
    }

    static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    /** C9H8O4 with indices, the charge at the end raised. */
    private static String formula(String s) {
        String t = escape(s), charge = "";
        var m = java.util.regex.Pattern.compile("[+-]\\d*$").matcher(t);
        if (m.find()) {
            charge = "<sup>" + m.group().replaceAll("([+-])(\\d+)", "$2$1") + "</sup>";
            t = t.substring(0, m.start());
        }
        return t.replaceAll("(?<=[A-Za-z)])(\\d+)", "<sub>$1</sub>") + charge;
    }

    /** Hazard symbols of the GHS, drawn in code. */
    record Hazard(String code) implements Icon {
        public int getIconWidth() {
            return 46;
        }

        public int getIconHeight() {
            return 46;
        }

        private static Path2D shape(double... p) {
            Path2D s = new Path2D.Double();
            s.moveTo(p[0], p[1]);
            for (int i = 2; i < p.length; i += 2) s.lineTo(p[i], p[i + 1]);
            s.closePath();
            return s;
        }

        private static void flame(Graphics2D g, double x, double y, double k) {
            Path2D f = new Path2D.Double();
            f.moveTo(0, 9);
            f.curveTo(-9, 8, -8, 0, -4, -4);
            f.curveTo(-4, -1, -3, 0, -2, 0);
            f.curveTo(-3, -5, 0, -8, 2, -10);
            f.curveTo(1, -5, 8, -2, 7, 4);
            f.curveTo(6, 8, 3, 9, 0, 9);
            AffineTransform t = AffineTransform.getTranslateInstance(x, y);
            t.scale(k, k);
            g.fill(t.createTransformedShape(f));
        }

        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x + 23, y + 23);
            Path2D d = shape(0, -20, 20, 0, 0, 20, -20, 0);
            g.setColor(Color.WHITE);
            g.fill(d);
            g.setColor(new Color(0xD8232A));
            g.setStroke(new BasicStroke(2.6f));
            g.draw(d);
            g.setColor(Color.BLACK);
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            switch (code) {
                case "GHS01" -> {
                    g.fill(new Ellipse2D.Double(-4, -2, 8, 8));
                    for (int i = 0; i < 8; i++) {
                        double a = Math.PI * (1 + i / 7.0);
                        g.draw(new Line2D.Double(6 * Math.cos(a), 1 + 6 * Math.sin(a), 11 * Math.cos(a), 1 + 11 * Math.sin(a)));
                    }
                }
                case "GHS02" -> {
                    flame(g, 0, -2, 0.95);
                    g.fill(new Rectangle2D.Double(-6, 8, 12, 1.8));
                }
                case "GHS03" -> {
                    flame(g, 0, -5, 0.7);
                    g.setStroke(new BasicStroke(2.2f));
                    g.draw(new Ellipse2D.Double(-4.5, 1, 9, 9));
                    g.fill(new Rectangle2D.Double(-6, 11.5, 12, 1.6));
                }
                case "GHS04" -> {
                    g.rotate(Math.toRadians(-20));
                    g.fill(new RoundRectangle2D.Double(-9, -3, 16, 6.5, 6, 6));
                    g.fill(new Rectangle2D.Double(6, -1.2, 4.5, 2.8));
                }
                case "GHS05" -> {
                    // Two drops, a hand and a bar being eaten away.
                    for (int s = -1; s <= 1; s += 2) {
                        AffineTransform t = AffineTransform.getTranslateInstance(5.5 * s, -8);
                        t.rotate(Math.toRadians(25 * s));
                        g.fill(t.createTransformedShape(new Rectangle2D.Double(-1.6, -4, 3.2, 7)));
                        g.fill(new Ellipse2D.Double(5 * s - 1.1, -3.4, 2.2, 3));
                    }
                    g.fill(shape(-13, 2.5, -7, 2.5, -5, 4.2, -3, 2.5, -1.5, 2.5, -1.5, 6, -13 + 4, 6));
                    g.fill(shape(2, 4, 4, 2, 6, 4, 8, 2.4, 13, 2.4, 9, 7, 3, 7));
                }
                case "GHS06" -> {
                    g.setStroke(new BasicStroke(2.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Line2D.Double(-9, 4, 9, 10));
                    g.draw(new Line2D.Double(9, 4, -9, 10));
                    skull(g);
                }
                case "GHS08" -> {
                    g.fill(new Ellipse2D.Double(-3.2, -13, 6.4, 7));
                    g.fill(shape(-3, -6.5, 3, -6.5, 9, -2, 9, 9, -9, 9, -9, -2));
                    g.setColor(Color.WHITE);
                    Path2D star = new Path2D.Double();
                    for (int i = 0; i < 12; i++) {
                        double a = Math.PI * i / 6, k = i % 2 == 0 ? 6.4 : 2.2;
                        if (i == 0) star.moveTo(k, 1.5);
                        else star.lineTo(k * Math.cos(a), 1.5 + k * Math.sin(a));
                    }
                    star.closePath();
                    g.fill(star);
                }
                case "GHS09" -> {
                    // A bare tree and a fish.
                    g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.draw(new Line2D.Double(-4, 5, -4, -10));
                    g.draw(new Line2D.Double(-4, -3, -8, -7));
                    g.draw(new Line2D.Double(-4, -1, 0, -6));
                    g.draw(new Line2D.Double(-12, 5, 1, 5));
                    g.fill(new Ellipse2D.Double(0, 1, 10, 5.4));
                    g.fill(shape(9, 3.7, 13, 1, 13, 6.4));
                    g.setColor(Color.WHITE);
                    g.fill(new Ellipse2D.Double(2, 2.6, 1.5, 1.5));
                }
                default -> {
                    g.fill(shape(-2.6, -12, 2.6, -12, 1.4, 4, -1.4, 4));
                    g.fill(new Ellipse2D.Double(-2.2, 6.4, 4.4, 4.4));
                }
            }
            g.dispose();
        }

        private static void skull(Graphics2D g) {
            g.fill(new Ellipse2D.Double(-6.5, -13, 13, 12));
            g.fill(new Rectangle2D.Double(-3.5, -3, 7, 5.5));
            g.setColor(Color.WHITE);
            g.fill(new Ellipse2D.Double(-4.4, -8.4, 3.4, 3.6));
            g.fill(new Ellipse2D.Double(1, -8.4, 3.4, 3.6));
            g.fill(shape(0, -5, 1.1, -2.8, -1.1, -2.8));
            g.setStroke(new BasicStroke(0.8f));
            for (double k = -1.6; k < 2; k += 1.6) g.draw(new Line2D.Double(k, 0, k, 2.4));
        }
    }
}
