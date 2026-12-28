package molboard;

import java.awt.*;
import java.awt.geom.*;
import java.io.ByteArrayInputStream;
import java.util.*;
import java.util.List;

/** Draws a page. The graphics context is expected to be scaled to millimetres. */
final class Painter {
    Color ink = Color.BLACK, paper = Color.WHITE;
    /** Draw selection marks and valence warnings. */
    boolean screen;
    boolean aromaticCircles;
    /** R/S and E/Z labels to show, or null. */
    Map<Object, String> descriptors;
    static final Color ACCENT = new Color(0x0F8B8D), ERROR = new Color(0xD64545);

    /** Outline text and clearance boxes of one atom. */
    private static final class Label {
        final List<Shape> glyphs = new ArrayList<>();
        final List<Rectangle2D> boxes = new ArrayList<>();

        double size = Look.base.size;

        void add(Shape s) {
            glyphs.add(s);
            Rectangle2D r = s.getBounds2D();
            if (r.isEmpty()) return;
            double m = size * 0.1;
            boxes.add(new Rectangle2D.Double(r.getX() - m, r.getY() - m, r.getWidth() + 2 * m, r.getHeight() + 2 * m));
        }
    }

    void paint(Graphics2D g, Page p) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        p.place();
        for (Atom a : p.anchors) paintArea(g, p, a);
        for (Fig f : p.figs) paintFig(g, f);
        if (screen) paintSelection(g, p);
        Map<Atom, Label> labels = new IdentityHashMap<>();
        for (Atom a : p.atoms) labels.put(a, label(a));
        List<List<Atom>> circles = aromaticCircles ? p.aromaticRings() : List.of();
        for (int i = 0; i < p.bonds.size(); i++) {
            Bond b = p.bonds.get(i);
            if (b.length() < 1e-6) continue;
            boolean variable = b.a.group != null && !Chem.haptic(b.a) || b.b.group != null && !Chem.haptic(b.b);
            if (!variable && crossesEarlier(p, i)) {
                g.setColor(paper);
                g.setStroke(new BasicStroke((float) (Look.of(b).line * 7), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                double t = 0.2;
                g.draw(new Line2D.Double(b.a.x + (b.b.x - b.a.x) * t, b.a.y + (b.b.y - b.a.y) * t,
                        b.b.x + (b.a.x - b.b.x) * t, b.b.y + (b.a.y - b.b.y) * t));
            }
            boolean flat = false;
            for (Fig f : p.figs) if (f.on != null && f.on.contains(b.a) && f.on.contains(b.b)) flat = true;
            for (List<Atom> r : circles) if (r.contains(b.a) && r.contains(b.b)) flat = true;
            paintBond(g, p, b, labels.get(b.a), labels.get(b.b), flat);
        }
        for (List<Atom> r : circles) {
            double cx = r.stream().mapToDouble(a -> a.x).average().orElse(0), cy = r.stream().mapToDouble(a -> a.y).average().orElse(0);
            double rad = r.stream().mapToDouble(a -> a.dist(cx, cy)).min().orElse(0) * 0.6;
            g.setColor(ink);
            g.setStroke(new BasicStroke((float) Look.of(p.bondBetween(r.get(0), r.get(1))).line));
            g.draw(new Ellipse2D.Double(cx - rad, cy - rad, 2 * rad, 2 * rad));
        }
        for (Atom a : p.atoms) {
            g.setColor(colour(a));
            for (Shape s : labels.get(a).glyphs) g.fill(s);
            paintExtras(g, a);
            if (screen && Settings.showErrors && Elements.overloaded(a)) {
                g.setColor(ERROR);
                g.setStroke(new BasicStroke(0.3f));
                double fs = Look.of(a).size, w = fs * 0.5, y = a.y + fs * 0.6;
                Path2D z = new Path2D.Double();
                z.moveTo(a.x - w, y);
                for (int i = 1; i <= 6; i++) z.lineTo(a.x - w + w * i / 3, y + (i % 2 == 0 ? 0 : 0.6));
                g.draw(z);
            }
        }
        if (descriptors != null)
            for (Bond b : p.bonds) {
                String d = descriptors.get(b);
                if (d == null) continue;
                g.setColor(ACCENT);
                double nx = -(b.b.y - b.a.y) / b.length(), ny = (b.b.x - b.a.x) / b.length();
                g.fill(Text.centred(d, (b.a.x + b.b.x) / 2 + nx * 2.2, (b.a.y + b.b.y) / 2 + ny * 2.2, Look.of(b).size * 0.7, Font.ITALIC, false));
            }
    }

    private Color colour(Atom a) {
        if (a.color != null) return a.color;
        if (Look.of(a).colors && !a.label) {
            Color c = Settings.ELEMENT_COLORS.get(a.sym);
            if (c != null) return c;
        }
        return ink;
    }

    static boolean visible(Atom a) {
        if (a.group != null || a.show == 2) return false;
        return a.show == 1 || a.showValence || a.lonePairs > 0 || Look.of(a).carbons || a.label || !a.sym.equals("C") || a.bonds.isEmpty() || a.isotope > 0 || a.radical > 0 || Elements.charge(a) != 0
                || a.bonds.size() == 1 && Look.of(a).terminal;
    }

    private static Label label(Atom a) {
        Label l = new Label();
        if (!visible(a)) return l;
        Look k = Look.of(a);
        String fam = k.family;
        int st = k.style();
        double fs = l.size = k.size, base = a.y + fs * Text.CAP / 2;
        if (a.label) {
            double push = 0;
            for (Bond b : a.bonds) push += (b.other(a).x - a.x) / Math.max(1e-6, b.length());
            boolean left = a.hpos == Atom.H_LEFT || a.hpos != Atom.H_RIGHT && push > 0.3;
            String s = left ? Labels.reversed(a.sym) : a.sym;
            if (left) {
                // The head is the last token; its subscript, if any, hangs to its right.
                String head = a.sym.substring(0, Labels.headLength(a.sym));
                int at = s.equals(a.sym) && s.length() > 2 && !Labels.markup(s).contains("^") ? s.length() - 1 : Math.max(0, s.lastIndexOf(head));
                double hw = Text.width(s.substring(at, Math.min(s.length(), at + head.length())), fs, fam, st, false);
                l.add(Text.at(Labels.markup(s), a.x - Text.width(s.substring(0, at), fs, fam, st, true) - hw / 2, base, fs, fam, st, true));
            } else {
                double hw = Text.width(s.substring(0, Labels.headLength(s)), fs, fam, st, false);
                l.add(Text.at(Labels.markup(s), a.x - hw / 2, base, fs, fam, st, true));
            }
            return l;
        }
        double w = Text.width(a.sym, fs, fam, st, false), x0 = a.x - w / 2, x1 = a.x + w / 2, atSymbol = x1;
        l.add(Text.at(a.sym, x0, base, fs, fam, st, false));
        int h = k.hydrogens ? Elements.hydrogens(a) : 0, q = Elements.charge(a), side = Atom.H_RIGHT;
        if (h > 0) {
            String hs = h == 1 ? "H" : "H" + h;
            double hw = Text.width(hs, fs, fam, st, true), one = Text.width("H", fs, fam, st, false);
            side = a.hpos != Atom.H_AUTO ? a.hpos : hydrogenSide(a);
            switch (side) {
                case Atom.H_LEFT -> {
                    x0 -= hw;
                    l.add(Text.at(hs, x0, base, fs, fam, st, true));
                }
                case Atom.H_UP -> l.add(Text.at(hs, a.x - one / 2, base - fs * 0.92, fs, fam, st, true));
                case Atom.H_DOWN -> l.add(Text.at(hs, a.x - one / 2, base + fs * 0.92, fs, fam, st, true));
                default -> {
                    l.add(Text.at(hs, x1, base, fs, fam, st, true));
                    x1 += hw;
                }
            }
        }
        String sup = a.showValence ? roman(Elements.bondSum(a) + Elements.hydrogens(a)) : "";
        if (q != 0) sup += (Math.abs(q) == 1 ? "" : String.valueOf(Math.abs(q))) + (q > 0 ? "+" : "\u2212");
        if (!sup.isEmpty())
            l.add(Text.at(sup, (a.chargeAtSymbol ? atSymbol : x1) + fs * (a.lonePairs == 0 ? 0.03 : k.pairLines ? 0.42 : 0.3), base - fs * (a.chargeAtSymbol && side == Atom.H_RIGHT && h > 0 ? 0.62 : 0.4), fs * 0.72, fam, st, false));
        if (a.isotope > 0) {
            String s = String.valueOf(a.isotope);
            l.add(Text.at(s, x0 - Text.width(s, fs * 0.65, fam, st, false), base - fs * 0.4, fs * 0.65, fam, st, false));
        }
        double r = fs * 0.1;
        if (a.radical > 0) {
            double y = a.y - fs * 0.62;
            double[] at = a.radical == 1 ? new double[]{0} : new double[]{-fs * 0.17, fs * 0.17};
            for (double d : at)
                l.glyphs.add(a.radical == 2 ? new Ellipse2D.Double(a.x + d - r, y - r, 2 * r, 2 * r)
                        : new Ellipse2D.Double(a.x + d - r, y - r + (d > 0 ? -fs * 0.12 : 0), 2 * r, 2 * r));
        }
        if (a.lonePairs > 0) pairs(l, a, w / 2, h > 0 ? side : 0, fs, r * 0.8);
        return l;
    }

    /** Draws lone pairs on the sides of the symbol that are least occupied. */
    private static void pairs(Label l, Atom a, double half, int taken, double fs, double r) {
        double[][] dir = {{0, -1}, {0, 1}, {1, 0}, {-1, 0}};
        int[] hSide = {Atom.H_UP, Atom.H_DOWN, Atom.H_RIGHT, Atom.H_LEFT};
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
        double[] load = new double[4];
        for (int i = 0; i < 4; i++) {
            load[i] = hSide[i] == taken ? 5 : i == 0 && a.radical > 0 ? 4 : 0;
            for (Bond b : a.bonds) load[i] = Math.max(load[i], ((b.other(a).x - a.x) * dir[i][0] + (b.other(a).y - a.y) * dir[i][1]) / Math.max(1e-6, b.length()));
        }
        order.sort(Comparator.comparingDouble(i -> load[i] < 0.6 ? 0 : load[i]));
        for (int i : order.subList(0, Math.min(4, a.lonePairs))) {
            boolean line = Look.of(a).pairLines;
            double x = a.x + dir[i][0] * (half + fs * (line ? 0.3 : 0.2)), y = a.y + dir[i][1] * fs * (line ? 0.62 : 0.58);
            if (line) {
                double h = fs * 0.26, t = Math.max(Look.of(a).line, fs * 0.07) / 2, w = dir[i][1] != 0 ? h : t, v = dir[i][1] != 0 ? t : h;
                l.glyphs.add(new Rectangle2D.Double(x - w, y - v, 2 * w, 2 * v));
                continue;
            }
            for (int s = -1; s <= 1; s += 2)
                l.glyphs.add(new Ellipse2D.Double(x + dir[i][1] * s * fs * 0.16 - r, y + dir[i][0] * s * fs * 0.16 - r, 2 * r, 2 * r));
        }
    }

    private static String roman(int n) {
        return n >= 0 && n < 9 ? new String[]{"0", "I", "II", "III", "IV", "V", "VI", "VII", "VIII"}[n] : String.valueOf(n);
    }

    /** Shading of the atoms a variable substituent may be attached to. */
    private void paintArea(Graphics2D g, Page p, Atom anchor) {
        if (Chem.haptic(anchor)) return;
        g.setColor(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 50));
        double w = Look.of(anchor.group.get(0)).bond * 0.55;
        g.setStroke(new BasicStroke((float) w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Area a = new Area();
        for (Atom x : anchor.group) a.add(new Area(new Ellipse2D.Double(x.x - w / 2, x.y - w / 2, w, w)));
        for (Bond b : p.bonds) if (anchor.group.contains(b.a) && anchor.group.contains(b.b)) a.add(new Area(g.getStroke().createStrokedShape(new Line2D.Double(b.a.x, b.a.y, b.b.x, b.b.y))));
        g.fill(a);
    }

    /** Where implicit hydrogens collide least with bonds. */
    static int hydrogenSide(Atom a) {
        if (a.bonds.isEmpty()) return Set.of("O", "S", "Se", "Te", "F", "Cl", "Br", "I").contains(a.sym) && Elements.charge(a) == 0 ? Atom.H_LEFT : Atom.H_RIGHT;
        int[] side = {Atom.H_RIGHT, Atom.H_LEFT, Atom.H_DOWN, Atom.H_UP};
        double[][] dir = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        double best = 9;
        int pick = Atom.H_RIGHT;
        for (int i = 0; i < 4; i++) {
            double s = -1;
            for (Bond b : a.bonds) {
                Atom o = b.other(a);
                s = Math.max(s, ((o.x - a.x) * dir[i][0] + (o.y - a.y) * dir[i][1]) / Math.max(1e-6, b.length()));
            }
            if (s < 0.3) return side[i];
            if (s < best) {
                best = s;
                pick = side[i];
            }
        }
        return pick;
    }

    private void paintExtras(Graphics2D g, Atom a) {
        String d = descriptors == null ? null : descriptors.get(a);
        if (a.number.isEmpty() && a.map == 0 && d == null) return;
        Look k = Look.of(a);
        double t = Ops.newBondAngle(a), r = k.size * (visible(a) ? 1.1 : 0.62), fs = k.size * k.index;
        String s = a.number + (a.map > 0 ? "[" + a.map + "]" : "");
        if (!s.isEmpty()) {
            g.setColor(a.color != null ? a.color : ACCENT);
            g.fill(Text.centred(s, a.x + r * Math.cos(t) + a.numberX, a.y + r * Math.sin(t) + a.numberY, fs, k.family, k.style(), false));
            r += fs * 1.2;
        }
        if (d != null) {
            g.setColor(ACCENT);
            g.fill(Text.centred("(" + d + ")", a.x + r * Math.cos(t), a.y + r * Math.sin(t), fs, Font.ITALIC, false));
        }
    }

    private static boolean crossesEarlier(Page p, int i) {
        Bond b = p.bonds.get(i);
        for (int j = 0; j < i; j++) {
            Bond c = p.bonds.get(j);
            if (c.a == b.a || c.a == b.b || c.b == b.a || c.b == b.b) continue;
            if (Line2D.linesIntersect(b.a.x, b.a.y, b.b.x, b.b.y, c.a.x, c.a.y, c.b.x, c.b.y)) return true;
        }
        return false;
    }

    /** Fraction of the segment hidden by the label at its start. */
    private static double hidden(Label l, double x0, double y0, double x1, double y1) {
        double out = 0;
        for (Rectangle2D r : l.boxes) {
            double lo = 0, hi = 1, dx = x1 - x0, dy = y1 - y0;
            double[][] c = {{-dx, x0 - r.getMinX()}, {dx, r.getMaxX() - x0}, {-dy, y0 - r.getMinY()}, {dy, r.getMaxY() - y0}};
            boolean miss = false;
            for (double[] e : c) {
                if (Math.abs(e[0]) < 1e-12) miss |= e[1] < 0;
                else if (e[0] < 0) lo = Math.max(lo, e[1] / e[0]);
                else hi = Math.min(hi, e[1] / e[0]);
            }
            if (!miss && lo < hi && lo < 0.5) out = Math.max(out, hi);
        }
        return Math.min(out, 0.9);
    }

    private static Line2D.Double clip(Label la, Label lb, double x0, double y0, double x1, double y1) {
        double s = hidden(la, x0, y0, x1, y1), e = hidden(lb, x1, y1, x0, y0);
        if (s + e > 0.95) s = e = 0.45;
        return new Line2D.Double(x0 + (x1 - x0) * s, y0 + (y1 - y0) * s, x1 + (x0 - x1) * e, y1 + (y0 - y1) * e);
    }

    /** +1 or -1 for a side, 0 for a symmetric double bond. */
    static int doubleSide(Page p, Bond b) {
        if (b.side == Bond.SIDE_LEFT) return 1;
        if (b.side == Bond.SIDE_RIGHT) return -1;
        if (b.side == Bond.SIDE_CENTER) return 0;
        List<Atom> best = null;
        int most = -1;
        for (List<Atom> r : p.rings()) {
            if (r.size() > 8 || !r.contains(b.a) || !r.contains(b.b)) continue;
            int d = 0;
            for (int i = 0; i < r.size(); i++) {
                Bond e = p.bondBetween(r.get(i), r.get((i + 1) % r.size()));
                if (e != null && e.order == 2) d++;
            }
            if (d > most) {
                most = d;
                best = r;
            }
        }
        double s = 0;
        if (best != null) {
            for (Atom a : best) s += Template.cross(b.a, b.b, a);
            return s >= 0 ? 1 : -1;
        }
        for (Atom n : new Atom[]{b.a, b.b})
            for (Bond e : n.bonds) if (e != b) s += Math.signum(Math.round(Template.cross(b.a, b.b, e.other(n)) * 1e6));
        if (s != 0) return s > 0 ? 1 : -1;
        return b.a.bonds.size() == 1 || b.b.bonds.size() == 1 ? 0 : 1;
    }

    private void paintBond(Graphics2D g, Page p, Bond b, Label la, Label lb, boolean flat) {
        Look k = Look.of(b);
        double lw = k.line, len = b.length();
        double ux = (b.b.x - b.a.x) / len, uy = (b.b.y - b.a.y) / len, nx = -uy, ny = ux;
        Line2D.Double m = clip(la, lb, b.a.x, b.a.y, b.b.x, b.b.y);
        g.setColor(b.color != null ? b.color : ink);
        BasicStroke pen = new BasicStroke((float) lw, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        g.setStroke(pen);
        if (!b.query.isEmpty()) {
            // Outside the ring, just far enough to clear the bond.
            String q = Search.mark(b.query);
            double fs = k.size * 0.6, off = (Math.abs(nx) * Text.width(q, fs, Font.ITALIC, false) + Math.abs(ny) * fs * Text.CAP) / 2 + k.size * 0.25;
            if (doubleSide(p, b) >= 0) off = -off;
            g.fill(Text.centred(q, (b.a.x + b.b.x) / 2 + nx * off, (b.a.y + b.b.y) / 2 + ny * off, fs, Font.ITALIC, false));
        }
        double L = Math.min(len, k.bond), d = Math.min(k.gap, len * 0.4), half = Math.min(k.wedge / 2, len * 0.3);
        double mlen = Math.hypot(m.x2 - m.x1, m.y2 - m.y1);
        switch (b.style) {
            case UP -> {
                Path2D w = new Path2D.Double();
                w.moveTo(m.x1, m.y1);
                w.lineTo(m.x2 + nx * half, m.y2 + ny * half);
                w.lineTo(m.x2 - nx * half, m.y2 - ny * half);
                w.closePath();
                g.fill(w);
            }
            case DOWN -> {
                int n = Math.max(2, Math.min(200, (int) Math.round(mlen / k.step)));
                g.setStroke(new BasicStroke((float) lw, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                for (int i = 0; i <= n; i++) {
                    double t = (double) i / n, h = Math.max(lw * 0.4, half * t), x = m.x1 + ux * mlen * t, y = m.y1 + uy * mlen * t;
                    g.draw(new Line2D.Double(x + nx * h, y + ny * h, x - nx * h, y - ny * h));
                }
            }
            case WAVY -> {
                Path2D w = new Path2D.Double();
                w.moveTo(m.x1, m.y1);
                int waves = Math.max(3, (int) Math.round(mlen / (L * 0.16))), n = waves * 8;
                for (int i = 1; i <= n; i++) {
                    double t = (double) i / n, h = half * 0.8 * Math.sin(Math.PI * waves * t);
                    w.lineTo(m.x1 + ux * mlen * t + nx * h, m.y1 + uy * mlen * t + ny * h);
                }
                g.draw(w);
            }
            case BOLD -> {
                g.setStroke(new BasicStroke((float) k.thick, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
                g.draw(m);
            }
            case HBOND -> {
                g.setStroke(new BasicStroke((float) (lw * 1.1), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10,
                        new float[]{(float) (lw * 2.2), (float) (lw * 2.2)}, 0));
                g.draw(m);
            }
            case COORD -> {
                g.draw(m);
                head(g, m.x2, m.y2, ux, uy, k.arrow);
            }
            case DASHED -> {
                g.setStroke(dashes(lw, 4));
                g.draw(m);
            }
            case DELOC -> {
                int side = doubleSide(p, b) < 0 ? -1 : 1;
                g.draw(m);
                g.setStroke(dashes(lw, 3));
                double sa = b.a.bonds.size() > 1 && la.boxes.isEmpty() ? k.trim : 0, sb = b.b.bonds.size() > 1 && lb.boxes.isEmpty() ? k.trim : 0;
                double ox = nx * d * side, oy = ny * d * side;
                g.draw(clip(la, lb, b.a.x + ox + ux * sa, b.a.y + oy + uy * sa, b.b.x + ox - ux * sb, b.b.y + oy - uy * sb));
            }
            default -> {
                if (b.order == 1 || flat) {
                    g.draw(m);
                } else if (b.order == 3) {
                    g.draw(m);
                    for (int s = -1; s <= 1; s += 2)
                        g.draw(clip(la, lb, b.a.x + nx * d * s, b.a.y + ny * d * s, b.b.x + nx * d * s, b.b.y + ny * d * s));
                } else {
                    int side = doubleSide(p, b);
                    if (side == 0) {
                        for (int s = -1; s <= 1; s += 2)
                            g.draw(clip(la, lb, b.a.x + nx * d * s / 2, b.a.y + ny * d * s / 2, b.b.x + nx * d * s / 2, b.b.y + ny * d * s / 2));
                    } else {
                        g.draw(m);
                        double sa = b.a.bonds.size() > 1 && la.boxes.isEmpty() ? Math.min(k.trim, len / 3) : 0, sb = b.b.bonds.size() > 1 && lb.boxes.isEmpty() ? Math.min(k.trim, len / 3) : 0;
                        double ox = nx * d * side, oy = ny * d * side;
                        g.draw(clip(la, lb, b.a.x + ox + ux * sa, b.a.y + oy + uy * sa, b.b.x + ox - ux * sb, b.b.y + oy - uy * sb));
                    }
                }
            }
        }
    }

    private static BasicStroke dashes(double lw, double n) {
        return new BasicStroke((float) lw, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{(float) (lw * n), (float) (lw * n * 0.7)}, 0);
    }

    /** Filled arrow head with its tip at (x, y). */
    private static void head(Graphics2D g, double x, double y, double ux, double uy, double size) {
        head(g, x, y, ux, uy, size, size * 0.36);
    }

    private static void head(Graphics2D g, double x, double y, double ux, double uy, double size, double w) {
        Path2D h = new Path2D.Double();
        h.moveTo(x, y);
        h.lineTo(x - ux * size - uy * w, y - uy * size + ux * w);
        h.lineTo(x - ux * size * 0.75, y - uy * size * 0.75);
        h.lineTo(x - ux * size + uy * w, y - uy * size - ux * w);
        h.closePath();
        g.fill(h);
    }

    /** Space between the text and the sides of a callout, relative to the font size. */
    static final double CALLOUT_PAD = 0.4;

    /** Sizes the frame of a text or table to its contents. */
    static void fitText(Fig f) {
        var p = f.pts.get(0);
        while (f.pts.size() < 2) f.pts.add(new Point2D.Double());
        if (f.kind == Fig.Kind.TABLE) {
            double[][] m = tableSize(f);
            double w = Arrays.stream(m[0]).sum(), h = Arrays.stream(m[1]).sum();
            f.pts.get(1).setLocation(Math.max(p.x + w, f.pts.get(1).x), Math.max(p.y + h, f.pts.get(1).y));
            return;
        }
        if (f.kind != Fig.Kind.TEXT) return;
        var l = Rich.layout(f, 0);
        f.pts.get(1).setLocation(p.x + (f.wrap > 0 ? f.wrap : Math.max(l.width, f.fontSize * 0.5)), p.y + l.height);
    }

    static String[][] cells(Fig f) {
        String[] rows = f.text.split("\n", -1);
        int n = 1;
        for (String r : rows) n = Math.max(n, r.split("\t", -1).length);
        String[][] c = new String[rows.length][n];
        for (int i = 0; i < rows.length; i++) {
            String[] r = rows[i].split("\t", -1);
            for (int k = 0; k < n; k++) c[i][k] = k < r.length ? r[k] : "";
        }
        return c;
    }

    /** Smallest column widths and row heights. */
    private static double[][] tableSize(Fig f) {
        String[][] c = cells(f);
        double[] w = new double[c[0].length], h = new double[c.length];
        Arrays.fill(w, f.fontSize * 2);
        Arrays.fill(h, f.fontSize * 1.7);
        for (int i = 0; i < c.length; i++)
            for (int k = 0; k < w.length; k++)
                w[k] = Math.max(w[k], Text.width(c[i][k], f.fontSize, f.family, style(f) | (i == 0 && f.header ? Font.BOLD : 0), f.formula) + f.fontSize);
        return new double[][]{w, h};
    }

    /** One line of text with its decoration, aligned inside [x, x + w]; y is the baseline. */
    private static void textLine(Graphics2D g, Fig f, String s, double x, double w, double y, int style) {
        double tw = Text.width(s, f.fontSize, f.family, style, f.formula);
        x += f.align == 1 ? (w - tw) / 2 : f.align == 2 ? w - tw : 0;
        g.fill(Text.at(s, x, y, f.fontSize, f.family, style, f.formula));
        double t = f.fontSize * 0.05;
        if (f.underline) g.fill(new Rectangle2D.Double(x, y + f.fontSize * 0.1, tw, t));
        if (f.strike) g.fill(new Rectangle2D.Double(x, y - f.fontSize * 0.28, tw, t));
    }

    /** Unpacked pictures, shared by all copies of an object in the undo history. */
    private static final Map<byte[], java.awt.image.BufferedImage> PICTURES = new WeakHashMap<>();

    private static synchronized java.awt.image.BufferedImage picture(byte[] data) {
        return PICTURES.computeIfAbsent(data, d -> {
            try {
                return javax.imageio.ImageIO.read(new ByteArrayInputStream(d));
            } catch (java.io.IOException e) {
                return null;
            }
        });
    }

    private static Color fade(Color c, double opacity) {
        return c == null || opacity >= 1 ? c : new Color(c.getRed(), c.getGreen(), c.getBlue(), (int) Math.round(c.getAlpha() * Math.max(0, opacity)));
    }

    /** Fills a shape plainly, with a gradient or with hatching. */
    private static void fill(Graphics2D g, Fig f, Shape s) {
        if (f.fill == null) return;
        Color c = fade(f.fill, f.opacity);
        Rectangle2D b = s.getBounds2D();
        if (f.hatch > 0) {
            Graphics2D h = (Graphics2D) g.create();
            h.clip(s);
            h.setColor(c);
            h.setStroke(new BasicStroke(0.2f));
            double n = b.getWidth() + b.getHeight(), x = b.getX(), y = b.getY();
            for (double d = 0; d < n; d += f.hatch == 4 ? 1.2 : 1.7) {
                if (f.hatch == 1 || f.hatch == 3) h.draw(new Line2D.Double(x + d, y, x + d - b.getHeight(), y + b.getHeight()));
                if (f.hatch == 2 || f.hatch == 3) h.draw(new Line2D.Double(b.getMaxX() - d, y, b.getMaxX() - d + b.getHeight(), y + b.getHeight()));
                if (f.hatch == 4 && d < b.getHeight()) h.draw(new Line2D.Double(x, y + d, b.getMaxX(), y + d));
            }
            h.dispose();
            return;
        }
        if (f.fill2 != null && b.getHeight() > 0)
            g.setPaint(new GradientPaint((float) b.getX(), (float) b.getY(), c, (float) b.getX(), (float) b.getMaxY(), fade(f.fill2, f.opacity)));
        else g.setColor(c);
        g.fill(s);
    }

    static int style(Fig f) {
        return (f.bold ? Font.BOLD : 0) | (f.italic ? Font.ITALIC : 0);
    }

    private void paintFig(Graphics2D g0, Fig f) {
        Graphics2D g = (Graphics2D) g0.create();
        Color line = fade(f.stroke != null ? f.stroke : ink, f.opacity);
        if (f.shadow && f.boxLike() && f.kind != Fig.Kind.TEXT && f.kind != Fig.Kind.PLUS && f.kind != Fig.Kind.BRACKETS) {
            g.setColor(new Color(0, 0, 0, 60));
            g.fill(AffineTransform.getTranslateInstance(1, 1).createTransformedShape(f.path()));
        }
        float w1 = (float) f.width;
        g.setStroke(f.dashed
                ? new BasicStroke(w1, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 10, switch (f.pattern) {
                    case 1 -> new float[]{w1 * 1.2f, w1 * 2.2f};
                    case 2 -> new float[]{w1 * 6, w1 * 2.5f, w1 * 1.2f, w1 * 2.5f};
                    default -> new float[]{w1 * 5, w1 * 3};
                }, 0)
                : new BasicStroke((float) f.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        Rectangle2D.Double r = f.frame();
        if (f.boxLike() && f.kind != Fig.Kind.RECT && f.kind != Fig.Kind.ROUNDRECT && f.kind != Fig.Kind.ELLIPSE && f.kind != Fig.Kind.CALLOUT)
            g.rotate(f.angle, r.getCenterX(), r.getCenterY());
        switch (f.kind) {
            case TEXT -> {
                double m = f.framed ? f.fontSize * 0.35 : 0;
                Rectangle2D.Double box = new Rectangle2D.Double(r.x - m, r.y - m, r.width + 2 * m, r.height + 2 * m);
                fill(g, f, box);
                g.setColor(line);
                if (f.framed) g.draw(box);
                Rich.layout(f, r.width).paint(g, r.x, r.y, c -> fade(c != null ? c : ink, f.opacity));
            }
            case TABLE -> {
                fill(g, f, r);
                double[][] m = tableSize(f);
                double kx = r.width / Arrays.stream(m[0]).sum(), ky = r.height / Arrays.stream(m[1]).sum(), pad = f.fontSize * 0.5;
                String[][] c = cells(f);
                g.setColor(line);
                double y = r.y;
                for (int i = 0; i < c.length; i++) {
                    double x = r.x, h = m[1][i] * ky;
                    if (i > 0) g.draw(new Line2D.Double(r.x, y, r.x + r.width, y));
                    for (int k = 0; k < c[i].length; k++) {
                        double w = m[0][k] * kx;
                        textLine(g, f, c[i][k], x + pad, w - 2 * pad, y + h / 2 + f.fontSize * Text.CAP / 2, style(f) | (i == 0 && f.header ? Font.BOLD : 0));
                        x += w;
                        if (i == 0 && k + 1 < c[i].length) g.draw(new Line2D.Double(x, r.y, x, r.y + r.height));
                    }
                    y += h;
                }
                if (f.header && c.length > 1) {
                    g.setStroke(new BasicStroke((float) f.width * 2.2f));
                    g.draw(new Line2D.Double(r.x, r.y + m[1][0] * ky, r.x + r.width, r.y + m[1][0] * ky));
                    g.setStroke(new BasicStroke((float) f.width));
                }
                g.draw(r);
            }
            case CALLOUT -> {
                Shape s = f.path();
                fill(g, f, s);
                g.setColor(line);
                g.draw(s);
                g.rotate(f.angle, r.getCenterX(), r.getCenterY());
                if (!f.text.isEmpty()) {
                    double pad = f.fontSize * CALLOUT_PAD;
                    var l = Rich.layout(f, Math.max(f.fontSize, r.width - 2 * pad));
                    l.paint(g, r.x + pad, r.getCenterY() - l.height / 2, c -> fade(c != null ? c : ink, f.opacity));
                }
            }
            case DELOC -> {
                g.setColor(line);
                g.draw(f.path());
            }
            case PLUS -> {
                g.setColor(line);
                double s = Math.min(r.width, r.height) / 2, cx = r.getCenterX(), cy = r.getCenterY();
                g.setStroke(new BasicStroke((float) Math.max(f.width, s * 0.17)));
                g.draw(new Line2D.Double(cx - s, cy, cx + s, cy));
                g.draw(new Line2D.Double(cx, cy - s, cx, cy + s));
            }
            case BRACKETS -> {
                g.setColor(line);
                double w = Math.min(r.width * 0.3, Math.max(1.1, r.height * 0.07));
                for (int s = 0; s < 2; s++) {
                    double x = s == 0 ? r.x : r.x + r.width, in = s == 0 ? w : -w, y0 = r.y, y1 = r.y + r.height, my = r.getCenterY();
                    Path2D p = new Path2D.Double();
                    p.moveTo(x + in, y0);
                    switch (f.bracket) {
                        case SQUARE -> {
                            p.lineTo(x, y0);
                            p.lineTo(x, y1);
                            p.lineTo(x + in, y1);
                        }
                        case ROUND -> p.curveTo(x - in * 0.5, y0 + r.height * 0.25, x - in * 0.5, y1 - r.height * 0.25, x + in, y1);
                        case CURLY -> {
                            p.quadTo(x, y0, x, y0 + w);
                            p.lineTo(x, my - w);
                            p.quadTo(x, my, x - in, my);
                            p.quadTo(x, my, x, my + w);
                            p.lineTo(x, y1 - w);
                            p.quadTo(x, y1, x + in, y1);
                        }
                    }
                    g.draw(p);
                }
                if (!f.text.isEmpty())
                    g.fill(Text.at(f.text, r.x + r.width + 0.8, r.y + r.height + 0.8, f.fontSize * 0.8, f.family, style(f), false));
                if (!f.above.isEmpty())
                    g.fill(Text.at(f.above, r.x + r.width + 0.8, r.y + f.fontSize * 0.4, f.fontSize * 0.8, f.family, style(f), false));
            }
            case IMAGE -> {
                if (f.decoded == null && f.image != null) f.decoded = picture(f.image);
                if (f.decoded != null) {
                    AffineTransform t = AffineTransform.getTranslateInstance(r.x, r.y);
                    t.scale(r.width / f.decoded.getWidth(), r.height / f.decoded.getHeight());
                    if (f.opacity < 1) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, (float) Math.max(0, f.opacity)));
                    g.drawImage(f.decoded, t, null);
                } else {
                    g.setColor(line);
                    g.draw(r);
                }
            }
            default -> {
                Shape s = f.path();
                if (f.boxLike() || f.kind == Fig.Kind.POLYGON) fill(g, f, s);
                g.setColor(line);
                if (f.head == Fig.Head.NONE || f.boxLike() || f.kind == Fig.Kind.POLYGON) g.draw(s);
                else paintArrow(g, f, s);
                if (!f.boxLike()) paintConditions(g, f);
            }
        }
        g.dispose();
    }

    private static List<double[]> flatten(Shape s) {
        List<double[]> l = new ArrayList<>();
        double[] c = new double[6];
        for (PathIterator it = s.getPathIterator(null, 0.03); !it.isDone(); it.next()) {
            it.currentSegment(c);
            if (l.isEmpty() || Math.hypot(l.get(l.size() - 1)[0] - c[0], l.get(l.size() - 1)[1] - c[1]) > 1e-4) l.add(new double[]{c[0], c[1]});
        }
        return l;
    }

    private void paintArrow(Graphics2D g, Fig f, Shape s) {
        List<double[]> l = flatten(s);
        if (l.size() < 2) return;
        double size = (2.2 + f.width * 3) * f.headLength, across = f.headWidth / Math.max(0.05, f.headLength);
        double[] a = l.get(0), z = l.get(l.size() - 1), end = dir(l, true, size), start = dir(l, false, size);
        double nx = -end[1], ny = end[0];
        switch (f.head) {
            case EQUILIBRIUM -> {
                double o = 0.75;
                for (int k = 0; k < 2; k++) {
                    double sg = k == 0 ? -1 : 1, x0 = a[0] + nx * o * sg, y0 = a[1] + ny * o * sg, x1 = z[0] + nx * o * sg, y1 = z[1] + ny * o * sg;
                    g.draw(new Line2D.Double(x0, y0, x1, y1));
                    double tx = k == 0 ? x1 : x0, ty = k == 0 ? y1 : y0, dx = k == 0 ? end[0] : -end[0], dy = k == 0 ? end[1] : -end[1];
                    Path2D h = new Path2D.Double();
                    h.moveTo(tx, ty);
                    h.lineTo(tx - dx * size + nx * sg * size * 0.38 * across, ty - dy * size + ny * sg * size * 0.38 * across);
                    h.lineTo(tx - dx * size * 0.8, ty - dy * size * 0.8);
                    h.closePath();
                    g.fill(h);
                }
            }
            case RETRO -> {
                double o = 0.7, back = 1.2;
                for (int k = -1; k <= 1; k += 2)
                    g.draw(new Line2D.Double(a[0] + nx * o * k, a[1] + ny * o * k, z[0] - end[0] * back * o + nx * o * k, z[1] - end[1] * back * o + ny * o * k));
                Path2D h = new Path2D.Double();
                h.moveTo(z[0] - end[0] * 2 + nx * 1.9, z[1] - end[1] * 2 + ny * 1.9);
                h.lineTo(z[0], z[1]);
                h.lineTo(z[0] - end[0] * 2 - nx * 1.9, z[1] - end[1] * 2 - ny * 1.9);
                g.draw(h);
            }
            default -> {
                g.draw(trim(l, size * 0.7, f.head == Fig.Head.BOTH));
                if (f.head == Fig.Head.HALF) {
                    // One barb, on the outer side of a curve: movement of a single electron.
                    double s1 = f.kind == Fig.Kind.ARC && f.bend() > 0 ? -1 : 1;
                    Path2D h = new Path2D.Double();
                    h.moveTo(z[0], z[1]);
                    h.lineTo(z[0] - end[0] * size + nx * s1 * size * 0.42 * across, z[1] - end[1] * size + ny * s1 * size * 0.42 * across);
                    h.lineTo(z[0] - end[0] * size * 0.7, z[1] - end[1] * size * 0.7);
                    h.closePath();
                    g.fill(h);
                    return;
                }
                head(g, z[0], z[1], end[0], end[1], size, size * 0.36 * across);
                if (f.head == Fig.Head.BOTH) head(g, a[0], a[1], start[0], start[1], size, size * 0.36 * across);
                if (f.head == Fig.Head.CROSSED) {
                    double mx = (a[0] + z[0]) / 2, my = (a[1] + z[1]) / 2, k = 1.7;
                    for (int i = -1; i <= 1; i += 2)
                        g.draw(new Line2D.Double(mx - end[0] * k - nx * k * i, my - end[1] * k - ny * k * i, mx + end[0] * k + nx * k * i, my + end[1] * k + ny * k * i));
                }
            }
        }
    }

    /** Unit vector pointing out of the end (or start) of the line, averaged over the head length. */
    private static double[] dir(List<double[]> l, boolean atEnd, double size) {
        int n = l.size();
        double[] tip = l.get(atEnd ? n - 1 : 0), q = tip;
        for (int i = 1; i < n; i++) {
            q = l.get(atEnd ? n - 1 - i : i);
            if (Math.hypot(tip[0] - q[0], tip[1] - q[1]) >= size * 0.8) break;
        }
        double d = Math.max(1e-9, Math.hypot(tip[0] - q[0], tip[1] - q[1]));
        return new double[]{(tip[0] - q[0]) / d, (tip[1] - q[1]) / d};
    }

    /** Shortens the line so that it does not poke through the tip of the head. */
    private static Shape trim(List<double[]> l, double by, boolean both) {
        Path2D p = new Path2D.Double();
        double total = 0;
        for (int i = 1; i < l.size(); i++) total += Math.hypot(l.get(i)[0] - l.get(i - 1)[0], l.get(i)[1] - l.get(i - 1)[1]);
        double from = both ? Math.min(by, total / 3) : 0, to = total - Math.min(by, total / 3), at = 0;
        boolean open = false;
        for (int i = 1; i < l.size(); i++) {
            double[] u = l.get(i - 1), v = l.get(i);
            double d = Math.hypot(v[0] - u[0], v[1] - u[1]), s = Math.max(0, (from - at) / d), e = Math.min(1, (to - at) / d);
            if (s < e) {
                if (!open) p.moveTo(u[0] + (v[0] - u[0]) * s, u[1] + (v[1] - u[1]) * s);
                open = true;
                p.lineTo(u[0] + (v[0] - u[0]) * e, u[1] + (v[1] - u[1]) * e);
            }
            at += d;
        }
        return p;
    }

    private void paintConditions(Graphics2D g0, Fig f) {
        if (f.above.isEmpty() && f.below.isEmpty() || f.pts.size() < 2) return;
        Graphics2D g = (Graphics2D) g0.create();
        var a = f.pts.get(0);
        var b = f.pts.get(1);
        double t = Math.atan2(b.y - a.y, b.x - a.x), fs = f.fontSize * 0.8, gap = f.head == Fig.Head.NONE ? 0.8 : 1.6;
        if (Math.cos(t) < -1e-6) t += Math.PI;
        g.translate((a.x + b.x) / 2, (a.y + b.y) / 2);
        g.rotate(t);
        String[] up = f.above.split("\n"), down = f.below.split("\n");
        for (int i = 0; i < up.length; i++)
            g.fill(Text.at(up[i], -Text.width(up[i], fs, f.family, style(f), true) / 2, -gap - fs * 0.2 - (up.length - 1 - i) * fs * 1.2, fs, f.family, style(f), true));
        for (int i = 0; i < down.length; i++)
            g.fill(Text.at(down[i], -Text.width(down[i], fs, f.family, style(f), true) / 2, gap + fs * 0.85 + i * fs * 1.2, fs, f.family, style(f), true));
        g.dispose();
    }

    private void paintSelection(Graphics2D g, Page p) {
        g.setColor(new Color(ACCENT.getRed(), ACCENT.getGreen(), ACCENT.getBlue(), 70));
        g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (Bond b : p.bonds) if (b.sel) g.draw(new Line2D.Double(b.a.x, b.a.y, b.b.x, b.b.y));
        for (Atom a : p.atoms) if (a.sel && a.group == null) g.fill(new Ellipse2D.Double(a.x - 1.5, a.y - 1.5, 3, 3));
        for (Fig f : p.figs) if (f.sel) g.draw(f.boxLike() ? f.path() : f.path());
    }

    /** Area covered by ink, labels included; null for an empty page. */
    static Rectangle2D inkBounds(Page p) {
        Rectangle2D r = p.bounds(false);
        if (r == null) return null;
        p.place();
        for (Atom a : p.atoms) for (Shape s : label(a).glyphs) if (!s.getBounds2D().isEmpty()) r = r.createUnion(s.getBounds2D());
        for (Fig f : p.figs) {
            if (!f.above.isEmpty() || !f.below.isEmpty()) {
                var b = f.bounds();
                int n = Math.max(f.above.split("\n").length, f.below.split("\n").length);
                double w = 0, h = n * f.fontSize + 2;
                for (String s : (f.above + "\n" + f.below).split("\n")) w = Math.max(w, Text.width(s, f.fontSize * 0.8, 0, true));
                w = Math.max(b.getWidth(), w);
                r = r.createUnion(new Rectangle2D.Double(b.getCenterX() - w / 2, b.getMinY() - h, w, b.getHeight() + 2 * h));
            }
            if (f.kind == Fig.Kind.BRACKETS && !f.text.isEmpty())
                r = r.createUnion(new Rectangle2D.Double(f.bounds().getMaxX(), f.bounds().getMaxY() - 2, 2 + f.text.length() * f.fontSize * 0.6, 4));
        }
        return new Rectangle2D.Double(r.getX() - 1.5, r.getY() - 1.5, r.getWidth() + 3, r.getHeight() + 3);
    }
}
