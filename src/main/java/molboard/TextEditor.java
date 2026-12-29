package molboard;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.event.*;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** Editing of a text right on the page. It is drawn by the same code as the page, so what is typed already looks like the result. */
final class TextEditor extends JTextPane {
    /** Free space around the text, pixels. */
    static final int EDGE = 5;
    /** Style of a character in the Swing document, a {@link Rich.Mark}. */
    private static final Object MARK = new Object() {
        @Override
        public String toString() {
            return "mark";
        }
    };

    /** The figure as it will be; its text is stored only by {@link #result()}. */
    private final Fig draft;
    /** The object the text belongs to and its place there; null for a text of its own. */
    private final Fig owner;
    final Slot slot;
    /** Colour put under a tilted text, which is edited straight and would run over its object. */
    private final Color ground;
    private Slot.Place place;
    private final Rich original;
    private final double zoom;
    private final Color ink;
    /** Called when the text needs another size, and when the toolbar should show something else. */
    Runnable resized = () -> { }, changed = () -> { }, finish = () -> { };
    /** Goes to the next text of the same object: so many places on, or rows down. */
    java.util.function.BiConsumer<Integer, Integer> move = (on, down) -> { };
    /** Part of a pixel by which the text is off the corner of this component. */
    double offX, offY;

    private Rich.Mark input;
    /** The index for the next letter was asked for with a button or a key. */
    private boolean chosen;
    private Rich.Layout layout;
    /** Loading does not count as editing; typed says that the last word was just written; typing that it is being written. */
    private boolean loading, typed, typing;

    private record State(Rich text, int dot, int mark, int align, double spacing, Rich.Mark input) {}

    private final Deque<State> undo = new ArrayDeque<>(), redo = new ArrayDeque<>();
    private String lastKind = "";
    private int lastDot = -1;

    TextEditor(Fig f, Slot slot, double zoom, Color ink, Color paper) {
        this.slot = slot;
        owner = slot == null ? null : f;
        draft = slot == null ? f.copy() : slot.figure(f);
        original = Rich.of(draft);
        ground = slot == null || Math.abs(slot.place(f, slot.layout(f, slot.rich(f)), null).angle()) < 0.02 ? null : paper;
        this.zoom = zoom;
        this.ink = ink;
        input = Rich.Mark.of(draft);
        setOpaque(false);
        setMargin(new Insets(0, 0, 0, 0));
        setBorder(BorderFactory.createEmptyBorder(EDGE, EDGE, EDGE, EDGE));
        setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        DefaultCaret c = new Bar();
        c.setBlinkRate(500);
        c.setUpdatePolicy(DefaultCaret.ALWAYS_UPDATE);
        setCaret(c);
        load(original);
        ((AbstractDocument) getDocument()).setDocumentFilter(new Filter());
        setTransferHandler(new Clipboard());
        keys();
        addCaretListener(e -> {
            if (loading) return;
            if (!typing && getCaretPosition() != lastDot) {
                lastKind = "";
                typed = false;
            }
            boolean keep = typing && chosen;
            pickInput();
            chosen = keep;
            changed.run();
        });
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (e.isPopupTrigger()) menu(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                if (e.isPopupTrigger()) menu(e);
            }
        });
    }

    // ---- content -------------------------------------------------------------------------------

    private StyledDocument doc() {
        return getStyledDocument();
    }

    private String all() {
        try {
            return getDocument().getText(0, getDocument().getLength());
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
    }

    Rich rich() {
        String s = all();
        Rich.Mark[] m = new Rich.Mark[s.length()];
        for (int i = 0; i < m.length; ) {
            Element e = doc().getCharacterElement(i);
            Rich.Mark k = e.getAttributes().getAttribute(MARK) instanceof Rich.Mark x ? x : input;
            for (int end = Math.min(m.length, e.getEndOffset()); i < end; i++) m[i] = k;
        }
        return new Rich(s, m);
    }

    private static AttributeSet attributes(Rich.Mark m) {
        SimpleAttributeSet a = new SimpleAttributeSet();
        a.addAttribute(MARK, m);
        return a;
    }

    private void insert(int at, Rich r) throws BadLocationException {
        int i = 0;
        for (Rich.Span s : r.spans()) {
            doc().insertString(at + i, r.text.substring(i, i + s.length()), attributes(s.mark()));
            i += s.length();
        }
    }

    private void load(Rich r) {
        boolean before = loading;
        loading = true;
        try {
            doc().remove(0, getDocument().getLength());
            insert(0, r);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        } finally {
            loading = before;
        }
        invalidateText();
    }

    /** Replaces a part of the text by a formatted one and puts the caret behind it. */
    void replace(int from, int to, Rich r) {
        remember("replace");
        boolean before = loading;
        loading = true;
        try {
            doc().remove(from, to - from);
            insert(from, r);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        } finally {
            loading = before;
        }
        setCaretPosition(from + r.text.length());
        pickInput();
        invalidateText();
        changed.run();
    }

    boolean unchanged() {
        return rich().equals(original);
    }

    private boolean cell() {
        return slot != null && slot.part() == Slot.Part.CELL;
    }

    /** The object with the text as it is now. */
    private Fig live() {
        Fig f = owner.copy();
        slot.store(f, rich(), draft.align, draft.spacing);
        if (f.kind == Fig.Kind.TABLE) Painter.fitText(f);
        return f;
    }

    /** Puts the edited text back to its object. */
    void store(Fig f) {
        slot.store(f, rich(), draft.align, draft.spacing);
        if (f.kind == Fig.Kind.TABLE) Painter.fitText(f);
    }

    /** The edited figure. */
    Fig result() {
        if (typed) smart();
        Rich r = rich();
        r.into(draft);
        if (r.text.isEmpty()) setBase(input);
        return draft;
    }

    private void setBase(Rich.Mark m) {
        draft.family = m.family();
        draft.fontSize = m.size();
        draft.bold = m.bold();
        draft.italic = m.italic();
        draft.underline = m.underline();
        draft.strike = m.strike();
        draft.stroke = m.color();
    }

    @Override
    public void setText(String s) {
        if (draft == null) return;
        selectAll();
        replaceSelection(s);
    }

    // ---- typing --------------------------------------------------------------------------------

    /** Typed letters, Enter and inserted symbols come here. */
    @Override
    public void replaceSelection(String s) {
        if (draft == null || s == null || s.isEmpty() && getSelectionStart() == getSelectionEnd()) return;
        boolean space = s.equals(" ") || s.equals("\n") || s.equals("\t");
        // An index ends with the word, and one that nobody asked for with the first letter.
        if (input.script() != 0 && (space || !chosen && s.length() == 1 && !Character.isDigit(s.charAt(0)) && (input.script() == 1 || "+-−".indexOf(s.charAt(0)) < 0))) input = input.script(0);
        if (space) chosen = false;
        if (getSelectionStart() != getSelectionEnd() || space || s.length() != 1) lastKind = "";
        getInputAttributes().addAttribute(MARK, input);
        typing = true;
        super.replaceSelection(s);
        typing = false;
        int steps = undo.size();
        if (space) {
            if (typed) smart();
        } else {
            typed = !s.isEmpty();
            if (s.endsWith("}")) closeBrace();
            else if (s.length() == 1 && Character.isDigit(s.charAt(0))) lower();
        }
        lastDot = getCaretPosition();
        // Setting the indices is a step of its own.
        lastKind = undo.size() == steps ? "type" : "";
    }

    /** At an arrow a number goes down as soon as it is typed behind a letter or a bracket. */
    private void lower() {
        int at = getCaretPosition() - 1;
        if (slot == null || !Slot.arrow(owner) || !Settings.smartText || chosen || at < 1 || input.script() != 0) return;
        String s = all();
        char p = s.charAt(at - 1);
        if (!Character.isLetter(p) && p != ')' && p != ']') return;
        // pH7 and step2 are not formulas.
        if (s.substring(0, at).matches("(?s)(.*[^\\p{L}])?(pH|pD|\\p{L}?\\p{Ll}{3,})")) return;
        remember("smart");
        doc().setCharacterAttributes(at, 1, attributes(rich().marks[at].script(1)), true);
        pickInput();
        invalidateText();
        changed.run();
    }

    /** H_{2} and x^{2} turn into indices as soon as the bracket is closed. */
    private void closeBrace() {
        int dot = getCaretPosition();
        String s = all().substring(0, dot);
        int b = Math.max(s.lastIndexOf("_{"), s.lastIndexOf("^{"));
        if (b < 0 || s.indexOf('\n', b) >= 0 || s.indexOf('}', b) != dot - 1) return;
        Rich r = rich().part(b + 2, dot - 1).map(m -> m.script(s.charAt(b) == '_' ? 1 : -1));
        Rich.Mark next = input.script(0);
        replace(b, dot, r);
        input = next;
        changed.run();
    }

    /** Sets the indices of the word before the caret. It is a separate step, so that Undo takes back just this. */
    private void smart() {
        typed = false;
        if (!Settings.smartText) return;
        int dot = getCaretPosition();
        String s = all();
        int end = dot;
        while (end > 0 && Character.isWhitespace(s.charAt(end - 1))) end--;
        if (dot - end > 1) return;
        Smart.Fix f = Smart.fix(s.substring(s.lastIndexOf('\n', end - 1) + 1, end));
        if (f == null) return;
        int line = s.lastIndexOf('\n', end - 1) + 1;
        apply(line, f, dot);
    }

    private boolean apply(int line, Smart.Fix f, int dot) {
        int a = line + f.start(), b = line + f.end();
        Rich old = rich().part(a, b);
        // Indices set by hand have the last word.
        for (int i = 0; i < old.marks.length; i++)
            if (old.marks[i].script() != 0 && !(slot != null && old.marks[i].script() == 1 && Character.isDigit(old.text.charAt(i)))) return false;
        if (old.marks.length == 0) return false;
        Rich.Mark[] k = new Rich.Mark[f.text().length()];
        for (int i = 0; i < k.length; i++) k[i] = old.marks[Math.min(i, old.marks.length - 1)].script(f.script()[i]);
        Rich.Mark next = input;
        replace(a, b, new Rich(f.text(), k));
        setCaretPosition(Math.min(dot + k.length - (b - a), getDocument().getLength()));
        if (dot > b) input = next;
        return true;
    }

    // ---- looks ---------------------------------------------------------------------------------

    /** Style for the next typed character. */
    private void pickInput() {
        chosen = false;
        Rich r = rich();
        int a = getSelectionStart(), n = r.text.length();
        if (n == 0) return;
        if (a < getSelectionEnd()) input = r.marks[a];
        else if (a > 0 && r.text.charAt(a - 1) != '\n') input = r.marks[a - 1];
        else if (a < n && r.text.charAt(a) != '\n') input = r.marks[a];
        else if (a > 0) input = r.marks[a - 1].script(0);
    }

    /** What a style button works on: the selection, or the word around the caret; empty when only new text is meant. */
    private int[] range() {
        int a = getSelectionStart(), b = getSelectionEnd();
        String s = all();
        if (a == b && a > 0 && a < s.length() && Character.isLetterOrDigit(s.charAt(a - 1)) && Character.isLetterOrDigit(s.charAt(a))) {
            while (a > 0 && !Character.isWhitespace(s.charAt(a - 1))) a--;
            while (b < s.length() && !Character.isWhitespace(s.charAt(b))) b++;
        }
        return new int[]{a, b};
    }

    void format(UnaryOperator<Rich.Mark> op) {
        int[] q = range();
        if (q[0] == q[1]) {
            input = op.apply(input);
            if (getDocument().getLength() == 0) invalidateText();
            lastKind = "";
        } else {
            remember("format");
            Rich r = rich();
            for (int i = q[0], j; i < q[1]; i = j) {
                j = i + 1;
                while (j < q[1] && r.marks[j].equals(r.marks[i])) j++;
                doc().setCharacterAttributes(i, j - i, attributes(op.apply(r.marks[i])), true);
            }
            pickInput();
            invalidateText();
        }
        typed = false;
        changed.run();
    }

    /** Value shared by everything a style button would change; null when it differs. */
    <T> T common(Function<Rich.Mark, T> what) {
        int[] q = range();
        if (q[0] == q[1]) return what.apply(input);
        Rich r = rich();
        T v = what.apply(r.marks[q[0]]);
        for (int i = q[0]; i < q[1]; i++) if (!Objects.equals(what.apply(r.marks[i]), v)) return null;
        return v;
    }

    Rich.Mark input() {
        return input;
    }

    void bold() {
        boolean v = !Boolean.TRUE.equals(common(Rich.Mark::bold));
        format(m -> m.bold(v));
    }

    void italic() {
        boolean v = !Boolean.TRUE.equals(common(Rich.Mark::italic));
        format(m -> m.italic(v));
    }

    void underline() {
        boolean v = !Boolean.TRUE.equals(common(Rich.Mark::underline));
        format(m -> m.underline(v));
    }

    void strike() {
        boolean v = !Boolean.TRUE.equals(common(Rich.Mark::strike));
        format(m -> m.strike(v));
    }

    /** Lower (1) or upper (-1) index; the second time back to normal. */
    void script(int k) {
        // Inside a word only what is selected can be meant, or what comes next.
        int v = Objects.equals(getSelectionStart() == getSelectionEnd() ? (Integer) input.script() : common(Rich.Mark::script), k) ? 0 : k;
        if (getSelectionStart() < getSelectionEnd()) format(m -> m.script(v));
        else {
            input = input.script(v);
            chosen = v != 0;
            typed = false;
            lastKind = "";
            repaint();
            changed.run();
        }
    }

    /** Back to the look of new texts. */
    void clear() {
        Rich.Mark m = Rich.Mark.of(Fig.base);
        format(x -> m);
    }

    /** Sets the indices in the selection, or in the word at the caret, as in a formula; the second time removes them. */
    void formula() {
        int a = getSelectionStart(), b = getSelectionEnd();
        String s = all();
        if (a == b) {
            while (a > 0 && !Character.isWhitespace(s.charAt(a - 1))) a--;
            while (b < s.length() && !Character.isWhitespace(s.charAt(b))) b++;
        }
        if (a == b) return;
        Rich r = rich().part(a, b);
        Rich out;
        if (Arrays.stream(r.marks).anyMatch(m -> m.script() != 0)) out = r.map(m -> m.script(0));
        else {
            StringBuilder t = new StringBuilder();
            java.util.List<Rich.Mark> k = new ArrayList<>();
            for (int i = 0, j; i < r.text.length(); i = j) {
                j = i + 1;
                boolean space = Character.isWhitespace(r.text.charAt(i));
                while (!space && j < r.text.length() && !Character.isWhitespace(r.text.charAt(j))) j++;
                Smart.Fix f = space ? new Smart.Fix(0, 1, r.text.substring(i, j), new int[1]) : Smart.force(r.text.substring(i, j));
                for (int c = 0; c < f.text().length(); c++) k.add(r.marks[Math.min(i + c, j - 1)].script(f.script()[c]));
                t.append(f.text());
            }
            out = new Rich(t.toString(), k.toArray(new Rich.Mark[0]));
        }
        boolean selected = getSelectionStart() < getSelectionEnd();
        replace(a, b, out);
        if (selected) select(a, a + out.text.length());
        typed = false;
    }

    int align() {
        return draft.align;
    }

    void align(int v) {
        remember("align");
        draft.align = v;
        invalidateText();
        changed.run();
    }

    double spacing() {
        return draft.spacing;
    }

    void spacing(double v) {
        remember("spacing");
        draft.spacing = v;
        invalidateText();
        changed.run();
    }

    // ---- undo ----------------------------------------------------------------------------------

    private State state() {
        return new State(rich(), getCaret().getDot(), getCaret().getMark(), draft.align, draft.spacing, input);
    }

    /** Keeps the state before a change. Letters typed one after another make one step. */
    private void remember(String kind) {
        if (loading) return;
        redo.clear();
        if (!undo.isEmpty() && kind.equals(lastKind) && (kind.equals("type") || kind.equals("delete"))) return;
        lastKind = kind;
        undo.push(state());
        if (undo.size() > 300) undo.removeLast();
    }

    void undo() {
        step(undo, redo);
    }

    void redo() {
        step(redo, undo);
    }

    private void step(Deque<State> from, Deque<State> to) {
        if (from.isEmpty()) return;
        to.push(state());
        State s = from.pop();
        load(s.text);
        draft.align = s.align;
        draft.spacing = s.spacing;
        loading = true;
        setCaretPosition(s.mark);
        moveCaretPosition(s.dot);
        loading = false;
        input = s.input;
        lastKind = "";
        typed = false;
        invalidateText();
        changed.run();
    }

    boolean canUndo() {
        return !undo.isEmpty();
    }

    boolean canRedo() {
        return !redo.isEmpty();
    }

    private final class Filter extends DocumentFilter {
        @Override
        public void insertString(FilterBypass b, int at, String s, AttributeSet a) throws BadLocationException {
            replace(b, at, 0, s, a);
        }

        @Override
        public void replace(FilterBypass b, int at, int n, String s, AttributeSet a) throws BadLocationException {
            if (n > 0 || s != null && !s.isEmpty()) remember("type");
            // A cell has just one line.
            b.replace(at, n, cell() && s != null ? s.replace('\n', ' ').replace('\t', ' ') : s, a);
        }

        @Override
        public void remove(FilterBypass b, int at, int n) throws BadLocationException {
            if (n > 0) remember("delete");
            lastDot = at;
            b.remove(at, n);
        }
    }

    // ---- keys, menu, clipboard -----------------------------------------------------------------

    private void key(String keys, String name, Runnable r) {
        getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
        for (String k : keys.split(",")) getInputMap().put(KeyStroke.getKeyStroke(k.trim()), name);
    }

    private void keys() {
        key("ctrl B", "mb-bold", this::bold);
        key("ctrl I", "mb-italic", this::italic);
        key("ctrl U", "mb-underline", this::underline);
        key("ctrl DOWN, ctrl EQUALS", "mb-lower", () -> script(1));
        key("ctrl UP, ctrl shift EQUALS, ctrl PLUS, ctrl shift PLUS", "mb-upper", () -> script(-1));
        key("ctrl SPACE", "mb-clear", this::clear);
        key("ctrl L", "mb-left", () -> align(0));
        key("ctrl E", "mb-centre", () -> align(1));
        key("ctrl R", "mb-right", () -> align(2));
        key("ctrl Z", "mb-undo", this::undo);
        key("ctrl Y, ctrl shift Z", "mb-redo", this::redo);
        key("ctrl shift V", "mb-plain", () -> paste(true));
        key("ESCAPE, ctrl ENTER", "mb-finish", () -> finish.run());
        if (slot != null) {
            key("TAB", "mb-next", () -> move.accept(1, 0));
            key("shift TAB", "mb-previous", () -> move.accept(-1, 0));
        }
        if (cell()) key("ENTER", "mb-down", () -> move.accept(0, 1));
    }

    private void paste(boolean plain) {
        try {
            Transferable t = getToolkit().getSystemClipboard().getContents(null);
            if (t != null && TextClip.readable(t)) insert(TextClip.read(t, input.script(0), plain));
        } catch (Exception e) {
            UIManager.getLookAndFeel().provideErrorFeedback(this);
        }
    }

    private void insert(Rich r) {
        replace(getSelectionStart(), getSelectionEnd(), r);
        typed = false;
    }

    private void menu(MouseEvent e) {
        requestFocusInWindow();
        JPopupMenu m = new JPopupMenu();
        boolean s = getSelectionStart() < getSelectionEnd();
        item(m, "Cut", "ctrl X", s, this::cut);
        item(m, "Copy", "ctrl C", s, this::copy);
        item(m, "Paste", "ctrl V", true, () -> paste(false));
        item(m, "Paste as Plain Text", "ctrl shift V", true, () -> paste(true));
        item(m, "Select All", "ctrl A", true, this::selectAll);
        m.addSeparator();
        item(m, "Subscript", "ctrl DOWN", true, () -> script(1));
        item(m, "Superscript", "ctrl UP", true, () -> script(-1));
        item(m, "Format as Formula", null, true, this::formula);
        item(m, "Clear Formatting", "ctrl SPACE", true, this::clear);
        m.show(this, e.getX(), e.getY());
    }

    private static void item(JPopupMenu m, String s, String key, boolean on, Runnable r) {
        JMenuItem i = new JMenuItem(s);
        if (key != null) i.setAccelerator(KeyStroke.getKeyStroke(key));
        i.setEnabled(on);
        i.addActionListener(e -> r.run());
        m.add(i);
    }

    private final class Clipboard extends TransferHandler {
        @Override
        public int getSourceActions(JComponent c) {
            return COPY_OR_MOVE;
        }

        @Override
        protected Transferable createTransferable(JComponent c) {
            int a = getSelectionStart(), b = getSelectionEnd();
            return a == b ? null : new TextClip(rich().part(a, b));
        }

        @Override
        protected void exportDone(JComponent c, Transferable t, int action) {
            if (action == MOVE && t != null) replaceSelection("");
        }

        @Override
        public boolean canImport(TransferSupport s) {
            return s.isDataFlavorSupported(DataFlavor.stringFlavor);
        }

        @Override
        public boolean importData(TransferSupport s) {
            try {
                if (s.isDrop()) setCaretPosition(((JTextComponent.DropLocation) s.getDropLocation()).getIndex());
                insert(TextClip.read(s.getTransferable(), input.script(0), false));
                return true;
            } catch (Exception e) {
                return false;
            }
        }
    }

    // ---- drawing -------------------------------------------------------------------------------

    private void invalidateText() {
        layout = null;
        place = null;
        if (resized != null) resized.run();
        repaint();
    }

    /** Text box in millimetres; for a callout the text is broken at its sides. */
    Rich.Layout text() {
        if (layout == null) {
            double box = draft.kind == Fig.Kind.CALLOUT ? Math.max(draft.fontSize, draft.frame().width - 2 * draft.fontSize * Painter.CALLOUT_PAD) : 0;
            Rich r = slot == null ? rich() : slot.shown(owner, rich());
            layout = r.layout(box > 0 ? box : draft.wrap, box, draft.align, draft.spacing, input);
        }
        return layout;
    }

    private Slot.Place place() {
        if (place == null) place = slot.place(cell() ? live() : owner, text(), null);
        return place;
    }

    /** Where the text begins on the page. */
    double left() {
        if (slot != null) return place().x() - text().width / 2;
        Rectangle2D.Double r = draft.frame();
        return draft.kind == Fig.Kind.CALLOUT ? r.x + draft.fontSize * Painter.CALLOUT_PAD : r.x;
    }

    double top() {
        if (slot != null) return place().y() - text().height / 2;
        Rectangle2D.Double r = draft.frame();
        return draft.kind == Fig.Kind.CALLOUT ? r.getCenterY() - text().height / 2 : r.y;
    }

    /** Width of the editing area in millimetres. */
    double breadth() {
        return draft.kind == Fig.Kind.CALLOUT ? draft.frame().width - 2 * draft.fontSize * Painter.CALLOUT_PAD : draft.wrap > 0 ? draft.wrap : text().width;
    }

    /** The figure without its text, drawn under the editor: a frame, a background, a callout. */
    Fig shell() {
        if (slot != null) {
            Fig f = live();
            f.hidden = slot;
            f.sel = false;
            return f;
        }
        Fig s = draft.copy();
        s.text = "";
        s.spans = java.util.List.of();
        s.sel = false;
        if (s.kind == Fig.Kind.TEXT) {
            s.angle = 0;
            var p = s.pts.get(0);
            s.pts.get(1).setLocation(p.x + Math.max(breadth(), s.fontSize * 0.5), p.y + text().height);
        }
        return s;
    }

    @Override
    protected EditorKit createDefaultEditorKit() {
        return new StyledEditorKit() {
            @Override
            public ViewFactory getViewFactory() {
                return Sheet::new;
            }
        };
    }

    @Override
    protected void paintComponent(Graphics g) {
        if (ground != null) {
            g.setColor(ground);
            g.fillRect(0, 0, getWidth(), getHeight());
        }
        super.paintComponent(g);
        g.setColor(Painter.ACCENT);
        g.drawRect(0, 0, getWidth() - 1, getHeight() - 1);
    }

    /** The whole text as one Swing view. */
    private final class Sheet extends View {
        Sheet(Element e) {
            super(e);
        }

        @Override
        public float getPreferredSpan(int axis) {
            if (draft == null) return 10;
            return (float) ((axis == X_AXIS ? text().width : text().height) * zoom);
        }

        @Override
        public void insertUpdate(javax.swing.event.DocumentEvent e, Shape a, ViewFactory f) {
            update();
        }

        @Override
        public void removeUpdate(javax.swing.event.DocumentEvent e, Shape a, ViewFactory f) {
            update();
        }

        @Override
        public void changedUpdate(javax.swing.event.DocumentEvent e, Shape a, ViewFactory f) {
            update();
        }

        private void update() {
            if (draft != null) invalidateText();
        }

        @Override
        public Shape modelToView(int pos, Shape a, Position.Bias b) {
            Rectangle r = a.getBounds();
            if (draft == null) return new Rectangle(r.x, r.y, 1, 10);
            Rich.Layout l = text();
            Rich.Row q = l.row(pos);
            int y0 = (int) Math.round(r.y + offY + q.top() * zoom), y1 = (int) Math.round(r.y + offY + (q.top() + q.height()) * zoom);
            return new Rectangle((int) Math.round(r.x + offX + l.x(pos) * zoom), y0, 1, Math.max(1, y1 - y0));
        }

        @Override
        public int viewToModel(float x, float y, Shape a, Position.Bias[] b) {
            b[0] = Position.Bias.Forward;
            if (draft == null) return 0;
            Rectangle r = a.getBounds();
            return text().index((x - r.x - offX) / zoom, (y - r.y - offY) / zoom);
        }

        @Override
        public void paint(Graphics g0, Shape a) {
            if (draft == null) return;
            Graphics2D g = (Graphics2D) g0.create();
            Rectangle r = a.getBounds();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(r.x + offX, r.y + offY);
            g.scale(zoom, zoom);
            Rich.Layout l = text();
            int s = getSelectionStart(), e = getSelectionEnd();
            if (s < e) {
                Color c = Painter.ACCENT;
                g.setColor(new Color(c.getRed(), c.getGreen(), c.getBlue(), 80));
                for (Rich.Row q : l.rows) {
                    int i = Math.max(s, q.from()), j = Math.min(e, q.to());
                    if (i > j || i == j && !(q.next() > q.to() && s <= q.to() && e > q.to())) continue;
                    double x0 = l.x(i), x1 = j == q.from() ? x0 : l.end(q, j);
                    // A selected line break shows as a short piece behind the line.
                    if (e > q.to() && q.next() > q.to()) x1 += q.height() * 0.2;
                    g.fill(new Rectangle2D.Double(x0, q.top(), x1 - x0, q.height()));
                }
            }
            l.paint(g, 0, 0, c -> c != null ? c : ink);
            g.dispose();
        }
    }

    /** Caret as tall as the next letter, so that an index can be seen before it is typed. */
    private final class Bar extends DefaultCaret {
        @Override
        public void paint(Graphics g0) {
            if (!isVisible()) return;
            Rich.Layout l = text();
            int dot = Math.min(getDot(), getDocument().getLength());
            Rich.Row q = l.row(dot);
            double size = input.drawn(), base = q.base() + input.shift(), x = l.x(dot);
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Insets in = getInsets();
            g.translate(in.left + offX, in.top + offY);
            g.setColor(ink);
            g.setStroke(new BasicStroke(1.5f));
            g.draw(new Line2D.Double(x * zoom, (base - size * 0.82) * zoom, x * zoom, (base + size * 0.18) * zoom));
            g.dispose();
        }

        @Override
        protected synchronized void damage(Rectangle r) {
            if (r == null) return;
            x = r.x - 4;
            y = r.y - 4;
            width = 9;
            height = r.height + 12;
            repaint();
        }
    }
}
