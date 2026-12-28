package molboard;

import java.awt.Color;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/** Ready-made drawings: orbitals, projections, diagrams. Built from ordinary objects, so everything stays editable. */
final class Shapes {
    static final Map<String, Supplier<Page>> ALL = new LinkedHashMap<>();
    private static final Color PLUS = new Color(0x7FB7D9), MINUS = new Color(0xF2B48A);

    static {
        ALL.put("s orbital", () -> lobes(new double[][]{}, true));
        ALL.put("p orbital", () -> lobes(new double[][]{{-90, 12, 1}, {90, 12, 0}}, false));
        ALL.put("sp hybrid", () -> lobes(new double[][]{{0, 15, 1}, {180, 6, 0}}, false));
        ALL.put("sp² hybrids", () -> lobes(new double[][]{{-90, 13, 1}, {30, 13, 1}, {150, 13, 1}}, false));
        ALL.put("d orbital", () -> lobes(new double[][]{{-45, 12, 1}, {45, 12, 0}, {135, 12, 1}, {225, 12, 0}}, false));
        ALL.put("Newman, staggered", () -> newman(60));
        ALL.put("Newman, eclipsed", () -> newman(16));
        ALL.put("Chair cyclohexane", Shapes::chair);
        ALL.put("Fischer projection", Shapes::fischer);
        ALL.put("Energy profile", Shapes::energy);
        ALL.put("Energy levels", Shapes::levels);
        ALL.put("Coordinate axes", Shapes::axes);
    }

    private static Fig fig(Page p, Fig.Kind k, double... xy) {
        Fig f = new Fig(k, xy);
        f.gid = 1;
        p.figs.add(f);
        return f;
    }

    private static Fig text(Page p, String s, double cx, double cy, double size) {
        Fig f = fig(p, Fig.Kind.TEXT, 0, 0, 1, 1);
        f.text = s;
        f.fontSize = size;
        Painter.fitText(f);
        var r = f.frame();
        f.transform(java.awt.geom.AffineTransform.getTranslateInstance(cx - r.width / 2, cy - r.height / 2));
        return f;
    }

    private static Page lobes(double[][] l, boolean sphere) {
        Page p = new Page();
        for (double[] o : l) {
            double t = Math.toRadians(o[0]), c = Math.cos(t), s = Math.sin(t), L = o[1], w = L * 0.3;
            // Teardrop as a polygon: narrow at the nucleus, round at the far end.
            Fig f = fig(p, Fig.Kind.POLYGON);
            for (int i = 0; i < 48; i++) {
                double u = 2 * Math.PI * i / 48, x = L * (1 - Math.cos(u)) / 2, y = w * Math.sin(u) * Math.pow(Math.sin(u / 2), 1.4) * 1.25;
                f.pts.add(new java.awt.geom.Point2D.Double(x * c - y * s, x * s + y * c));
            }
            f.fill = o[2] > 0 ? PLUS : MINUS;
            f.opacity = 0.85;
        }
        if (sphere) {
            Fig f = fig(p, Fig.Kind.ELLIPSE, -6, -6, 6, 6);
            f.fill = Color.WHITE;
            f.fill2 = PLUS;
        }
        return p;
    }

    private static Page newman(double turn) {
        Page p = new Page();
        double r = 6, R = 11;
        for (int i = 0; i < 3; i++) {
            double t = Math.toRadians(-90 + 120 * i + turn);
            fig(p, Fig.Kind.LINE, r * Math.cos(t), r * Math.sin(t), R * Math.cos(t), R * Math.sin(t));
            text(p, "H", (R + 2.5) * Math.cos(t), (R + 2.5) * Math.sin(t), 4);
        }
        fig(p, Fig.Kind.ELLIPSE, -r, -r, r, r).fill = Color.WHITE;
        for (int i = 0; i < 3; i++) {
            double t = Math.toRadians(-90 + 120 * i);
            fig(p, Fig.Kind.LINE, 0, 0, R * Math.cos(t), R * Math.sin(t));
            text(p, "H", (R + 2.5) * Math.cos(t), (R + 2.5) * Math.sin(t), 4);
        }
        return p;
    }

    private static Page chair() {
        Page p = new Page();
        double k = Look.base.bond;
        // Two sets of three parallel bonds.
        double[][] c = {{0, 1.0}, {0.55, 0.17}, {1.52, 0.42}, {2.35, 0.0}, {1.80, 0.83}, {0.83, 0.58}};
        for (double[] q : c) p.addAtom(new Atom("C", q[0] * k * 1.1, q[1] * k * 1.1));
        for (int i = 0; i < 6; i++) p.addBond(p.atoms.get(i), p.atoms.get((i + 1) % 6), 1);
        return p;
    }

    private static Page fischer() {
        Page p = new Page();
        double k = Look.base.bond * 1.3;
        String[][] row = {{"H", "OH"}, {"OH", "H"}, {"H", "OH"}};
        Atom prev = label(p, "CHO", 0, 0);
        for (int i = 0; i < row.length; i++) {
            Atom c = p.addAtom(new Atom("C", 0, (i + 1) * k));
            p.addBond(prev, c, 1);
            p.addBond(c, label(p, row[i][0], -k, (i + 1) * k), 1);
            p.addBond(c, label(p, row[i][1], k, (i + 1) * k), 1);
            prev = c;
        }
        p.addBond(prev, label(p, "CH2OH", 0, (row.length + 1) * k), 1);
        return p;
    }

    private static Atom label(Page p, String s, double x, double y) {
        Atom a = p.addAtom(new Atom(s, x, y));
        a.label = !Elements.isElement(s);
        return a;
    }

    private static Page energy() {
        Page p = new Page();
        fig(p, Fig.Kind.LINE, 0, 50, 0, 0).head = Fig.Head.END;
        fig(p, Fig.Kind.LINE, 0, 50, 75, 50).head = Fig.Head.END;
        Fig c = fig(p, Fig.Kind.CURVE);
        for (int x = 4; x <= 70; x += 3) {
            double y = x < 8 ? 34 : x < 32 ? 9 + 25 * (1 + Math.cos(Math.PI * (x - 8) / 24)) / 2 : x < 60 ? 44 - 35 * (1 + Math.cos(Math.PI * (x - 32) / 28)) / 2 : 44;
            c.pts.add(new java.awt.geom.Point2D.Double(x, y));
        }
        c.width = 0.5;
        c.stroke = Painter.ACCENT;
        for (double[] y : new double[][]{{34, 9, 32, 0}, {34, 44, 66, 1}}) {
            Fig a = fig(p, Fig.Kind.LINE, y[2], y[0], y[2], y[1]);
            a.head = Fig.Head.BOTH;
            a.headLength = a.headWidth = 0.7;
            text(p, y[3] == 0 ? "E_{a}" : "ΔH", y[2] + 5, (y[0] + y[1]) / 2, 4);
        }
        Fig d = fig(p, Fig.Kind.LINE, 13, 34, 70, 34);
        d.dashed = true;
        text(p, "E", -4, 3, 4.5);
        text(p, "Reaction coordinate", 55, 54, 3.5);
        text(p, "‡", 32, 4, 4.5);
        return p;
    }

    private static Page levels() {
        Page p = new Page();
        double[][] l = {{0, 20}, {40, 20}, {20, 5}, {20, 35}};
        String[] n = {"1s", "1s", "σ*", "σ"};
        for (int i = 0; i < 4; i++) {
            fig(p, Fig.Kind.LINE, l[i][0], l[i][1], l[i][0] + 12, l[i][1]).width = 0.6;
            text(p, n[i], i == 0 ? l[i][0] - 4 : i == 1 ? l[i][0] + 16 : l[i][0] + 6, l[i][1] + (i == 2 ? -4 : i == 3 ? 7 : 0), 4);
        }
        for (double[] d : new double[][]{{12, 20, 20, 5}, {12, 20, 20, 35}, {32, 5, 40, 20}, {32, 35, 40, 20}}) fig(p, Fig.Kind.LINE, d).dashed = true;
        for (double[] e : new double[][]{{6, 20, 1}, {46, 20, -1}, {24.5, 35, 1}, {27.5, 35, -1}}) {
            Fig a = fig(p, Fig.Kind.LINE, e[0], e[1] + 4 * e[2], e[0], e[1] - 4 * e[2]);
            a.head = Fig.Head.HALF;
            a.headLength = a.headWidth = 0.7;
        }
        return p;
    }

    private static Page axes() {
        Page p = new Page();
        double[][] a = {{0, -16}, {16, 0}, {-10, 9}};
        String[] n = {"z", "y", "x"};
        for (int i = 0; i < 3; i++) {
            fig(p, Fig.Kind.LINE, 0, 0, a[i][0], a[i][1]).head = Fig.Head.END;
            text(p, n[i], a[i][0] * 1.17, a[i][1] * 1.17, 4).italic = true;
        }
        return p;
    }
}
