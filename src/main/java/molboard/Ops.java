package molboard;

import java.awt.geom.AffineTransform;
import java.awt.geom.Line2D;
import java.awt.geom.Rectangle2D;
import java.util.*;

/** Editing operations on a page. None of them records undo information. */
final class Ops {
    private static final double D60 = Math.PI / 3, D120 = 2 * D60;

    static double angle(Atom from, Atom to) {
        return Math.atan2(to.y - from.y, to.x - from.x);
    }

    private static double diff(double a, double b) {
        double d = Math.abs(a - b) % (2 * Math.PI);
        return d > Math.PI ? 2 * Math.PI - d : d;
    }

    /** The natural direction for the next bond: zig-zag for chains, the widest gap otherwise. */
    static double newBondAngle(Atom a) {
        int n = a.bonds.size();
        if (n == 0) return -Math.PI / 6;
        if (n == 1) {
            Bond b = a.bonds.get(0);
            Atom o = b.other(a);
            double t = angle(a, o);
            if (b.order == 3) return t + Math.PI;
            double p = t + D120, q = t - D120;
            double sp = 0, sq = 0;
            for (Bond e : o.bonds) {
                Atom w = e.other(o);
                if (w == a) continue;
                sp += Math.hypot(a.x + Math.cos(p) * b.length() - w.x, a.y + Math.sin(p) * b.length() - w.y);
                sq += Math.hypot(a.x + Math.cos(q) * b.length() - w.x, a.y + Math.sin(q) * b.length() - w.y);
            }
            if (Math.abs(sp - sq) > 1e-3) return sp > sq ? p : q;
            // No preference: go to the right, then up.
            double kp = Math.cos(p) - 0.1 * Math.sin(p), kq = Math.cos(q) - 0.1 * Math.sin(q);
            return kp >= kq ? p : q;
        }
        double[] t = a.bonds.stream().mapToDouble(b -> angle(a, b.other(a))).sorted().toArray();
        double best = -1, mid = 0;
        for (int i = 0; i < n; i++) {
            double gap = (i + 1 < n ? t[i + 1] : t[0] + 2 * Math.PI) - t[i];
            if (gap > best + 1e-6) {
                best = gap;
                mid = t[i] + gap / 2;
            }
        }
        return mid;
    }

    /** Adds a bond to a new atom; when something already stands there, connects to that instead. */
    static Atom sprout(Page p, Atom a, String element, Bond.Style style) {
        double t = newBondAngle(a), L = Look.of(a).bond;
        return bondTo(p, a, a.x + L * Math.cos(t), a.y + L * Math.sin(t), element, style);
    }

    static Atom bondTo(Page p, Atom a, double x, double y, String element, Bond.Style style) {
        Atom to = nearest(p, x, y, Look.base.bond * 0.2, a);
        if (to == null) {
            to = new Atom(element, x, y);
            to.setElement(element);
            to.look = a.look;
            p.addAtom(to);
        }
        Bond old = p.bondBetween(a, to);
        if (old != null) return to;
        Bond b = p.addBond(a, to, 1);
        b.style = style;
        b.look = a.look;
        return to;
    }

    static Atom nearest(Page p, double x, double y, double tol, Atom except) {
        Atom best = null;
        double d = tol;
        for (Atom a : p.atoms) {
            double e = a.dist(x, y);
            if (a != except && e < d && a.group == null) {
                d = e;
                best = a;
            }
        }
        return best;
    }

    static Bond nearestBond(Page p, double x, double y, double tol) {
        Bond best = null;
        double d = tol;
        for (Bond b : p.bonds) {
            double e = b.dist(x, y);
            if (e < d) {
                d = e;
                best = b;
            }
        }
        return best;
    }

    static void cycleOrder(Bond b) {
        if (b.style != Bond.Style.PLAIN) {
            b.style = Bond.Style.PLAIN;
            b.order = 1;
            return;
        }
        b.order = b.order % 3 + 1;
        b.side = Bond.SIDE_AUTO;
    }

    /** Clicking a bond with a stereo or special bond tool: apply the style, then flip direction. */
    static void applyStyle(Bond b, Bond.Style s) {
        if (b.style == s) {
            b.swap();
        } else {
            b.style = s;
            b.order = 1;
            // Wedges start at the more substituted atom, where the stereocentre is.
            if ((s == Bond.Style.UP || s == Bond.Style.DOWN) && b.b.bonds.size() > b.a.bonds.size()) b.swap();
        }
    }

    /** Points of a zig-zag chain dragged from (x0, y0) to (x1, y1). */
    static List<double[]> chain(double x0, double y0, double x1, double y1, boolean flip, boolean straight, boolean fixed) {
        double L = Look.base.bond, d = Math.hypot(x1 - x0, y1 - y0), t = Math.atan2(y1 - y0, x1 - x0);
        if (fixed) t = Math.toRadians(Math.round(Math.toDegrees(t) / 15) * 15.0);
        double step = straight ? L : L * Math.cos(Math.PI / 6);
        int n = Math.min(500, (int) Math.round(d / step));
        List<double[]> out = new ArrayList<>();
        for (int i = 1; i <= n; i++) {
            double off = straight || i % 2 == 0 ? 0 : (flip ? 1 : -1) * L / 2;
            out.add(new double[]{x0 + step * i * Math.cos(t) - off * Math.sin(t), y0 + step * i * Math.sin(t) + off * Math.cos(t)});
        }
        return out;
    }

    /** Mirrors the smaller part of the molecule (or the selected one) across the bond axis. */
    static void flipOnBond(Page p, Bond b) {
        Set<Atom> move;
        if (p.isRingBond(b)) {
            move = p.component(b.a);
        } else {
            Set<Atom> l = p.reach(b.a, b), r = p.reach(b.b, b);
            boolean selL = l.stream().anyMatch(a -> a.sel && a != b.a), selR = r.stream().anyMatch(a -> a.sel && a != b.b);
            move = selL != selR ? (selL ? l : r) : l.size() < r.size() && l.size() > 1 || r.size() == 1 ? l : r;
        }
        double t = angle(b.a, b.b);
        AffineTransform m = new AffineTransform();
        m.translate(b.a.x, b.a.y);
        m.rotate(t);
        m.scale(1, -1);
        m.rotate(-t);
        m.translate(-b.a.x, -b.a.y);
        mirror(p, move, m);
    }

    /** Mirrors atoms as a turn-over in space: the chemistry, including stereocentres, stays the same. */
    static void mirror(Page p, Set<Atom> atoms, AffineTransform m) {
        double[] c = new double[2];
        for (Atom a : atoms) {
            c[0] = a.x;
            c[1] = a.y;
            m.transform(c, 0, c, 0, 1);
            a.x = c[0];
            a.y = c[1];
            if (Math.abs(m.getScaleX() + 1) < 1e-9 && (a.hpos == Atom.H_LEFT || a.hpos == Atom.H_RIGHT)) a.hpos = 3 - a.hpos;
        }
        for (Bond b : p.bonds) {
            if (!atoms.contains(b.a) || !atoms.contains(b.b)) continue;
            if (b.style == Bond.Style.UP) b.style = Bond.Style.DOWN;
            else if (b.style == Bond.Style.DOWN) b.style = Bond.Style.UP;
            if (b.side == Bond.SIDE_LEFT) b.side = Bond.SIDE_RIGHT;
            else if (b.side == Bond.SIDE_RIGHT) b.side = Bond.SIDE_LEFT;
        }
    }

    /** Flips the selection (or everything) left-right or top-bottom. */
    static void flip(Page p, boolean horizontal) {
        boolean sel = p.hasSelection();
        var r = p.bounds(sel);
        if (r == null) return;
        AffineTransform m = new AffineTransform();
        m.translate(r.getCenterX(), r.getCenterY());
        m.scale(horizontal ? -1 : 1, horizontal ? 1 : -1);
        m.translate(-r.getCenterX(), -r.getCenterY());
        Set<Atom> set = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Atom a : p.atoms) if (!sel || a.sel) set.add(a);
        mirror(p, set, m);
        for (Fig f : p.figs) if (!sel || f.sel) f.transform(m);
    }

    static void rotate(Page p, double angle, boolean selectedOnly) {
        var r = p.bounds(selectedOnly);
        if (r != null) p.transform(AffineTransform.getRotateInstance(angle, r.getCenterX(), r.getCenterY()), selectedOnly);
    }

    /** Turns the whole molecule so that the bond becomes horizontal or vertical. */
    static void align(Page p, Bond b, boolean vertical) {
        double t = angle(b.a, b.b), goal = vertical ? Math.PI / 2 : 0;
        double d = goal - t;
        while (d > Math.PI / 2 + 1e-9) d -= Math.PI;
        while (d < -Math.PI / 2 - 1e-9) d += Math.PI;
        if (Math.abs(d) < 1e-6) d = Math.PI;
        AffineTransform m = AffineTransform.getRotateInstance(d, (b.a.x + b.b.x) / 2, (b.a.y + b.b.y) / 2);
        double[] c = new double[2];
        for (Atom a : p.component(b.a)) {
            c[0] = a.x;
            c[1] = a.y;
            m.transform(c, 0, c, 0, 1);
            a.x = c[0];
            a.y = c[1];
        }
    }

    /** Rotates atoms in space around the centre; dx and dy are in radians. */
    static void rotate3d(Collection<Atom> atoms, double dx, double dy) {
        double cx = 0, cy = 0, cz = 0;
        for (Atom a : atoms) {
            cx += a.x / atoms.size();
            cy += a.y / atoms.size();
            cz += a.z / atoms.size();
        }
        for (Atom a : atoms) {
            double x = a.x - cx, y = a.y - cy, z = a.z - cz;
            double x1 = x * Math.cos(dx) + z * Math.sin(dx), z1 = -x * Math.sin(dx) + z * Math.cos(dx);
            double y1 = y * Math.cos(dy) - z1 * Math.sin(dy), z2 = y * Math.sin(dy) + z1 * Math.cos(dy);
            a.x = cx + x1;
            a.y = cy + y1;
            a.z = cz + z2;
        }
    }

    static int addHydrogens(Page p, Collection<Atom> which) {
        int n = 0;
        for (Atom a : List.copyOf(which)) {
            int h = Elements.hydrogens(a);
            if (a.hydrogens > 0) a.hydrogens = -1;
            if (a.sym.equals("H")) continue;
            for (int i = 0; i < h; i++, n++) {
                double t = newBondAngle(a);
                if (a.bonds.size() == 1 && h - i >= 3) t = angle(a, a.bonds.get(0).other(a)) + Math.PI / 2;
                double L = Look.of(a).bond * 0.8;
                Atom x = p.addAtom(new Atom("H", a.x + L * Math.cos(t), a.y + L * Math.sin(t)));
                x.sel = a.sel;
                x.look = a.look;
                p.addBond(a, x, 1).look = a.look;
            }
        }
        return n;
    }

    static int removeHydrogens(Page p, Collection<Atom> which) {
        int n = 0;
        for (Atom a : List.copyOf(which)) {
            if (!a.sym.equals("H") || a.charge != 0 || a.isotope != 0 || a.bonds.size() != 1 || a.bonds.get(0).order != 1) continue;
            Atom o = a.bonds.get(0).other(a);
            // Hydrogens on wedges carry the configuration.
            if (o.sym.equals("H") || a.bonds.get(0).style != Bond.Style.PLAIN) continue;
            p.remove(a);
            n++;
        }
        return n;
    }

    static void number(Page p, Collection<Atom> which) {
        int n = 1;
        for (Atom a : which) if (!a.sym.equals("H") && a.group == null) a.number = String.valueOf(n++);
    }

    enum Align { LEFT, CENTER, RIGHT, TOP, MIDDLE, BOTTOM }

    /** Aligns selected figures and whole molecules to the common bounding box. */
    static void align(Page p, Align how) {
        var all = p.bounds(true);
        if (all == null) return;
        List<Runnable> moves = new ArrayList<>();
        for (List<Atom> c : p.components(p.selectedAtoms())) {
            double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
            for (Atom a : c) {
                x0 = Math.min(x0, a.x);
                x1 = Math.max(x1, a.x);
                y0 = Math.min(y0, a.y);
                y1 = Math.max(y1, a.y);
            }
            double[] d = shift(all, x0, y0, x1, y1, how);
            moves.add(() -> c.forEach(a -> {
                a.x += d[0];
                a.y += d[1];
            }));
        }
        for (Fig f : p.figs) {
            if (!f.sel) continue;
            var r = f.bounds();
            double[] d = shift(all, r.getMinX(), r.getMinY(), r.getMaxX(), r.getMaxY(), how);
            moves.add(() -> f.transform(AffineTransform.getTranslateInstance(d[0], d[1])));
        }
        moves.forEach(Runnable::run);
    }

    private static double[] shift(java.awt.geom.Rectangle2D r, double x0, double y0, double x1, double y1, Align how) {
        return switch (how) {
            case LEFT -> new double[]{r.getMinX() - x0, 0};
            case CENTER -> new double[]{r.getCenterX() - (x0 + x1) / 2, 0};
            case RIGHT -> new double[]{r.getMaxX() - x1, 0};
            case TOP -> new double[]{0, r.getMinY() - y0};
            case MIDDLE -> new double[]{0, r.getCenterY() - (y0 + y1) / 2};
            case BOTTOM -> new double[]{0, r.getMaxY() - y1};
        };
    }

    // ---- appearance ----------------------------------------------------------------------------

    /** Scales text and lines of atoms and bonds together with the structure. */
    static void scaleLooks(Page p, boolean selectedOnly, double k) {
        Map<Look, Look> shared = new HashMap<>();
        for (Atom a : p.atoms) if (!selectedOnly || a.sel) a.look = shared.computeIfAbsent(Look.of(a), l -> l.scaled(k));
        for (Bond b : p.bonds) if (!selectedOnly || b.a.sel && b.b.sel) b.look = shared.computeIfAbsent(Look.of(b), l -> l.scaled(k));
    }

    /** Resizes whole molecules containing the atoms so that their mean bond length becomes L. */
    static void setBondLength(Page p, Collection<Atom> atoms, double L) {
        for (List<Atom> c : p.components(atoms)) {
            double len = 0, cx = 0, cy = 0;
            int n = 0;
            for (Bond b : p.bonds)
                if (c.contains(b.a) && b.a.group == null && b.b.group == null) {
                    len += b.length();
                    n++;
                }
            if (n == 0 || len == 0) continue;
            double k = L * n / len;
            for (Atom a : c) {
                cx += a.x / c.size();
                cy += a.y / c.size();
            }
            for (Atom a : c) {
                a.x = cx + (a.x - cx) * k;
                a.y = cy + (a.y - cy) * k;
                a.z *= k;
            }
        }
        p.place();
    }

    // ---- stereochemistry -----------------------------------------------------------------------

    /** Cycles a stereocentre through R, S and undefined; false when the atom is not one. */
    static boolean toggleStereo(Page p, Atom a) {
        String now = Chem.descriptors(p).get(a);
        List<Bond> own = a.bonds.stream().filter(b -> b.order == 1 && (b.style == Bond.Style.PLAIN || b.style == Bond.Style.UP || b.style == Bond.Style.DOWN)).toList();
        if (own.size() < 3) return false;
        Map<Bond, Bond.Style> old = new IdentityHashMap<>();
        Map<Bond, Atom> from = new IdentityHashMap<>();
        for (Bond b : own) {
            old.put(b, b.style);
            from.put(b, b.a);
        }
        Runnable clear = () -> {
            for (Bond b : own) if (b.a == a) b.style = Bond.Style.PLAIN;
        };
        clear.run();
        if ("S".equals(now)) return true;
        String goal = now == null ? "R" : "S";
        // Prefer a short substituent outside rings that is not a stereocentre itself.
        List<Bond> order = new ArrayList<>(own);
        order.removeIf(b -> b.style != Bond.Style.PLAIN);
        order.sort(Comparator.comparingInt(b -> (p.isRingBond(b) ? 1000 : 0) + (b.other(a).bonds.size() > 2 ? 100 : 0) + p.reach(b.other(a), b).size()));
        for (Bond b : order) {
            if (b.a != a) b.swap();
            for (Bond.Style s : new Bond.Style[]{Bond.Style.UP, Bond.Style.DOWN}) {
                b.style = s;
                if (goal.equals(Chem.descriptors(p).get(a))) return true;
            }
            b.style = Bond.Style.PLAIN;
        }
        for (Bond b : own) {
            if (b.a != from.get(b)) b.swap();
            b.style = old.get(b);
        }
        return false;
    }

    /** Turns E into Z and back by mirroring the smaller side of a double bond; false for bonds in rings. */
    static boolean toggleDouble(Page p, Bond b) {
        if (b.order != 2 || p.isRingBond(b) || b.a.bonds.size() < 2 || b.b.bonds.size() < 2) return false;
        Set<Atom> l = p.reach(b.a, b), r = p.reach(b.b, b), move = l.size() < r.size() ? l : r;
        double t = angle(b.a, b.b);
        AffineTransform m = AffineTransform.getTranslateInstance(b.a.x, b.a.y);
        m.rotate(t);
        m.scale(1, -1);
        m.rotate(-t);
        m.translate(-b.a.x, -b.a.y);
        mirror(p, move, m);
        return true;
    }

    // ---- delocalisation and multi-centre bonds ---------------------------------------------------

    /** Draws curves into rings and along chains of the given atoms; returns how many. */
    static int delocalise(Page p, Collection<Atom> which, boolean dashed) {
        Set<Atom> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(which);
        List<List<Atom>> paths = new ArrayList<>();
        Set<Atom> inRing = Collections.newSetFromMap(new IdentityHashMap<>());
        for (List<Atom> r : p.rings())
            if (r.size() <= 9 && set.containsAll(r)) {
                paths.add(r);
                inRing.addAll(r);
            }
        set.removeAll(inRing);
        while (!set.isEmpty()) {
            // Walk from an end of the remaining chain.
            Atom a = set.stream().filter(x -> x.bonds.stream().filter(b -> set.contains(b.other(x))).count() <= 1).findFirst().orElse(set.iterator().next());
            List<Atom> path = new ArrayList<>();
            while (a != null) {
                path.add(a);
                set.remove(a);
                Atom at = a;
                a = at.bonds.stream().map(b -> b.other(at)).filter(set::contains).findFirst().orElse(null);
            }
            if (path.size() > 2) paths.add(path);
        }
        int n = 0;
        for (List<Atom> l : paths) {
            if (p.figs.stream().anyMatch(f -> f.on != null && f.on.size() == l.size() && f.on.containsAll(l))) continue;
            Fig f = new Fig(Fig.Kind.DELOC);
            f.on = new ArrayList<>(l);
            f.dashed = dashed;
            f.width = Look.of(l.get(0)).line;
            p.figs.add(f);
            n++;
        }
        return n;
    }

    /**
     * Bonds the middle of the selected atoms to something: a separately selected single atom if there is one, else a new atom.
     * Returns the atom at the other end, or null when the selection does not allow it.
     */
    static Atom multiCentre(Page p, String element) {
        List<Atom> sel = new ArrayList<>(p.selectedAtoms());
        sel.removeIf(a -> a.group != null);
        Atom target = sel.stream().filter(a -> sel.size() > 2 && a.bonds.stream().noneMatch(b -> sel.contains(b.other(a)))).findFirst().orElse(null);
        List<Atom> group = new ArrayList<>(sel);
        group.remove(target);
        if (group.size() < 2) return null;
        Atom c = new Atom("*", 0, 0);
        c.label = true;
        c.group = group;
        for (Atom a : group) {
            c.x += a.x / group.size();
            c.y += a.y / group.size();
        }
        if (target == null) {
            boolean metal = Elements.ALL.get(element) != null && Elements.ALL.get(element).family().equals("metal");
            double r = group.stream().mapToDouble(a -> a.dist(c.x, c.y)).max().orElse(0), L = r + Look.of(group.get(0)).bond;
            double t = metal ? Math.PI / 2 : freeDirection(p, c, r);
            target = new Atom(element, c.x + L * Math.cos(t), c.y + L * Math.sin(t));
            target.setElement(element);
            target.label = !Elements.isElement(element);
            target.look = group.get(0).look;
            p.addAtom(target);
        }
        p.addAtom(c);
        p.bonds.add(new Bond(c, target, 1));
        p.bonds.get(p.bonds.size() - 1).look = group.get(0).look;
        p.reindex();
        return target;
    }

    /** Direction from the middle of a group that crosses a bond and runs into empty space. */
    private static double freeDirection(Page p, Atom c, double r) {
        double best = -1, at = 0;
        for (Bond b : p.bonds) {
            if (!c.group.contains(b.a) || !c.group.contains(b.b)) continue;
            double t = Math.atan2((b.a.y + b.b.y) / 2 - c.y, (b.a.x + b.b.x) / 2 - c.x), L = r + Look.of(b).bond, free = 1e9;
            for (Atom a : p.atoms) if (!c.group.contains(a)) free = Math.min(free, a.dist(c.x + L * Math.cos(t), c.y + L * Math.sin(t)));
            free = Math.min(free, 50) + Math.cos(t);
            if (free > best) {
                best = free;
                at = t;
            }
        }
        return at;
    }

    /** Puts brackets around the selection (or everything); index is the lower, link the upper text. */
    static Fig enclose(Page p, Fig.Bracket kind, String index, String link) {
        List<Atom> sel = p.selectedAtoms();
        var r = p.bounds(p.hasSelection());
        if (r == null) return null;
        double m = Look.base.bond * 0.5, x0 = r.getMinX() - m, x1 = r.getMaxX() + m;
        // Brackets cut the bonds leading out of the unit in the middle.
        for (Bond b : p.bonds) {
            if (sel.isEmpty() || b.a.sel == b.b.sel) continue;
            Atom in = b.a.sel ? b.a : b.b;
            double mid = (b.a.x + b.b.x) / 2;
            if (b.other(in).x < in.x && in.x - r.getMinX() < 1) x0 = Math.max(mid, r.getMinX() - m);
            if (b.other(in).x > in.x && r.getMaxX() - in.x < 1) x1 = Math.min(mid, r.getMaxX() + m);
        }
        Fig f = new Fig(Fig.Kind.BRACKETS, x0, r.getMinY() - m * 1.4, x1, r.getMaxY() + m * 1.4);
        f.bracket = kind;
        f.text = index;
        f.above = link;
        p.figs.add(f);
        return f;
    }

    /**
     * The side to which a curved arrow of the given height should bend: 1 left, -1 right, seen from its start.
     * It keeps clear of letters, bonds, texts and other arrows and goes around a molecule rather than through it.
     * The side chosen before stays unless the other one is clearly better, so that it does not flicker while drawing.
     */
    static int bendSide(Page p, Fig arrow, double height, int before) {
        double left = crowd(p, arrow, height), right = crowd(p, arrow, -height);
        if (before != 0 && Math.abs(left - right) < 0.02) return before;
        if (Math.abs(left - right) > 1e-3) return left < right ? 1 : -1;
        // Nothing decides: arrows look best bulging upwards.
        double dx = arrow.pts.get(1).x - arrow.pts.get(0).x;
        return dx >= -1e-9 ? 1 : -1;
    }

    /** How much there is along an arrow with the given bend. */
    private static double crowd(Page p, Fig arrow, double bend) {
        Fig f = new Fig(Fig.Kind.ARC, arrow.pts.get(0).x, arrow.pts.get(0).y, arrow.pts.get(1).x, arrow.pts.get(1).y);
        f.setBend(bend);
        double unit = Look.base.bond, sum = 0;
        var box = f.bounds();
        box = new Rectangle2D.Double(box.getX() - 5 * unit, box.getY() - 5 * unit, box.getWidth() + 10 * unit, box.getHeight() + 10 * unit);
        List<Atom> atoms = new ArrayList<>();
        for (Atom a : p.atoms) if (a.group == null && box.contains(a.x, a.y)) atoms.add(a);
        List<Rectangle2D> filled = new ArrayList<>();
        for (Atom a : atoms) filled.addAll(Painter.letters(a));
        List<double[]> lines = new ArrayList<>();
        for (Bond b : p.bonds) if (box.contains(b.a.x, b.a.y) || box.contains(b.b.x, b.b.y)) lines.add(new double[]{b.a.x, b.a.y, b.b.x, b.b.y});
        for (Fig o : p.figs) {
            if (o == arrow || o.kind == Fig.Kind.RECT || o.kind == Fig.Kind.ROUNDRECT || o.kind == Fig.Kind.BRACKETS || !o.bounds().intersects(box) && !Slot.arrow(o)) continue;
            for (Slot s : Slot.notes(o)) if (!s.raw(o).isEmpty()) filled.add(s.area(o, 0).getBounds2D());
            if (o.boxLike()) filled.add(o.bounds());
            else {
                double[] c = new double[6], last = null;
                for (var it = o.path().getPathIterator(null, 0.3); !it.isDone(); it.next()) {
                    int k = it.currentSegment(c);
                    if (k == java.awt.geom.PathIterator.SEG_LINETO && last != null) lines.add(new double[]{last[0], last[1], c[0], c[1]});
                    if (k != java.awt.geom.PathIterator.SEG_CLOSE) last = new double[]{c[0], c[1]};
                }
            }
        }
        List<double[]> way = new ArrayList<>();
        double[] c = new double[6];
        for (var it = f.path().getPathIterator(null, 0.05); !it.isDone(); it.next()) {
            it.currentSegment(c);
            way.add(new double[]{c[0], c[1]});
        }
        int n = way.size(), steps = 0;
        // Both ends touch what the arrow is about, so they say nothing.
        for (int i = n / 8; i < n - n / 8; i += Math.max(1, n / 32)) {
            double x = way.get(i)[0], y = way.get(i)[1];
            steps++;
            for (Atom a : atoms) {
                double d = a.dist(x, y) / unit;
                sum += Math.exp(-d * d * 8) + 0.15 * Math.exp(-d * d / 2.2);
            }
            for (double[] l : lines) {
                double d = Line2D.ptSegDist(l[0], l[1], l[2], l[3], x, y) / unit;
                if (d < 1) sum += Math.exp(-d * d * 16);
            }
            for (Rectangle2D r : filled) if (r.contains(x, y)) sum += 1.5;
        }
        return steps == 0 ? 0 : sum / steps;
    }

    // ---- objects -------------------------------------------------------------------------------

    /** Selects everything that belongs to the groups of the selected objects. */
    static void selectGroups(Page p) {
        Set<Integer> g = new HashSet<>();
        for (Atom a : p.atoms) if (a.sel && a.gid > 0) g.add(a.gid);
        for (Fig f : p.figs) if (f.sel && f.gid > 0) g.add(f.gid);
        if (g.isEmpty()) return;
        for (Atom a : p.atoms) if (g.contains(a.gid)) a.sel = true;
        for (Fig f : p.figs) if (g.contains(f.gid)) f.sel = true;
    }

    static void group(Page p) {
        int n = p.maxGroup() + 1;
        for (List<Atom> c : p.components(p.selectedAtoms())) c.forEach(a -> a.gid = n);
        for (Fig f : p.figs) if (f.sel) f.gid = n;
    }

    static void ungroup(Page p) {
        selectGroups(p);
        for (Atom a : p.atoms) if (a.sel) a.gid = 0;
        for (Fig f : p.figs) if (f.sel) f.gid = 0;
    }

    private record Item(double lo, double hi, java.util.function.DoubleConsumer move) {}

    /** Equal gaps between the selected objects. */
    static void distribute(Page p, boolean horizontal) {
        List<Item> l = new ArrayList<>();
        for (List<Atom> c : p.components(p.selectedAtoms())) {
            var s = c.stream().mapToDouble(a -> horizontal ? a.x : a.y).summaryStatistics();
            l.add(new Item(s.getMin(), s.getMax(), d -> c.forEach(a -> {
                if (horizontal) a.x += d;
                else a.y += d;
            })));
        }
        for (Fig f : p.figs) {
            if (!f.sel || f.on != null) continue;
            var b = f.bounds();
            l.add(new Item(horizontal ? b.getMinX() : b.getMinY(), horizontal ? b.getMaxX() : b.getMaxY(),
                    d -> f.transform(AffineTransform.getTranslateInstance(horizontal ? d : 0, horizontal ? 0 : d))));
        }
        if (l.size() < 3) return;
        l.sort(Comparator.comparingDouble(i -> i.lo + i.hi));
        double size = l.stream().mapToDouble(i -> i.hi - i.lo).sum(), lo = l.get(0).lo, hi = l.get(l.size() - 1).hi, gap = (hi - lo - size) / (l.size() - 1), at = lo;
        for (Item i : l) {
            i.move.accept(at - i.lo);
            at += i.hi - i.lo + gap;
        }
        p.place();
    }

    /** Lines, arcs, curves and shapes become polylines and polygons with editable nodes. */
    static int toPolyline(Page p) {
        int n = 0;
        for (Fig f : p.figs) {
            boolean closed = f.kind == Fig.Kind.RECT || f.kind == Fig.Kind.ROUNDRECT || f.kind == Fig.Kind.ELLIPSE;
            if (!f.sel || !closed && f.kind != Fig.Kind.ARC && f.kind != Fig.Kind.CURVE && f.kind != Fig.Kind.LINE) continue;
            List<java.awt.geom.Point2D.Double> pts = new ArrayList<>();
            double[] c = new double[6];
            for (var it = f.path().getPathIterator(null, 0.08); !it.isDone(); it.next())
                if (it.currentSegment(c) != java.awt.geom.PathIterator.SEG_CLOSE) pts.add(new java.awt.geom.Point2D.Double(c[0], c[1]));
            if (closed && pts.size() > 1 && pts.get(0).distance(pts.get(pts.size() - 1)) < 1e-6) pts.remove(pts.size() - 1);
            // Many points on a smooth curve make editing hopeless.
            while (pts.size() > 40) for (int i = pts.size() - 2; i > 0; i -= 2) pts.remove(i);
            f.pts = pts;
            f.kind = closed ? Fig.Kind.POLYGON : Fig.Kind.POLYLINE;
            f.angle = 0;
            n++;
        }
        return n;
    }

    /** Joins the selected open lines into one polyline, always through the nearest ends. */
    static boolean connect(Page p) {
        List<Fig> l = new ArrayList<>(p.figs.stream().filter(f -> f.sel && !f.boxLike() && f.on == null && f.kind != Fig.Kind.POLYGON).toList());
        if (l.size() < 2) return false;
        toPolyline(p);
        Fig all = l.remove(0);
        while (!l.isEmpty()) {
            double best = 1e9;
            Fig next = null;
            int how = 0;
            for (Fig f : l)
                for (int k = 0; k < 4; k++) {
                    var a = all.pts.get((k & 1) == 0 ? all.pts.size() - 1 : 0);
                    var b = f.pts.get((k & 2) == 0 ? 0 : f.pts.size() - 1);
                    if (a.distance(b) < best) {
                        best = a.distance(b);
                        next = f;
                        how = k;
                    }
                }
            if ((how & 1) != 0) Collections.reverse(all.pts);
            if ((how & 2) != 0) Collections.reverse(next.pts);
            if (best < 0.3) next.pts.remove(0);
            all.pts.addAll(next.pts);
            if (all.head == Fig.Head.NONE) all.head = next.head;
            l.remove(next);
            p.figs.remove(next);
        }
        return true;
    }

    /** Cuts a bond on paper: a dashed line and the formula and exact mass of both parts. */
    static boolean scissors(Page p, Bond b) throws org.openscience.cdk.exception.CDKException {
        if (p.isRingBond(b)) return false;
        int g = p.maxGroup() + 1;
        double t = angle(b.a, b.b) + Math.PI / 2, L = Look.of(b).bond * 0.9, x = (b.a.x + b.b.x) / 2, y = (b.a.y + b.b.y) / 2;
        List<Fig> add = new ArrayList<>();
        Fig cut = new Fig(Fig.Kind.LINE, x - L * Math.cos(t), y - L * Math.sin(t), x + L * Math.cos(t), y + L * Math.sin(t));
        cut.dashed = true;
        cut.stroke = Painter.ERROR;
        add.add(cut);
        for (Atom a : new Atom[]{b.a, b.b}) {
            Set<Atom> part = p.reach(a, b);
            Chem.Sum s = Chem.fragment(p, part);
            double mono = org.openscience.cdk.tools.manipulator.MolecularFormulaManipulator.getMass(s.formula(), org.openscience.cdk.tools.manipulator.MolecularFormulaManipulator.MonoIsotopic);
            Fig f = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
            f.formula = true;
            f.fontSize = Look.of(a).size * 0.8;
            f.text = s.text() + "\n" + String.format(Locale.ROOT, "%.4f", mono) + s.note();
            f.align = 1;
            f.stroke = Painter.ERROR;
            Painter.fitText(f);
            var r = f.frame();
            // At the end of the cut that belongs to this side.
            boolean first = a == b.a;
            double ex = x + (first ? -1 : 1) * L * Math.cos(t), ey = y + (first ? -1 : 1) * L * Math.sin(t), k = first ? -1 : 1;
            f.transform(AffineTransform.getTranslateInstance(ex + k * Math.cos(t) * (r.width / 2 + 1) - r.width / 2, ey + k * Math.sin(t) * (r.height / 2 + 1) - r.height / 2));
            add.add(f);
        }
        add.forEach(f -> f.gid = g);
        p.figs.addAll(add);
        return true;
    }

    // ---- placing pasted structures ---------------------------------------------------------------

    private static double meanBond(Page p, Collection<Atom> of) {
        return p.bonds.stream().filter(b -> b.a.group == null && b.b.group == null && of.contains(b.a)).mapToDouble(Bond::length).average().orElse(0);
    }

    /**
     * Moves a page that is about to be placed so that its atom nearest to an atom of the target lies exactly on it, and
     * turns it a little when a bond nearly coincides too. A structure of another size is adapted to the target.
     * Returns the pairs that would become one atom: placed atom, atom of the target.
     */
    static Map<Atom, Atom> snap(Page target, Page ghost, double tol) {
        Atom g = null, e = null;
        double best = tol;
        for (Atom x : ghost.atoms) {
            if (x.group != null) continue;
            Atom y = nearest(target, x.x, x.y, best, null);
            if (y == null) continue;
            best = y.dist(x.x, x.y);
            g = x;
            e = y;
        }
        if (g == null) return Map.of();
        Atom at = e;
        Set<Atom> own = ghost.component(g);
        double now = meanBond(ghost, own), goal = meanBond(target, target.component(e)), k = now == 0 || goal == 0 ? 1 : goal / now;
        AffineTransform t = AffineTransform.getTranslateInstance(e.x, e.y);
        if (Math.abs(k - 1) > 0.04) t.scale(k, k);
        t.translate(-g.x, -g.y);
        ghost.transform(t, false);
        double turn = Math.toRadians(20);
        boolean found = false;
        for (Bond b : g.bonds)
            for (Bond c : e.bonds) {
                double d = angle(e, c.other(e)) - angle(g, b.other(g));
                d = Math.atan2(Math.sin(d), Math.cos(d));
                if (Math.abs(d) < Math.abs(turn)) {
                    turn = d;
                    found = true;
                }
            }
        if (found && Math.abs(turn) > 1e-9) ghost.transform(AffineTransform.getRotateInstance(turn, at.x, at.y), false);
        Map<Atom, Atom> pairs = new IdentityHashMap<>();
        Set<Atom> taken = Collections.newSetFromMap(new IdentityHashMap<>());
        pairs.put(g, e);
        taken.add(e);
        for (Atom x : ghost.atoms) {
            if (x.group != null || pairs.containsKey(x)) continue;
            Atom y = nearest(target, x.x, x.y, Look.of(e).bond * 0.25, null);
            if (y != null && taken.add(y)) pairs.put(x, y);
        }
        return pairs;
    }

    /** Which atom stays when two become one: labels and hydrogens give way to carbon, carbon to other elements. */
    private static int rank(Atom a) {
        return a.label || a.sym.equals("H") ? 0 : a.sym.equals("C") ? 1 : 2;
    }

    /** Adds a page, joining the given pairs of atoms; what was added ends up selected. */
    static void place(Page p, Page add, Map<Atom, Atom> pairs) {
        Set<Bond> before = Collections.newSetFromMap(new IdentityHashMap<>());
        before.addAll(p.bonds);
        for (Atom g : pairs.keySet()) {
            Look look = pairs.get(g).look;
            Set<Atom> own = add.component(g);
            own.forEach(a -> a.look = look);
            for (Bond b : add.bonds) if (own.contains(b.a)) b.look = look;
        }
        Map<Atom, Atom> m = p.append(add, false);
        for (var e : pairs.entrySet()) {
            Atom from = m.get(e.getKey()), to = e.getValue();
            if (rank(from) > rank(to)) to.copyChemistry(from);
            // A fixed number of hydrogens is no longer right with the new bonds.
            to.hydrogens = -1;
            p.merge(from, to);
            m.put(e.getKey(), to);
        }
        if (!pairs.isEmpty()) Template.joinDoubles(p, add, m, before, pairs.values());
        p.reindex();
        p.selectAll(false);
        m.values().forEach(a -> a.sel = true);
        for (int i = p.figs.size() - add.figs.size(); i < p.figs.size(); i++) p.figs.get(i).sel = true;
        p.syncBondSelection();
    }
}
