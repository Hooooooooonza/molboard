package molboard;

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.*;

/** A text that belongs to another object: above and below an arrow, the indices of brackets, a cell of a table. */
record Slot(Part part, int row, int col) {
    enum Part { ABOVE, BELOW, INDEX, CELL }

    static final Slot ABOVE = new Slot(Part.ABOVE, 0, 0), BELOW = new Slot(Part.BELOW, 0, 0), INDEX = new Slot(Part.INDEX, 0, 0);
    /** Size of these texts relative to the font size of the object. */
    static final double SMALL = 0.8;

    static Slot cell(int row, int col) {
        return new Slot(Part.CELL, row, col);
    }

    /** Whether the figure is a line that can carry a text on both sides. */
    static boolean arrow(Fig f) {
        return !f.boxLike() && f.kind != Fig.Kind.POLYGON && f.on == null && f.pts.size() > 1;
    }

    /** Places for a text at an arrow or at brackets. */
    static List<Slot> notes(Fig f) {
        return arrow(f) ? List.of(ABOVE, BELOW) : f.kind == Fig.Kind.BRACKETS ? List.of(ABOVE, INDEX) : List.of();
    }

    // ---- contents ------------------------------------------------------------------------------

    /** Look of the text unless a part of it has its own. */
    static Rich.Mark base(Fig f) {
        Rich.Mark m = Rich.Mark.of(f);
        return f.kind == Fig.Kind.TABLE ? m : m.size(f.fontSize * SMALL);
    }

    String raw(Fig f) {
        return part == Part.ABOVE ? f.above : part == Part.BELOW ? f.below : f.text;
    }

    /** The text as an object of its own, without a place. */
    private Fig alone(Fig f, List<Rich.Span> spans) {
        Fig t = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
        Rich.Mark m = base(f);
        t.text = raw(f);
        t.spans = spans;
        t.family = m.family();
        t.fontSize = m.size();
        t.bold = m.bold();
        t.italic = m.italic();
        t.underline = m.underline();
        t.strike = m.strike();
        t.stroke = m.color();
        t.opacity = f.opacity;
        t.align = align(f);
        t.spacing = spacing(f);
        // Conditions are mostly formulas; numbers in them go down by themselves until somebody formats them.
        t.formula = arrow(f) && spans.isEmpty();
        return t;
    }

    private List<Rich.Span> spans(Fig f) {
        return part == Part.ABOVE ? f.aboveSpans : part == Part.BELOW ? f.belowSpans : f.spans;
    }

    int align(Fig f) {
        return part == Part.CELL ? f.align : f.noteAlign;
    }

    double spacing(Fig f) {
        return part == Part.CELL ? f.spacing : f.noteSpacing;
    }

    Rich rich(Fig f) {
        if (part != Part.CELL) return Rich.of(alone(f, spans(f)));
        Rich[][] c = split(f);
        return row < c.length && col < c[row].length ? c[row][col] : Rich.plain("", base(f));
    }

    /** Text to start editing with. */
    Fig figure(Fig f) {
        Fig t = alone(f, List.of());
        Rich r = rich(f);
        t.text = r.text;
        t.spans = r.spans();
        t.formula = false;
        return t;
    }

    /** What is drawn: the heading of a table is bold whatever its text says. */
    Rich shown(Fig f, Rich r) {
        return part == Part.CELL && row == 0 && f.header ? r.map(m -> m.bold(true)) : r;
    }

    void store(Fig f, Rich r, int align, double spacing) {
        if (part == Part.CELL) {
            Rich[][] c = split(f);
            StringBuilder b = new StringBuilder();
            List<Rich.Mark> m = new ArrayList<>();
            for (int i = 0; i < c.length; i++)
                for (int k = 0; k < c[i].length; k++) {
                    if (i + k > 0) {
                        b.append(k > 0 ? '\t' : '\n');
                        m.add(base(f));
                    }
                    Rich x = i == row && k == col ? r : c[i][k];
                    b.append(x.text);
                    m.addAll(Arrays.asList(x.marks));
                }
            f.text = b.toString();
            f.formula = false;
            f.align = align;
            f.spans = m.stream().allMatch(base(f)::equals) ? List.of() : new Rich(f.text, m.toArray(new Rich.Mark[0])).spans();
            return;
        }
        put(f, r.text, List.of());
        // A text that looks as it would anyway stays simple.
        if (!Rich.of(alone(f, List.of())).equals(r)) put(f, r.text, r.spans());
        f.noteAlign = align;
        f.noteSpacing = spacing;
    }

    private void put(Fig f, String s, List<Rich.Span> spans) {
        switch (part) {
            case ABOVE -> {
                f.above = s;
                f.aboveSpans = spans;
            }
            case BELOW -> {
                f.below = s;
                f.belowSpans = spans;
            }
            default -> {
                f.text = s;
                f.spans = spans;
            }
        }
    }

    /** Replaces the text; what did not change keeps its look. */
    void retext(Fig f, String s) {
        Fig t = alone(f, spans(f));
        Rich.retext(t, s);
        put(f, s, t.spans);
    }

    // ---- tables --------------------------------------------------------------------------------

    /** Cells of a table; every row has the same number of them. */
    private static Rich[][] split(Fig f) {
        Rich all = Rich.of(f);
        List<List<Rich>> rows = new ArrayList<>(List.of(new ArrayList<>()));
        int from = 0, n = 1;
        for (int i = 0; i <= all.text.length(); i++) {
            char c = i < all.text.length() ? all.text.charAt(i) : '\n';
            if (c != '\t' && c != '\n') continue;
            rows.get(rows.size() - 1).add(all.part(from, i));
            from = i + 1;
            if (c == '\n' && i < all.text.length()) rows.add(new ArrayList<>());
        }
        for (List<Rich> r : rows) n = Math.max(n, r.size());
        Rich[][] out = new Rich[rows.size()][n];
        for (int i = 0; i < out.length; i++)
            for (int k = 0; k < n; k++) out[i][k] = k < rows.get(i).size() ? rows.get(i).get(k) : Rich.plain("", base(f));
        return out;
    }

    /** Contents of a table with the smallest widths and heights. */
    static final class Grid {
        final Rich[][] text;
        final double[] w, h;

        Grid(Fig f) {
            text = split(f);
            w = new double[text[0].length];
            h = new double[text.length];
            Arrays.fill(w, f.fontSize * 2);
            Arrays.fill(h, f.fontSize * 1.7);
            for (int i = 0; i < h.length; i++)
                for (int k = 0; k < w.length; k++) {
                    if (text[i][k].text.isEmpty()) continue;
                    w[k] = Math.max(w[k], Slot.cell(i, k).layout(f, text[i][k]).width + f.fontSize);
                    for (Rich.Mark m : text[i][k].marks) h[i] = Math.max(h[i], m.size() * 1.7);
                }
        }

        double width() {
            return Arrays.stream(w).sum();
        }

        double height() {
            return Arrays.stream(h).sum();
        }

        /** A cell of the table stretched to its frame. */
        Rectangle2D.Double cell(Fig f, int row, int col) {
            Rectangle2D.Double r = f.frame();
            double kx = r.width / width(), ky = r.height / height(), x = r.x, y = r.y;
            for (int k = 0; k < col; k++) x += w[k] * kx;
            for (int i = 0; i < row; i++) y += h[i] * ky;
            return new Rectangle2D.Double(x, y, w[col] * kx, h[row] * ky);
        }
    }

    /** The cell under a point, or null outside the table. */
    static Slot cellAt(Fig f, double x, double y) {
        Rectangle2D.Double r = f.frame();
        Point2D p = AffineTransform.getRotateInstance(-f.angle, r.getCenterX(), r.getCenterY()).transform(new Point2D.Double(x, y), null);
        Grid g = new Grid(f);
        for (int i = 0; i < g.h.length; i++) for (int k = 0; k < g.w.length; k++) if (g.cell(f, i, k).contains(p)) return cell(i, k);
        return null;
    }

    // ---- place ---------------------------------------------------------------------------------

    Rich.Layout layout(Fig f, Rich r) {
        return shown(f, r).layout(0, 0, align(f), spacing(f), base(f));
    }

    /** Centre of the text on the page and its tilt. */
    record Place(double x, double y, double angle) {
        /** A rectangle around the text, larger by a margin. */
        java.awt.Shape box(double w, double h, double m) {
            AffineTransform t = AffineTransform.getTranslateInstance(x, y);
            t.rotate(angle);
            return t.createTransformedShape(new Rectangle2D.Double(-w / 2 - m, -h / 2 - m, w + 2 * m, h + 2 * m));
        }
    }

    /** Where the text goes when it has the given layout; grid may be null. */
    Place place(Fig f, Rich.Layout l, Grid grid) {
        double first = l.rows.get(0).base(), fs = f.fontSize * SMALL;
        if (part != Part.CELL && f.kind != Fig.Kind.BRACKETS) {
            var a = f.pts.get(0);
            var b = f.pts.get(1);
            double t = Math.atan2(b.y - a.y, b.x - a.x), gap = f.head == Fig.Head.NONE ? 0.8 : 1.6;
            // The text is never upside down.
            boolean turned = Math.cos(t) < -1e-6;
            if (turned) t += Math.PI;
            // A curved arrow leaves the straight line; the text keeps clear of it.
            double bulge = f.kind == Fig.Kind.ARC ? f.bend() * a.distance(b) * (turned ? -1 : 1) : 0;
            double y = part == Part.ABOVE
                    ? -Math.max(0, bulge) - gap - fs * 0.2 - l.rows.get(l.rows.size() - 1).base() + l.height / 2
                    : Math.max(0, -bulge) + gap + fs * 0.85 - first + l.height / 2;
            return new Place((a.x + b.x) / 2 - y * Math.sin(t), (a.y + b.y) / 2 + y * Math.cos(t), t);
        }
        Rectangle2D.Double r = f.frame();
        double x, base;
        if (part == Part.CELL) {
            Rectangle2D.Double q = (grid == null ? new Grid(f) : grid).cell(f, row, col);
            double pad = f.fontSize * 0.5, size = l.r.marks.length == 0 ? f.fontSize : 0;
            for (Rich.Mark m : l.r.marks) size = Math.max(size, m.size());
            x = f.align == 1 ? q.getCenterX() - l.width / 2 : f.align == 2 ? q.getMaxX() - pad - l.width : q.x + pad;
            base = q.getCenterY() + size * Text.CAP / 2;
        } else {
            x = r.x + r.width + 0.8;
            base = part == Part.ABOVE ? r.y + f.fontSize * 0.4 : r.y + r.height + 0.8;
        }
        Point2D c = AffineTransform.getRotateInstance(f.angle, r.getCenterX(), r.getCenterY())
                .transform(new Point2D.Double(x + l.width / 2, base - first + l.height / 2), null);
        return new Place(c.getX(), c.getY(), f.angle);
    }

    /** Area of the text on the page; an empty one takes as much as a short word. */
    java.awt.Shape area(Fig f, double margin) {
        Rich r = rich(f);
        if (r.text.isEmpty()) r = Rich.plain("Text", base(f));
        Rich.Layout l = layout(f, r);
        return place(f, l, null).box(l.width, l.height, margin);
    }

    /** The text at an arrow or at brackets that contains the point, or null. */
    static Slot at(Fig f, double x, double y) {
        for (Slot s : notes(f)) if (!s.raw(f).isEmpty() && s.area(f, 0.4).contains(x, y)) return s;
        return null;
    }
}
