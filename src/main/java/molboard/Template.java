package molboard;

import java.awt.geom.AffineTransform;
import java.util.*;

/** A fragment that can be stamped on the page, attached to an atom or fused to a bond. */
final class Template {
    final String name;
    /** Geometry with bonds of length 1. */
    final Page page;
    /** Index of the atom that forms the new bond. */
    int attach;
    /** Direction in which the attachment atom faces the rest of the molecule. */
    double out;
    /** Index of the bond used for fusing, or -1. */
    int fuse = -1;

    private static final Map<String, Template> CACHE = new HashMap<>();

    Template(String name, Page page) {
        this.name = name;
        this.page = page;
    }

    /** SMILES may begin with "*" to mark the attachment point. */
    static Template fromSmiles(String name, String smiles) {
        return CACHE.computeIfAbsent(smiles, s -> {
            try {
                Page p = Chem.fromSmiles(s);
                Atom r = s.startsWith("*") ? p.atoms.get(0) : null;
                Atom head = r == null ? null : r.bonds.get(0).other(r);
                double dir = r == null ? 0 : Math.atan2(r.y - head.y, r.x - head.x);
                if (r != null) p.remove(r);
                for (Atom a : p.atoms) a.hydrogens = a.sym.equals("H") ? -1 : a.hydrogens;
                Template t = fromPage(name, p, head);
                if (r != null) t.out = dir;
                return t;
            } catch (org.openscience.cdk.exception.CDKException e) {
                throw new IllegalArgumentException("Bad template " + name + ": " + s, e);
            }
        });
    }

    /** Uses the given atom as attachment point; null picks a sensible one. */
    static Template fromPage(String name, Page src, Atom head) {
        int headIndex = head == null ? -1 : src.atoms.indexOf(head);
        Page p = src.copy();
        p.selectAll(false);
        // Stamped copies look like their surroundings.
        p.atoms.forEach(a -> a.look = null);
        p.bonds.forEach(b -> b.look = null);
        double len = 0;
        for (Bond b : p.bonds) len += b.length();
        double k = p.bonds.isEmpty() ? 1 / Look.base.bond : p.bonds.size() / len;
        p.transform(AffineTransform.getScaleInstance(k, k), false);
        Template t = new Template(name, p);
        if (headIndex < 0) {
            headIndex = 0;
            for (int i = 0; i < p.atoms.size(); i++) {
                Atom a = p.atoms.get(i);
                if (!a.bonds.isEmpty() && Elements.hydrogens(a) > 0 && a.sym.equals("C")) {
                    headIndex = i;
                    break;
                }
            }
        }
        t.attach = headIndex;
        if (!p.atoms.isEmpty()) t.out = Ops.newBondAngle(p.atoms.get(headIndex));
        for (int i = 0; i < p.bonds.size() && t.fuse < 0; i++) {
            Bond b = p.bonds.get(i);
            if (p.isRingBond(b) && b.a.bonds.size() == 2 && b.b.bonds.size() == 2) t.fuse = i;
        }
        if (t.fuse < 0 && !p.bonds.isEmpty()) t.fuse = 0;
        return t;
    }

    static Template ring(int n, boolean aromatic) {
        Page p = new Page();
        double r = 0.5 / Math.sin(Math.PI / n);
        for (int i = 0; i < n; i++) {
            double t = -Math.PI / 2 + 2 * Math.PI * i / n + (n == 4 ? Math.PI / 4 : 0);
            p.addAtom(new Atom("C", r * Math.cos(t), r * Math.sin(t)));
        }
        for (int i = 0; i < n; i++) p.addBond(p.atoms.get(i), p.atoms.get((i + 1) % n), aromatic && i % 2 == 0 ? 2 : 1);
        return fromPage(aromatic ? "benzene" : "ring" + n, p, null);
    }

    /** Copy with the attachment atom at (x, y) and the body pointing in direction dir. */
    Page placed(double x, double y, double dir, double bond, boolean mirror) {
        Page p = page.copy();
        Atom h = p.atoms.get(attach);
        AffineTransform t = new AffineTransform();
        t.translate(x, y);
        t.rotate(dir);
        t.scale(bond, mirror ? -bond : bond);
        t.rotate(Math.PI - out);
        t.translate(-h.x, -h.y);
        moveOnly(p, t);
        return p;
    }

    /** Copy centred at (x, y) in the orientation it was drawn in. */
    Page centred(double x, double y, double bond, boolean mirror) {
        Page p = page.copy();
        var b = p.bounds(false);
        AffineTransform t = new AffineTransform();
        t.translate(x, y);
        t.scale(mirror ? -bond : bond, bond);
        t.translate(-b.getCenterX(), -b.getCenterY());
        moveOnly(p, t);
        return p;
    }

    /** Copy whose fusing bond lies on the given one, body on the chosen side. */
    Page fused(Bond on, boolean flip) {
        Page p = page.copy();
        Bond f = p.bonds.get(fuse);
        double side = 0;
        for (Atom a : p.atoms) side += cross(f.a, f.b, a);
        AffineTransform t = new AffineTransform();
        t.translate(on.a.x, on.a.y);
        t.rotate(Math.atan2(on.b.y - on.a.y, on.b.x - on.a.x));
        double k = on.length() / f.length();
        t.scale(k, (side > 0) != flip ? k : -k);
        t.rotate(-Math.atan2(f.b.y - f.a.y, f.b.x - f.a.x));
        t.translate(-f.a.x, -f.a.y);
        moveOnly(p, t);
        return p;
    }

    /** Mirroring keeps the wedges meaningful by swapping up and down. */
    private static void moveOnly(Page p, AffineTransform t) {
        p.transform(t, false);
        if (t.getDeterminant() < 0)
            for (Bond b : p.bonds)
                b.style = b.style == Bond.Style.UP ? Bond.Style.DOWN : b.style == Bond.Style.DOWN ? Bond.Style.UP : b.style;
    }

    static double cross(Atom a, Atom b, Atom c) {
        return (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x);
    }

    /** Which side of the bond is emptier? True when the body should go to the negative side. */
    private static boolean flipFor(Page p, Bond on) {
        double s = 0;
        for (Atom n : new Atom[]{on.a, on.b})
            for (Bond b : n.bonds) if (b != on) s += Math.signum(Math.round(cross(on.a, on.b, b.other(n)) * 1e6));
        return s > 0;
    }

    /** What stamping at this place would add, for the preview. */
    Page preview(Page p, double x, double y, Atom atom, Bond bond, boolean replace, boolean mirror) {
        double L = atom != null ? Look.of(atom).bond : Look.base.bond;
        if (atom != null) {
            double dir = Ops.newBondAngle(atom);
            if (replace) return placed(atom.x, atom.y, dir, L, mirror);
            return placed(atom.x + L * Math.cos(dir), atom.y + L * Math.sin(dir), dir, L, mirror);
        }
        if (bond != null && fuse >= 0) return fused(bond, flipFor(p, bond) != mirror);
        return centred(x, y, L, mirror);
    }

    /** Stamps the template; the caller has recorded an undo checkpoint. */
    void stamp(Page p, double x, double y, Atom atom, Bond bond, boolean replace, boolean mirror) {
        Page f = preview(p, x, y, atom, bond, replace, mirror);
        Set<Bond> before = Collections.newSetFromMap(new IdentityHashMap<>());
        before.addAll(p.bonds);
        Map<Atom, Atom> m = p.append(f, false);
        Look look = atom != null ? atom.look : bond != null ? bond.look : null;
        if (look != null) {
            m.values().forEach(a -> a.look = look);
            for (Bond b : p.bonds) if (!before.contains(b)) b.look = look;
        }
        if (atom != null) {
            Atom h = m.get(f.atoms.get(attach));
            if (replace) {
                atom.copyChemistry(h);
                p.merge(h, atom);
            } else {
                p.addBond(atom, h, 1).look = look;
            }
        } else if (bond != null && fuse >= 0) {
            Bond fb = f.bonds.get(fuse);
            Atom a = m.get(fb.a), b = m.get(fb.b);
            Atom ta = bond.a, tb = bond.b;
            p.merge(a, ta);
            p.merge(b, tb);
            List<Atom> fresh = new ArrayList<>();
            for (Atom q : m.values()) if (q != a && q != b) fresh.add(q);
            joinOverlaps(p, fresh, m);
            fixDoubles(p, f, fb, m, ta, tb, before);
        }
        p.reindex();
    }

    /** Fusing two unsaturated rings may overload the shared atoms: redistribute the double bonds of the new one. */
    private static void fixDoubles(Page p, Page f, Bond fb, Map<Atom, Atom> m, Atom ta, Atom tb, Set<Bond> before) {
        Set<Atom> sp2 = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Bond> added = new ArrayList<>();
        for (Bond b : f.bonds) {
            Atom x = b.a == fb.a ? ta : b.a == fb.b ? tb : m.get(b.a), y = b.b == fb.a ? ta : b.b == fb.b ? tb : m.get(b.b);
            Bond e = p.bondBetween(x, y);
            if (e == null) continue;
            if (!before.contains(e)) added.add(e);
            if (b.order == 2) {
                sp2.add(x);
                sp2.add(y);
            }
        }
        if (sp2.isEmpty()) return;
        Bond shared = p.bondBetween(ta, tb);
        if (shared.order == 1) added.add(shared);
        redistribute(sp2, added);
    }

    /** Gives the bonds as many double bonds as fit, at most one at each of the atoms. */
    private static void redistribute(Set<Atom> sp2, List<Bond> bonds) {
        for (Bond e : bonds) if (e.order == 2) e.order = 1;
        sp2.removeIf(a -> a.bonds.stream().anyMatch(b -> b.order > 1));
        // A shared atom that is already saturated cannot take part.
        sp2.removeIf(a -> Elements.hydrogens(a) == 0);
        List<Bond> usable = new ArrayList<>();
        for (Bond e : bonds) if (sp2.contains(e.a) && sp2.contains(e.b)) usable.add(e);
        List<Bond> best = new ArrayList<>();
        match(usable, 0, Collections.newSetFromMap(new IdentityHashMap<>()), new ArrayList<>(), best, sp2.size() / 2, new int[]{300_000});
        for (Bond e : best) e.order = 2;
    }

    /**
     * After atoms of a placed structure were joined with others: when a shared atom has too many bonds, or a double bond got
     * lost on an existing single one, the placed conjugated system around the shared atoms gets its double bonds anew.
     */
    static void joinDoubles(Page p, Page f, Map<Atom, Atom> m, Set<Bond> before, Collection<Atom> joined) {
        Set<Atom> sp2 = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Bond> bonds = new ArrayList<>();
        boolean needed = joined.stream().anyMatch(Elements::overloaded);
        for (Bond b : f.bonds) {
            Atom x = m.get(b.a), y = m.get(b.b);
            Bond e = p.bondBetween(x, y);
            if (e == null) continue;
            if (b.order == 2) {
                sp2.add(x);
                sp2.add(y);
                if (before.contains(e) && e.order == 1) needed = true;
            }
            if (b.order < 3 && b.style == Bond.Style.PLAIN && e.style == Bond.Style.PLAIN && (!before.contains(e) || e.order == 1)) bonds.add(e);
        }
        if (!needed) return;
        // Leave parts alone that are not conjugated with the place of joining.
        Set<Atom> near = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Atom> q = new ArrayDeque<>();
        for (Atom a : joined) if (sp2.contains(a) && near.add(a)) q.add(a);
        while (!q.isEmpty()) {
            Atom a = q.poll();
            for (Bond b : bonds) if ((b.a == a || b.b == a) && sp2.contains(b.other(a)) && near.add(b.other(a))) q.add(b.other(a));
        }
        bonds.removeIf(b -> !near.contains(b.a) || !near.contains(b.b));
        redistribute(near, bonds);
    }

    private static void match(List<Bond> e, int i, Set<Atom> used, List<Bond> cur, List<Bond> best, int goal, int[] budget) {
        if (cur.size() > best.size()) {
            best.clear();
            best.addAll(cur);
        }
        if (--budget[0] < 0 || best.size() >= goal || i == e.size() || cur.size() + e.size() - i <= best.size()) return;
        Bond b = e.get(i);
        if (!used.contains(b.a) && !used.contains(b.b)) {
            used.add(b.a);
            used.add(b.b);
            cur.add(b);
            match(e, i + 1, used, cur, best, goal, budget);
            cur.remove(cur.size() - 1);
            used.remove(b.a);
            used.remove(b.b);
        }
        match(e, i + 1, used, cur, best, goal, budget);
    }

    /** Peri-fusion: new atoms landing on existing ones become the same atom. */
    private static void joinOverlaps(Page p, List<Atom> fresh, Map<Atom, Atom> m) {
        for (Atom a : fresh)
            for (Atom o : List.copyOf(p.atoms))
                if (o != a && !fresh.contains(o) && o.dist(a.x, a.y) < Look.base.bond * 0.15 && p.atoms.contains(a)) {
                    p.merge(a, o);
                    m.replaceAll((k, v) -> v == a ? o : v);
                }
    }
}
