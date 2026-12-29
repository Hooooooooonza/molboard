package molboard;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.util.*;
import java.util.function.UnaryOperator;

/** Text whose parts can look different. Every character has its own style; layout and drawing are the same on the page and in the editor. */
final class Rich {
    /** Look of a character: size in millimetres, no colour means the default one, script 1 is lower and -1 upper index. */
    record Mark(String family, double size, boolean bold, boolean italic, boolean underline, boolean strike, Color color, int script) {
        static Mark of(Fig f) {
            return new Mark(f.family, f.fontSize, f.bold, f.italic, f.underline, f.strike, f.stroke, 0);
        }

        Mark family(String v) {
            return new Mark(v, size, bold, italic, underline, strike, color, script);
        }

        Mark size(double v) {
            return new Mark(family, v, bold, italic, underline, strike, color, script);
        }

        Mark bold(boolean v) {
            return new Mark(family, size, v, italic, underline, strike, color, script);
        }

        Mark italic(boolean v) {
            return new Mark(family, size, bold, v, underline, strike, color, script);
        }

        Mark underline(boolean v) {
            return new Mark(family, size, bold, italic, v, strike, color, script);
        }

        Mark strike(boolean v) {
            return new Mark(family, size, bold, italic, underline, v, color, script);
        }

        Mark color(Color v) {
            return new Mark(family, size, bold, italic, underline, strike, v, script);
        }

        Mark script(int v) {
            return new Mark(family, size, bold, italic, underline, strike, color, v);
        }

        int style() {
            return (bold ? Font.BOLD : 0) | (italic ? Font.ITALIC : 0);
        }

        /** Size the letters are really drawn with. */
        double drawn() {
            return script == 0 ? size : size * Text.SCRIPT;
        }

        /** Shift of the baseline downwards. */
        double shift() {
            return script == 0 ? 0 : size * (script > 0 ? Text.LOWER : Text.UPPER);
        }
    }

    /** So many characters of the same look. */
    record Span(int length, Mark mark) {}

    final String text;
    final Mark[] marks;

    Rich(String text, Mark[] marks) {
        if (text.length() != marks.length) throw new IllegalArgumentException("Every character needs its style");
        this.text = text;
        this.marks = marks;
    }

    static Rich plain(String text, Mark m) {
        Mark[] k = new Mark[text.length()];
        Arrays.fill(k, m);
        return new Rich(text, k);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Rich r && r.text.equals(text) && Arrays.equals(r.marks, marks);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    // ---- figures -------------------------------------------------------------------------------

    /** Text of a figure as it is stored. */
    private static Rich stored(Fig f) {
        if (f.spans.stream().mapToInt(Span::length).sum() != f.text.length() || f.spans.isEmpty()) return plain(f.text, Mark.of(f));
        Mark[] m = new Mark[f.text.length()];
        int i = 0;
        for (Span s : f.spans) {
            Arrays.fill(m, i, i + s.length, s.mark);
            i += s.length;
        }
        return new Rich(f.text, m);
    }

    /** Text of a figure with the _{...} and ^{...} markup and automatic formula digits turned into indices. */
    static Rich of(Fig f) {
        Rich r = stored(f).markup();
        return f.formula ? r.formula() : r;
    }

    private Rich markup() {
        if (!text.contains("_{") && !text.contains("^{")) return this;
        StringBuilder b = new StringBuilder();
        List<Mark> m = new ArrayList<>();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            int close = (c == '_' || c == '^') && text.startsWith("{", i + 1) ? text.indexOf('}', i) : -1;
            if (close > 0 && text.substring(i, close).indexOf('\n') < 0) {
                for (int k = i + 2; k < close; k++) {
                    b.append(text.charAt(k));
                    m.add(marks[k].script(c == '_' ? 1 : -1));
                }
                i = close;
            } else {
                b.append(c);
                m.add(marks[i]);
            }
        }
        return new Rich(b.toString(), m.toArray(new Mark[0]));
    }

    private Rich formula() {
        Mark[] m = marks.clone();
        for (int i = 1; i < m.length; i++)
            if (m[i].script == 0 && Character.isDigit(text.charAt(i)) && Text.subscriptAfter(text, i)) m[i] = m[i].script(1);
        return new Rich(text, m);
    }

    /** Stores the text in a figure. The most common look becomes the look of the figure itself. */
    void into(Fig f) {
        f.text = text;
        f.formula = false;
        f.spans = List.of();
        if (text.isEmpty()) return;
        Map<Mark, Integer> count = new LinkedHashMap<>();
        for (Mark m : marks) count.merge(m.script(0), 1, Integer::sum);
        Mark top = Collections.max(count.entrySet(), Map.Entry.comparingByValue()).getKey();
        f.family = top.family;
        f.fontSize = top.size;
        f.bold = top.bold;
        f.italic = top.italic;
        f.underline = top.underline;
        f.strike = top.strike;
        f.stroke = top.color;
        List<Span> l = spans();
        if (l.size() > 1 || l.get(0).mark.script != 0) f.spans = l;
    }

    static List<Span> join(List<Span> l, Span more) {
        List<Span> out = new ArrayList<>(l);
        out.add(more);
        return List.copyOf(out);
    }

    List<Span> spans() {
        List<Span> l = new ArrayList<>();
        for (int i = 0, j; i < marks.length; i = j) {
            j = i + 1;
            while (j < marks.length && marks[j].equals(marks[i])) j++;
            l.add(new Span(j - i, marks[i]));
        }
        return List.copyOf(l);
    }

    /** Replaces the text of a figure; what did not change keeps its look. */
    static void retext(Fig f, String s) {
        if (f.spans.isEmpty()) {
            f.text = s;
            return;
        }
        Rich r = stored(f);
        int a = 0, n = r.text.length(), e = 0;
        while (a < n && a < s.length() && r.text.charAt(a) == s.charAt(a)) a++;
        while (e < n - a && e < s.length() - a && r.text.charAt(n - 1 - e) == s.charAt(s.length() - 1 - e)) e++;
        Mark in = n == 0 ? Mark.of(f) : r.marks[a > 0 ? a - 1 : 0].script(0);
        Mark[] m = new Mark[s.length()];
        for (int i = 0; i < m.length; i++) m[i] = i < a ? r.marks[i] : i >= m.length - e ? r.marks[n - (m.length - i)] : in;
        f.text = s;
        f.spans = new Rich(s, m).spans();
    }

    // ---- pieces --------------------------------------------------------------------------------

    Rich part(int from, int to) {
        return new Rich(text.substring(from, to), Arrays.copyOfRange(marks, from, to));
    }

    Rich map(UnaryOperator<Mark> op) {
        return new Rich(text, Arrays.stream(marks).map(op).toArray(Mark[]::new));
    }

    // ---- layout --------------------------------------------------------------------------------

    /** A line on the page: characters from..to, the next one starts at next (behind a line break). */
    record Row(int from, int to, int next, double x, double width, double top, double height, double base) {}

    static final class Layout {
        final Rich r;
        final List<Row> rows = new ArrayList<>();
        /** Left edge of every character inside its row. */
        private final double[] x, adv;
        double width, height;

        private Layout(Rich r) {
            this.r = r;
            x = new double[r.text.length() + 1];
            adv = new double[r.text.length()];
        }

        /** Row of a caret position. */
        Row row(int pos) {
            Row a = rows.get(0);
            for (Row q : rows) if (q.from <= pos) a = q;
            return a;
        }

        double x(int pos) {
            Row q = row(pos);
            pos = Math.max(q.from, Math.min(pos, q.to));
            return q.x + (pos < q.to ? x[pos] : pos == q.from ? 0 : x[pos - 1] + adv[pos - 1]);
        }

        /** Right edge of the character before a position in the row. */
        double end(Row q, int pos) {
            return pos == q.from ? q.x : q.x + x[pos - 1] + adv[pos - 1];
        }

        /** Caret position nearest to a point. */
        int index(double px, double py) {
            Row q = rows.get(0);
            for (Row e : rows) if (py >= e.top) q = e;
            // The end of a wrapped row is also the start of the next one; stay in the row that was clicked.
            int last = q.next == q.to && q != rows.get(rows.size() - 1) ? q.to - 1 : q.to;
            for (int i = q.from; i < last; i++) if (px < q.x + x[i] + adv[i] / 2) return i;
            return last;
        }

        void paint(Graphics2D g, double x0, double y0, UnaryOperator<Color> ink) {
            for (Row q : rows)
                for (int i = q.from, j; i < q.to; i = j) {
                    j = i + 1;
                    Mark m = r.marks[i];
                    boolean tab = r.text.charAt(i) == '\t';
                    while (!tab && j < q.to && r.text.charAt(j) != '\t' && r.marks[j].equals(m)) j++;
                    double left = x0 + q.x + x[i], base = y0 + q.base;
                    // Spaces hanging behind a broken line are not underlined.
                    double w = Math.max(0, Math.min(x[j - 1] + adv[j - 1], q.width) - x[i]);
                    g.setColor(ink.apply(m.color));
                    if (!tab) {
                        AffineTransform t = AffineTransform.getTranslateInstance(left, base + m.shift());
                        t.scale(m.drawn(), m.drawn());
                        g.fill(t.createTransformedShape(Text.raw(r.text.substring(i, j), m.family, m.style()).shape()));
                    }
                    if (m.underline) g.fill(new Rectangle2D.Double(left, base + m.size * 0.1, w, m.size * 0.05));
                    if (m.strike) g.fill(new Rectangle2D.Double(left, base - m.size * 0.28, w, m.size * 0.05));
                }
        }
    }

    /**
     * Breaks the text into rows. Longer rows than wrap are broken at spaces when wrap is not zero.
     * Rows are aligned inside box, or inside the widest of them when box is zero. An empty text takes its height from empty.
     */
    Layout layout(double wrap, double box, int align, double spacing, Mark empty) {
        Layout l = new Layout(this);
        int n = text.length();
        for (int i = 0, j; i < n; i = j) {
            j = i + 1;
            if (text.charAt(i) == '\t' || text.charAt(i) == '\n') continue;
            while (j < n && text.charAt(j) != '\t' && text.charAt(j) != '\n' && marks[j].equals(marks[i])) j++;
            double[] a = Text.raw(text.substring(i, j), marks[i].family, marks[i].style()).at();
            for (int k = i; k < j; k++) l.adv[k] = (a[k - i + 1] - a[k - i]) * marks[i].drawn();
        }
        List<int[]> rows = new ArrayList<>();
        int from = 0, cut = -1;
        double at = 0;
        for (int i = 0; i < n; i++) {
            char c = text.charAt(i);
            if (c == '\n') {
                rows.add(new int[]{from, i, i + 1});
                from = i + 1;
                cut = -1;
                at = 0;
                continue;
            }
            if (c == '\t') {
                double stop = marks[i].size * 4;
                l.adv[i] = (Math.floor(at / stop + 1e-6) + 1) * stop - at;
            }
            if (wrap > 0 && c != ' ' && i > from && at + l.adv[i] > wrap + 1e-6) {
                int b = cut > from ? cut : i;
                rows.add(new int[]{from, b, b});
                from = b;
                cut = -1;
                at = 0;
                // Characters after the break move to the new row.
                for (int k = from; k < i; k++) {
                    l.x[k] = at;
                    at += l.adv[k];
                }
            }
            l.x[i] = at;
            at += l.adv[i];
            if (c == ' ' || c == '\t' || c == '-' && i > from) cut = i + 1;
        }
        rows.add(new int[]{from, n, n});
        double[] w = new double[rows.size()];
        for (int k = 0; k < w.length; k++) {
            int[] q = rows.get(k);
            int e = q[1];
            if (q[2] == q[1] && k + 1 < w.length) while (e > q[0] && text.charAt(e - 1) == ' ') e--;
            w[k] = e == q[0] ? 0 : l.x[e - 1] + l.adv[e - 1];
            l.width = Math.max(l.width, w[k]);
        }
        double in = box > 0 ? box : wrap > 0 ? wrap : l.width, top = 0;
        for (int k = 0; k < w.length; k++) {
            int[] q = rows.get(k);
            double size = 0;
            for (int i = q[0]; i < q[1]; i++) size = Math.max(size, marks[i].size);
            if (size == 0) size = q[0] < n ? marks[q[0]].size : n > 0 ? marks[n - 1].size : empty.size;
            double h = size * spacing;
            l.rows.add(new Row(q[0], q[1], q[2], align == 1 ? (in - w[k]) / 2 : align == 2 ? in - w[k] : 0, w[k], top, h, top + size * 0.95));
            top += h;
        }
        l.height = top;
        return l;
    }

    /** Layout of the text of a figure inside a box of the given width. */
    static Layout layout(Fig f, double box) {
        return of(f).layout(f.kind == Fig.Kind.CALLOUT ? box : f.wrap, box, f.align, f.spacing, Mark.of(f));
    }
}
