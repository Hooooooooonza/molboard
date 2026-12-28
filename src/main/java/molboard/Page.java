package molboard;

import java.awt.geom.AffineTransform;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.util.*;

/** One sheet of a document: atoms, bonds and figures. List order is the drawing order. */
final class Page {
    String name = "";
    final List<Atom> atoms = new ArrayList<>();
    final List<Bond> bonds = new ArrayList<>();
    final List<Fig> figs = new ArrayList<>();
    private List<List<Atom>> rings;
    /** Atoms standing for the middle of several others. */
    final List<Atom> anchors = new ArrayList<>();

    Page copy() {
        Page p = new Page();
        p.name = name;
        p.append(this, false);
        return p;
    }

    /** Copy containing only the selected objects; bonds come along when both ends do. */
    Page copySelected() {
        Page p = new Page();
        p.append(this, true);
        return p;
    }

    /** Appends copies of everything (or only what is selected) from another page. */
    Map<Atom, Atom> append(Page o, boolean selectedOnly) {
        Map<Atom, Atom> m = new IdentityHashMap<>();
        int g0 = maxGroup();
        for (Atom a : o.atoms)
            if (!selectedOnly || (a.group == null ? a.sel : a.group.stream().allMatch(x -> x.sel))) {
                Atom c = a.copy();
                m.put(a, c);
                atoms.add(c);
            }
        for (Bond b : o.bonds) {
            Atom x = m.get(b.a), y = m.get(b.b);
            if (x != null && y != null) bonds.add(b.copy(x, y));
        }
        for (Atom a : m.keySet()) {
            Atom c = m.get(a);
            if (a.group != null) c.group = new ArrayList<>(a.group.stream().map(m::get).toList());
            if (c.gid > 0) c.gid += g0;
        }
        for (Fig f : o.figs) {
            boolean take = f.on == null ? !selectedOnly || f.sel : f.on.stream().allMatch(m::containsKey);
            if (!take) continue;
            Fig c = f.copy();
            if (f.on != null) c.on = new ArrayList<>(f.on.stream().map(m::get).toList());
            if (c.gid > 0) c.gid += g0;
            figs.add(c);
        }
        reindex();
        return m;
    }

    int maxGroup() {
        int n = 0;
        for (Atom a : atoms) n = Math.max(n, a.gid);
        for (Fig f : figs) n = Math.max(n, f.gid);
        return n;
    }

    /** Anchors follow the atoms they belong to. */
    void place() {
        for (Atom a : anchors) {
            a.x = a.y = 0;
            for (Atom b : a.group) {
                a.x += b.x / a.group.size();
                a.y += b.y / a.group.size();
            }
        }
    }

    /** Drops references to atoms that no longer exist, and what is left without meaning. */
    private void prune() {
        anchors.clear();
        if (atoms.stream().noneMatch(a -> a.group != null) && figs.stream().noneMatch(f -> f.on != null)) return;
        Set<Atom> live = Collections.newSetFromMap(new IdentityHashMap<>());
        live.addAll(atoms);
        Set<Atom> dead = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Atom a : atoms) {
            if (a.group == null) continue;
            a.group.removeIf(x -> !live.contains(x));
            if (a.group.size() < 2 || bonds.stream().noneMatch(b -> b.a == a || b.b == a)) dead.add(a);
            else anchors.add(a);
        }
        if (!dead.isEmpty()) {
            bonds.removeIf(b -> dead.contains(b.a) || dead.contains(b.b));
            atoms.removeIf(dead::contains);
        }
        figs.removeIf(f -> f.on != null && !live.containsAll(f.on));
        place();
    }

    void reindex() {
        prune();
        for (Atom a : atoms) a.bonds.clear();
        for (Bond b : bonds) {
            b.a.bonds.add(b);
            b.b.bonds.add(b);
        }
        rings = null;
    }

    Atom addAtom(Atom a) {
        atoms.add(a);
        rings = null;
        return a;
    }

    Bond addBond(Atom a, Atom b, int order) {
        Bond e = bondBetween(a, b);
        if (e != null || a == b) return e;
        e = new Bond(a, b, order);
        e.look = a.look;
        bonds.add(e);
        a.bonds.add(e);
        b.bonds.add(e);
        rings = null;
        return e;
    }

    Bond bondBetween(Atom a, Atom b) {
        for (Bond e : a.bonds) if (e.other(a) == b) return e;
        return null;
    }

    /** Removes the selection; atoms take their bonds with them. */
    void deleteSelected() {
        bonds.removeIf(b -> b.sel || b.a.sel || b.b.sel);
        atoms.removeIf(a -> a.sel);
        figs.removeIf(f -> f.sel);
        reindex();
    }

    void remove(Atom a) {
        bonds.removeIf(b -> b.a == a || b.b == a);
        atoms.remove(a);
        reindex();
    }

    /** Replaces atom {@code from} by {@code to}, re-attaching its bonds. */
    void merge(Atom from, Atom to) {
        if (from == to) return;
        for (Iterator<Bond> it = bonds.iterator(); it.hasNext(); ) {
            Bond b = it.next();
            if (b.a != from && b.b != from) continue;
            Atom o = b.other(from);
            boolean dup = o == to;
            for (Bond e : bonds) if (e != b && e.other(o) == to && (e.a == o || e.b == o)) dup = true;
            if (dup) it.remove();
            else if (b.a == from) b.a = to;
            else b.b = to;
        }
        atoms.remove(from);
        for (Atom a : atoms) if (a.group != null) replace(a.group, from, to);
        for (Fig f : figs) if (f.on != null) replace(f.on, from, to);
        reindex();
    }

    private static void replace(List<Atom> l, Atom from, Atom to) {
        if (l.contains(to)) l.remove(from);
        else l.replaceAll(x -> x == from ? to : x);
    }

    boolean isEmpty() {
        return atoms.isEmpty() && figs.isEmpty();
    }

    boolean hasSelection() {
        return atoms.stream().anyMatch(a -> a.sel) || bonds.stream().anyMatch(b -> b.sel) || figs.stream().anyMatch(f -> f.sel);
    }

    void selectAll(boolean on) {
        atoms.forEach(a -> a.sel = on);
        bonds.forEach(b -> b.sel = on);
        figs.forEach(f -> f.sel = on);
    }

    /** A bond counts as selected when both of its ends are. */
    void syncBondSelection() {
        for (Bond b : bonds) b.sel = b.a.sel && b.b.sel;
    }

    List<Atom> selectedAtoms() {
        List<Atom> l = new ArrayList<>();
        for (Atom a : atoms) if (a.sel) l.add(a);
        return l;
    }

    /** All atoms connected to the given one, itself included. */
    Set<Atom> component(Atom start) {
        return reach(start, null);
    }

    /** Atoms reachable from start without crossing the given bond. */
    Set<Atom> reach(Atom start, Bond without) {
        Set<Atom> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Atom> q = new ArrayDeque<>(List.of(start));
        seen.add(start);
        while (!q.isEmpty()) {
            Atom a = q.poll();
            for (Bond b : a.bonds) if (b != without && seen.add(b.other(a))) q.add(b.other(a));
            for (Atom c : anchors)
                if (c == a) {
                    for (Atom x : c.group) if (seen.add(x)) q.add(x);
                } else if (c.group.contains(a) && seen.add(c)) q.add(c);
        }
        return seen;
    }

    List<List<Atom>> components(Collection<Atom> of) {
        List<List<Atom>> out = new ArrayList<>();
        Set<Atom> done = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Atom a : of) {
            if (done.contains(a)) continue;
            Set<Atom> c = component(a);
            done.addAll(c);
            List<Atom> l = new ArrayList<>();
            for (Atom x : atoms) if (c.contains(x)) l.add(x);
            out.add(l);
        }
        return out;
    }

    /** The smallest ring through every ring bond, without duplicates; atoms in ring order. */
    List<List<Atom>> rings() {
        if (rings != null) return rings;
        List<List<Atom>> out = new ArrayList<>();
        Set<Set<Atom>> seen = new HashSet<>();
        for (Bond b : bonds) {
            Map<Atom, Atom> prev = new IdentityHashMap<>();
            Deque<Atom> q = new ArrayDeque<>(List.of(b.a));
            prev.put(b.a, b.a);
            while (!q.isEmpty() && !prev.containsKey(b.b)) {
                Atom a = q.poll();
                for (Bond e : a.bonds) {
                    if (e == b || prev.containsKey(e.other(a))) continue;
                    prev.put(e.other(a), a);
                    q.add(e.other(a));
                }
            }
            if (!prev.containsKey(b.b)) continue;
            List<Atom> r = new ArrayList<>();
            for (Atom a = b.b; a != b.a; a = prev.get(a)) r.add(a);
            r.add(b.a);
            if (seen.add(new HashSet<>(r))) out.add(r);
        }
        out.sort(Comparator.comparingInt(List::size));
        return rings = out;
    }

    /** Six-membered rings with three alternating double bonds. */
    List<List<Atom>> aromaticRings() {
        List<List<Atom>> out = new ArrayList<>();
        for (List<Atom> r : rings()) {
            if (r.size() != 6) continue;
            int d = 0;
            for (int i = 0; i < 6; i++) if (bondBetween(r.get(i), r.get((i + 1) % 6)).order == 2) d++;
            boolean all = true;
            for (Atom a : r) {
                boolean has = false;
                for (Bond b : a.bonds) if (b.order == 2 && isRingBond(b)) has = true;
                all &= has;
            }
            if (d == 3 || (all && d == 2)) out.add(r);
        }
        return out;
    }

    boolean isRingBond(Bond b) {
        for (List<Atom> r : rings()) if (r.contains(b.a) && r.contains(b.b)) return true;
        return false;
    }

    Rectangle2D bounds(boolean selectedOnly) {
        Rectangle2D r = null;
        for (Atom a : atoms) if (!selectedOnly || a.sel) r = union(r, new Rectangle2D.Double(a.x, a.y, 0, 0));
        for (Bond b : bonds)
            if (selectedOnly && b.sel) {
                r = union(r, new Rectangle2D.Double(b.a.x, b.a.y, 0, 0));
                r = union(r, new Rectangle2D.Double(b.b.x, b.b.y, 0, 0));
            }
        for (Fig f : figs) if (!selectedOnly || f.sel) r = union(r, f.bounds());
        return r;
    }

    private static Rectangle2D union(Rectangle2D a, Rectangle2D b) {
        return a == null ? (Rectangle2D) b.clone() : a.createUnion(b);
    }

    /** Transforms the selected atoms and figures (or everything). */
    void transform(AffineTransform t, boolean selectedOnly) {
        boolean mirror = t.getDeterminant() < 0;
        Point2D.Double p = new Point2D.Double();
        for (Atom a : atoms) {
            if (selectedOnly && !a.sel) continue;
            p.setLocation(a.x, a.y);
            t.transform(p, p);
            a.x = p.x;
            a.y = p.y;
            if (mirror && t.getScaleX() < 0) {
                if (a.hpos == Atom.H_LEFT) a.hpos = Atom.H_RIGHT;
                else if (a.hpos == Atom.H_RIGHT) a.hpos = Atom.H_LEFT;
            }
        }
        if (mirror)
            for (Bond b : bonds) {
                if (selectedOnly && !(b.a.sel && b.b.sel)) continue;
                if (b.side == Bond.SIDE_LEFT) b.side = Bond.SIDE_RIGHT;
                else if (b.side == Bond.SIDE_RIGHT) b.side = Bond.SIDE_LEFT;
            }
        for (Fig f : figs) if ((!selectedOnly || f.sel) && f.on == null) f.transform(t);
        place();
    }
}
