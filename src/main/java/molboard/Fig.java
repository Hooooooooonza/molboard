package molboard;

import java.awt.Color;
import java.awt.geom.*;
import java.util.ArrayList;
import java.util.List;

/** A graphical (non-chemical) object: lines, arrows, shapes, text, pictures. */
final class Fig {
    enum Kind { LINE, ARC, CURVE, POLYLINE, POLYGON, RECT, ROUNDRECT, ELLIPSE, TEXT, PLUS, BRACKETS, IMAGE, TABLE, CALLOUT, DELOC }

    enum Head { NONE, END, BOTH, EQUILIBRIUM, RETRO, CROSSED, HALF }

    enum Bracket { SQUARE, ROUND, CURLY }

    Kind kind;
    Head head = Head.NONE;
    Bracket bracket = Bracket.SQUARE;
    /** Vertices; box-like kinds use two opposite corners. */
    List<Point2D.Double> pts = new ArrayList<>();
    /** Rotation of box-like kinds around their centre, radians. */
    double angle;
    Color stroke, fill;
    double width = 0.25;
    boolean dashed;
    /** Kind of dashes: 0 dashes, 1 dots, 2 dash and dot. */
    int pattern;
    /** Text contents, or the subscript of brackets. */
    String text = "";
    /** Reaction conditions drawn over / under an arrow. */
    String above = "", below = "";
    /** Parts of the text that look different; empty when all of it looks like the figure says. */
    List<Rich.Span> spans = List.of();
    /** The same for the texts above and below, and how these are aligned and spaced. */
    List<Rich.Span> aboveSpans = List.of(), belowSpans = List.of();
    int noteAlign = 1;
    double noteSpacing = 1.2;
    /** The text that is being edited and not to be drawn. */
    transient Slot hidden;
    /** Width at which the lines of a text are broken; 0 for no limit. */
    double wrap;
    double fontSize = 4.2;
    boolean bold, italic, formula;
    byte[] image;
    String family = java.awt.Font.SANS_SERIF;
    boolean underline, strike;
    /** 0 left, 1 centre, 2 right. */
    int align;
    double spacing = 1.2;
    /** 0 transparent, 1 solid. */
    double opacity = 1;
    /** Second colour of a gradient fill. */
    Color fill2;
    /** 0 plain fill, 1 rising lines, 2 falling lines, 3 crossed, 4 horizontal. */
    int hatch;
    boolean shadow;
    /** Frame around a text. */
    boolean framed;
    /** First row of a table is a heading. */
    boolean header = true;
    /** Corner radius relative to the shorter side. */
    double corner = 0.2;
    /** Arrow head length and width relative to the standard. */
    double headLength = 1, headWidth = 1;
    /** Objects with the same non-zero number move together. */
    int gid;
    /** Atoms a delocalisation curve belongs to. */
    List<Atom> on;
    // ---- reusable style ------------------------------------------------------------------------

    private static final List<String> TEXT_STYLE = List.of("stroke", "opacity", "family", "fontSize", "bold", "italic", "underline", "strike", "align", "spacing"),
            LINE_STYLE = List.of("stroke", "opacity", "width", "dashed", "pattern"), HEAD_STYLE = List.of("headLength", "headWidth"),
            AREA_STYLE = List.of("fill", "fill2", "hatch", "shadow", "corner");
    /** Style of newly drawn objects. */
    static Fig base = new Fig(Kind.RECT);

    static {
        base.decodeStyle(Settings.PREFS.get("figure", ""));
    }

    /** Names of the style properties that mean something for this kind of object. */
    java.util.Set<String> styleNames() {
        java.util.Set<String> s = new java.util.LinkedHashSet<>();
        if (kind != Kind.IMAGE && kind != Kind.TEXT && kind != Kind.PLUS) s.addAll(LINE_STYLE);
        if (kind == Kind.TEXT || kind == Kind.TABLE || kind == Kind.CALLOUT || kind == Kind.BRACKETS || kind == Kind.PLUS) s.addAll(TEXT_STYLE);
        if (!boxLike() && kind != Kind.POLYGON && kind != Kind.DELOC) s.addAll(HEAD_STYLE);
        if (kind == Kind.RECT || kind == Kind.ROUNDRECT || kind == Kind.ELLIPSE || kind == Kind.POLYGON || kind == Kind.TABLE || kind == Kind.CALLOUT) s.addAll(AREA_STYLE);
        return s;
    }

    /** Takes over the given style properties of another object. */
    void copyStyle(Fig o, java.util.Collection<String> names) {
        for (String n : names) set(n, o.get(n));
        restyle(names);
        if (kind == Kind.TEXT || kind == Kind.TABLE) Painter.fitText(this);
    }

    /** Gives the whole text the named properties of the figure, also where parts of it had their own. */
    void restyle(java.util.Collection<String> names) {
        spans = restyle(spans, names, kind == Kind.BRACKETS ? Slot.SMALL : 1);
        aboveSpans = restyle(aboveSpans, names, Slot.SMALL);
        belowSpans = restyle(belowSpans, names, Slot.SMALL);
    }

    private List<Rich.Span> restyle(List<Rich.Span> l, java.util.Collection<String> names, double scale) {
        return l.isEmpty() ? l : l.stream().map(s -> {
            Rich.Mark m = s.mark();
            for (String n : names)
                m = switch (n) {
                    case "family" -> m.family(family);
                    case "fontSize" -> m.size(fontSize * scale);
                    case "bold" -> m.bold(bold);
                    case "italic" -> m.italic(italic);
                    case "underline" -> m.underline(underline);
                    case "strike" -> m.strike(strike);
                    case "stroke" -> m.color(stroke);
                    default -> m;
                };
            return new Rich.Span(s.length(), m);
        }).toList();
    }

    /** Sets one property of the look for the whole text. */
    void style(String name, Object v) {
        set(name, v);
        restyle(List.of(name));
    }

    static void saveBase() {
        Settings.PREFS.put("figure", base.encodeStyle(AREA_STYLE) + base.encodeStyle(LINE_STYLE) + base.encodeStyle(TEXT_STYLE) + base.encodeStyle(HEAD_STYLE));
    }

    Object get(String name) {
        try {
            return Fig.class.getDeclaredField(name).get(this);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    void set(String name, Object v) {
        try {
            Fig.class.getDeclaredField(name).set(this, v);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    String encodeStyle(java.util.Collection<String> names) {
        StringBuilder b = new StringBuilder();
        for (String n : names) {
            Object v = get(n);
            b.append(n).append('=').append(v == null ? "" : v instanceof Color c ? "#" + Integer.toHexString(c.getRGB() & 0xFFFFFF | 0x1000000).substring(1)
                    : v.toString().replaceAll("[;=]", " ")).append(';');
        }
        return b.toString();
    }

    /** Applies an encoded style; returns the names it contained. Damaged entries are skipped. */
    java.util.Set<String> decodeStyle(String s) {
        java.util.Set<String> done = new java.util.LinkedHashSet<>();
        for (String e : s.split(";")) {
            int i = e.indexOf('=');
            if (i < 1) continue;
            String n = e.substring(0, i), v = e.substring(i + 1);
            if (!TEXT_STYLE.contains(n) && !LINE_STYLE.contains(n) && !AREA_STYLE.contains(n) && !HEAD_STYLE.contains(n)) continue;
            try {
                Class<?> t = Fig.class.getDeclaredField(n).getType();
                set(n, t == Color.class ? (v.isEmpty() ? null : Color.decode(v)) : t == double.class ? (Object) Double.parseDouble(v)
                        : t == int.class ? (Object) Integer.parseInt(v) : t == boolean.class ? (Object) Boolean.parseBoolean(v) : v);
                done.add(n);
            } catch (NumberFormatException | NoSuchFieldException x) {
                // keep what was there
            }
        }
        return done;
    }

    transient java.awt.image.BufferedImage decoded;
    transient boolean sel;

    Fig(Kind kind, double... xy) {
        this.kind = kind;
        for (int i = 0; i + 1 < xy.length; i += 2) pts.add(new Point2D.Double(xy[i], xy[i + 1]));
    }

    boolean boxLike() {
        return switch (kind) {
            case RECT, ROUNDRECT, ELLIPSE, TEXT, PLUS, BRACKETS, IMAGE, TABLE, CALLOUT -> true;
            default -> false;
        };
    }

    Fig copy() {
        Fig f = new Fig(kind);
        for (var p : pts) f.pts.add(new Point2D.Double(p.x, p.y));
        f.head = head;
        f.bracket = bracket;
        f.angle = angle;
        f.stroke = stroke;
        f.fill = fill;
        f.width = width;
        f.dashed = dashed;
        f.pattern = pattern;
        f.text = text;
        f.spans = spans;
        f.wrap = wrap;
        f.above = above;
        f.aboveSpans = aboveSpans;
        f.belowSpans = belowSpans;
        f.noteAlign = noteAlign;
        f.noteSpacing = noteSpacing;
        f.below = below;
        f.fontSize = fontSize;
        f.bold = bold;
        f.italic = italic;
        f.formula = formula;
        f.image = image;
        f.family = family;
        f.underline = underline;
        f.strike = strike;
        f.align = align;
        f.spacing = spacing;
        f.opacity = opacity;
        f.fill2 = fill2;
        f.hatch = hatch;
        f.shadow = shadow;
        f.framed = framed;
        f.header = header;
        f.corner = corner;
        f.headLength = headLength;
        f.headWidth = headWidth;
        f.gid = gid;
        f.on = on;
        f.decoded = decoded;
        f.sel = sel;
        return f;
    }

    /** Unrotated frame of a box-like figure. */
    Rectangle2D.Double frame() {
        double x0 = 1e9, y0 = 1e9, x1 = -1e9, y1 = -1e9;
        for (var p : kind == Kind.CALLOUT && pts.size() > 2 ? pts.subList(0, 2) : pts) {
            x0 = Math.min(x0, p.x);
            y0 = Math.min(y0, p.y);
            x1 = Math.max(x1, p.x);
            y1 = Math.max(y1, p.y);
        }
        return new Rectangle2D.Double(x0, y0, x1 - x0, y1 - y0);
    }

    Rectangle2D bounds() {
        if (boxLike()) {
            Rectangle2D.Double r = frame();
            return AffineTransform.getRotateInstance(angle, r.getCenterX(), r.getCenterY())
                    .createTransformedShape(r).getBounds2D();
        }
        return path().getBounds2D();
    }

    /** Geometry of the figure, without arrow heads. */
    java.awt.Shape path() {
        Rectangle2D.Double r = frame();
        java.awt.Shape s;
        switch (kind) {
            case ROUNDRECT -> {
                double c = Math.min(r.width, r.height) * corner * 2;
                s = new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, c, c);
            }
            case ELLIPSE -> s = new Ellipse2D.Double(r.x, r.y, r.width, r.height);
            case RECT, TEXT, PLUS, BRACKETS, IMAGE, TABLE -> s = r;
            case CALLOUT -> {
                double c = Math.min(r.width, r.height) * corner * 2;
                Area a = new Area(new RoundRectangle2D.Double(r.x, r.y, r.width, r.height, c, c));
                if (pts.size() > 2) {
                    var t = pts.get(2);
                    double dx = t.x - r.getCenterX(), dy = t.y - r.getCenterY(), d = Math.max(1e-6, Math.hypot(dx, dy)), w = Math.min(r.width, r.height) * 0.18;
                    Path2D.Double q = new Path2D.Double();
                    q.moveTo(r.getCenterX() - dy / d * w, r.getCenterY() + dx / d * w);
                    q.lineTo(t.x, t.y);
                    q.lineTo(r.getCenterX() + dy / d * w, r.getCenterY() - dx / d * w);
                    q.closePath();
                    a.add(new Area(q));
                }
                s = a;
            }
            case DELOC -> s = delocalised();
            case ARC -> s = arc();
            case CURVE -> s = smooth();
            default -> {
                Path2D.Double p = new Path2D.Double();
                for (int i = 0; i < pts.size(); i++) {
                    if (i == 0) p.moveTo(pts.get(0).x, pts.get(0).y);
                    else p.lineTo(pts.get(i).x, pts.get(i).y);
                }
                if (kind == Kind.POLYGON && pts.size() > 2) p.closePath();
                return p;
            }
        }
        if (boxLike() && angle != 0)
            return AffineTransform.getRotateInstance(angle, r.getCenterX(), r.getCenterY()).createTransformedShape(s);
        return s;
    }

    /** Height of an arc relative to its chord; negative on the other side, 0.5 is a half circle. */
    double bend() {
        var a = pts.get(0);
        var b = pts.get(1);
        double dx = b.x - a.x, dy = b.y - a.y, l = dx * dx + dy * dy;
        if (pts.size() < 3 || l < 1e-9) return 0;
        return ((pts.get(2).x - (a.x + b.x) / 2) * dy - (pts.get(2).y - (a.y + b.y) / 2) * dx) / l;
    }

    void setBend(double k) {
        var a = pts.get(0);
        var b = pts.get(1);
        while (pts.size() < 3) pts.add(new Point2D.Double());
        pts.get(2).setLocation((a.x + b.x) / 2 + (b.y - a.y) * k, (a.y + b.y) / 2 - (b.x - a.x) * k);
    }

    /** A circle inside a ring, or a curve running along a chain of atoms. */
    private java.awt.Shape delocalised() {
        if (on == null || on.size() < 2) return new Path2D.Double();
        int n = on.size();
        double cx = 0, cy = 0;
        for (Atom a : on) {
            cx += a.x / n;
            cy += a.y / n;
        }
        boolean closed = n > 2 && on.get(0).bonds.stream().anyMatch(b -> b.other(on.get(0)) == on.get(n - 1));
        if (closed) {
            double r = 1e9;
            for (int i = 0; i < n; i++) {
                Atom a = on.get(i), b = on.get((i + 1) % n);
                r = Math.min(r, Line2D.ptSegDist(a.x, a.y, b.x, b.y, cx, cy));
            }
            r *= 0.68;
            return new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r);
        }
        // Offset towards the inner side of the bend.
        Fig f = new Fig(Kind.CURVE);
        double side = 0, d = Look.of(on.get(0)).gap * 1.15;
        for (int i = 1; i + 1 < n; i++) side += Template.cross(on.get(i - 1), on.get(i), on.get(i + 1));
        side = side >= 0 ? 1 : -1;
        for (int i = 0; i < n; i++) {
            Atom a = on.get(Math.max(0, i - 1)), b = on.get(Math.min(n - 1, i + 1));
            double l = Math.max(1e-6, Math.hypot(b.x - a.x, b.y - a.y));
            // The curve ends before it would run into a letter.
            double cut = (i == 0 || i == n - 1) && Painter.visible(on.get(i)) ? l * 0.45 * (i == 0 ? 1 : -1) : 0;
            f.pts.add(new Point2D.Double(on.get(i).x + (b.x - a.x) / l * cut - (b.y - a.y) / l * d * side, on.get(i).y + (b.y - a.y) / l * cut + (b.x - a.x) / l * d * side));
        }
        return f.smooth();
    }

    /** Arc from pts[0] to pts[1] through pts[2]. */
    private java.awt.Shape arc() {
        Path2D.Double p = new Path2D.Double();
        var a = pts.get(0);
        var b = pts.get(1);
        p.moveTo(a.x, a.y);
        if (pts.size() < 3) {
            p.lineTo(b.x, b.y);
            return p;
        }
        var m = pts.get(2);
        double d = 2 * (a.x * (m.y - b.y) + m.x * (b.y - a.y) + b.x * (a.y - m.y));
        if (Math.abs(d) < 1e-6) {
            p.lineTo(b.x, b.y);
            return p;
        }
        double a2 = a.x * a.x + a.y * a.y, m2 = m.x * m.x + m.y * m.y, b2 = b.x * b.x + b.y * b.y;
        double cx = (a2 * (m.y - b.y) + m2 * (b.y - a.y) + b2 * (a.y - m.y)) / d;
        double cy = (a2 * (b.x - m.x) + m2 * (a.x - b.x) + b2 * (m.x - a.x)) / d;
        double rad = Math.hypot(a.x - cx, a.y - cy);
        double t0 = Math.atan2(a.y - cy, a.x - cx);
        double tm = norm(Math.atan2(m.y - cy, m.x - cx) - t0);
        double t1 = norm(Math.atan2(b.y - cy, b.x - cx) - t0);
        double sweep = tm <= t1 ? t1 : t1 - 2 * Math.PI;
        int n = 48;
        for (int i = 1; i <= n; i++) {
            double t = t0 + sweep * i / n;
            p.lineTo(cx + rad * Math.cos(t), cy + rad * Math.sin(t));
        }
        return p;
    }

    private static double norm(double t) {
        t %= 2 * Math.PI;
        return t < 0 ? t + 2 * Math.PI : t;
    }

    /** Smooth curve through all points (Catmull-Rom). */
    private java.awt.Shape smooth() {
        Path2D.Double p = new Path2D.Double();
        int n = pts.size();
        for (int i = 0; i < n; i++) {
            var c = pts.get(i);
            if (i == 0) {
                p.moveTo(c.x, c.y);
                continue;
            }
            var p0 = pts.get(Math.max(0, i - 2));
            var p1 = pts.get(i - 1);
            var p3 = pts.get(Math.min(n - 1, i + 1));
            p.curveTo(p1.x + (c.x - p0.x) / 6, p1.y + (c.y - p0.y) / 6,
                    c.x - (p3.x - p1.x) / 6, c.y - (p3.y - p1.y) / 6, c.x, c.y);
        }
        return p;
    }

    boolean hit(double x, double y, double tol) {
        if (boxLike() && (kind == Kind.TEXT || kind == Kind.IMAGE || kind == Kind.PLUS || kind == Kind.TABLE || kind == Kind.CALLOUT || fill != null))
            return path().contains(x, y);
        if (kind == Kind.POLYGON && fill != null && path().contains(x, y)) return true;
        double[] c = new double[6];
        double px = 0, py = 0, sx = 0, sy = 0;
        for (PathIterator it = path().getPathIterator(null, 0.05); !it.isDone(); it.next()) {
            int t = it.currentSegment(c);
            if (t == PathIterator.SEG_MOVETO) {
                sx = c[0];
                sy = c[1];
            } else {
                double qx = t == PathIterator.SEG_CLOSE ? sx : c[0], qy = t == PathIterator.SEG_CLOSE ? sy : c[1];
                if (Line2D.ptSegDist(px, py, qx, qy, x, y) < tol) return true;
                c[0] = qx;
                c[1] = qy;
            }
            px = c[0];
            py = c[1];
        }
        return false;
    }

    /** Applies a similarity transform given as a point mapping. */
    void transform(AffineTransform t) {
        if (boxLike()) {
            Rectangle2D.Double r = frame();
            Point2D c = t.transform(new Point2D.Double(r.getCenterX(), r.getCenterY()), null);
            double sx = Math.hypot(t.getScaleX(), t.getShearY()), sy = Math.hypot(t.getShearX(), t.getScaleY());
            double rot = Math.atan2(t.getShearY(), t.getScaleX());
            if (t.getDeterminant() < 0) {
                // Mirrored: text must stay readable, so only the tilt is mirrored.
                angle = -angle + (Math.abs(t.getShearY()) < 1e-9 ? 0 : 2 * Math.atan2(t.getShearY(), Math.abs(t.getScaleX())));
            } else {
                angle += rot;
            }
            double w = r.width * sx / 2, h = r.height * sy / 2;
            pts.get(0).setLocation(c.getX() - w, c.getY() - h);
            pts.get(1).setLocation(c.getX() + w, c.getY() + h);
            if (pts.size() > 2) t.transform(pts.get(2), pts.get(2));
            if (kind == Kind.TEXT || kind == Kind.PLUS) {
                double k = Math.sqrt(sx * sy);
                fontSize *= k;
                wrap *= k;
                if (Math.abs(k - 1) > 1e-12) spans = spans.stream().map(s -> new Rich.Span(s.length(), s.mark().size(s.mark().size() * k))).toList();
            }
        } else {
            for (var p : pts) t.transform(p, p);
        }
    }
}
