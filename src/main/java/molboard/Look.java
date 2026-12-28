package molboard;

import java.awt.Font;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * Appearance of atoms and bonds. Atoms and bonds without a look of their own use {@link #base}. A look attached to
 * an atom or bond is never modified, only replaced, so it can be shared. All lengths are in millimetres.
 */
final class Look {
    /** Default for everything that is newly drawn. */
    static Look base = new Look();

    // Labels
    String family = Font.SANS_SERIF;
    double size = 3.53;
    boolean bold, italic;
    /** Size of numbers and mapping marks relative to the symbol. */
    double index = 0.62;
    // Bonds
    double bond = 5.08;
    double line = 0.25;
    /** Distance of the lines of double and triple bonds. */
    double gap = 0.91;
    /** How much the second line of a double bond is shorter at each end. */
    double trim = 0.69;
    /** Width of wedges at the wide end, and of wavy bonds. */
    double wedge = 1.02;
    /** Distance of the strokes of hashed bonds. */
    double step = 0.6;
    /** Width of bold bonds. */
    double thick = 0.71;
    /** Arrow head length of coordinating bonds. */
    double arrow = 1.32;
    // What is shown
    /** Lone electron pairs as a line instead of two dots. */
    boolean pairLines;
    boolean terminal = true, carbons, hydrogens = true, colors;

    static Look of(Atom a) {
        return a.look != null ? a.look : base;
    }

    static Look of(Bond b) {
        return b.look != null ? b.look : base;
    }

    int style() {
        return (bold ? Font.BOLD : 0) | (italic ? Font.ITALIC : 0);
    }

    Look copy() {
        Look l = new Look();
        for (Field f : FIELDS) set(l, f, get(this, f));
        return l;
    }

    /** All dimensions multiplied. */
    Look scaled(double k) {
        Look l = copy();
        for (Field f : FIELDS)
            if (f.getType() == double.class && !f.getName().equals("index")) set(l, f, (double) get(l, f) * k);
        return l;
    }

    /** Copy with the named properties taken from another look. */
    Look with(Look o, Collection<String> names) {
        Look l = copy();
        for (Field f : FIELDS) if (names.contains(f.getName())) set(l, f, get(o, f));
        return l;
    }

    // ---- text form, used in documents and preferences ------------------------------------------

    private static final List<Field> FIELDS = Arrays.stream(Look.class.getDeclaredFields())
            .filter(f -> !Modifier.isStatic(f.getModifiers()) && !f.isSynthetic()).toList();

    static Object get(Look l, String name) {
        return get(l, FIELDS.stream().filter(f -> f.getName().equals(name)).findFirst().orElseThrow());
    }

    private static Object get(Look l, Field f) {
        try {
            return f.get(l);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void set(Look l, Field f, Object v) {
        try {
            f.set(l, v);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException(e);
        }
    }

    String encode() {
        StringBuilder b = new StringBuilder();
        for (Field f : FIELDS) {
            Object v = get(this, f);
            b.append(b.isEmpty() ? "" : ";").append(f.getName()).append('=')
                    .append(v instanceof Double d ? String.format(Locale.ROOT, "%.4f", d).replaceAll("\\.?0+$", "") : v.toString().replaceAll("[;=]", " "));
        }
        return b.toString();
    }

    /** Unknown or damaged entries keep their default. */
    static Look decode(String s) {
        Look l = new Look();
        for (String e : s.split(";")) {
            int i = e.indexOf('=');
            if (i < 0) continue;
            String v = e.substring(i + 1);
            for (Field f : FIELDS) {
                if (!f.getName().equals(e.substring(0, i))) continue;
                try {
                    if (f.getType() == double.class) {
                        double d = Double.parseDouble(v);
                        if (d >= 0 && d < 1000) set(l, f, d);
                    } else set(l, f, f.getType() == boolean.class ? (Object) Boolean.parseBoolean(v) : v);
                } catch (NumberFormatException x) {
                    // default stays
                }
            }
        }
        l.bond = Math.max(0.5, l.bond);
        l.size = Math.max(0.3, l.size);
        l.step = Math.max(0.05, l.step);
        return l;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof Look l && l.encode().equals(encode());
    }

    @Override
    public int hashCode() {
        return encode().hashCode();
    }

    // ---- named looks ---------------------------------------------------------------------------

    private static Look make(double bond, double size, double line, double gap, double wedge, double step, double thick) {
        Look l = new Look();
        l.bond = bond;
        l.size = size;
        l.line = line;
        l.gap = gap;
        l.trim = gap * 0.75;
        l.wedge = wedge;
        l.step = step;
        l.thick = thick;
        l.arrow = bond * 0.26;
        return l;
    }

    static final Map<String, Look> BUILT_IN = new LinkedHashMap<>();

    static {
        double pt = 25.4 / 72;
        BUILT_IN.put("Standard", new Look());
        Look acs = make(14.4 * pt, 10 * pt, 0.6 * pt, 14.4 * 0.18 * pt, 4 * pt, 2.5 * pt, 2 * pt);
        acs.terminal = false;
        BUILT_IN.put("Journal article (14.4 pt bonds)", acs);
        Look small = make(12.2 * pt, 7 * pt, 0.5 * pt, 12.2 * 0.2 * pt, 3.2 * pt, 1.8 * pt, 1.6 * pt);
        small.terminal = false;
        BUILT_IN.put("Compact article (12.2 pt bonds)", small);
        BUILT_IN.put("Thesis", make(6.5, 12 * pt, 0.3, 1.15, 1.35, 0.7, 0.9));
        Look slides = make(12, 24 * pt, 0.75, 2.2, 2.6, 1.6, 2);
        slides.bold = true;
        BUILT_IN.put("Slides and posters", slides);
        Look school = make(8, 16 * pt, 0.4, 1.4, 1.6, 0.9, 1.1);
        school.carbons = true;
        BUILT_IN.put("Teaching, all atoms shown", school);
        Look colour = new Look();
        colour.colors = true;
        BUILT_IN.put("Coloured elements", colour);
    }

    static Map<String, Look> saved() {
        Map<String, Look> m = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        var node = Settings.PREFS.node("looks");
        try {
            for (String k : node.keys()) m.put(k, decode(node.get(k, "")));
        } catch (java.util.prefs.BackingStoreException e) {
            System.err.println("Cannot read saved styles: " + e.getMessage());
        }
        return m;
    }

    static void save(String name, Look l) {
        Settings.PREFS.node("looks").put(name, l.encode());
    }

    static void delete(String name) {
        Settings.PREFS.node("looks").remove(name);
    }

    static void setBase(Look l) {
        base = l;
        Settings.PREFS.put("look", l.encode());
    }

    // ---- editing -------------------------------------------------------------------------------

    /** Changes properties of the selected atoms and bonds, or of everything when nothing is selected. */
    static void apply(Page p, Look source, Collection<String> names, boolean atoms, boolean bonds) {
        boolean all = p.selectedAtoms().isEmpty() && p.bonds.stream().noneMatch(b -> b.sel);
        Map<Look, Look> shared = new HashMap<>();
        if (atoms) for (Atom a : p.atoms) if (all || a.sel) a.look = shared.computeIfAbsent(of(a), l -> l.with(source, names));
        if (bonds) for (Bond b : p.bonds) if (all || b.sel) b.look = shared.computeIfAbsent(of(b), l -> l.with(source, names));
    }

    static final Set<String> ALL;

    static {
        Set<String> s = new LinkedHashSet<>();
        FIELDS.forEach(f -> s.add(f.getName()));
        ALL = Collections.unmodifiableSet(s);
    }

    /** Loads the default look; settings of older versions are taken over. */
    static void load() {
        String s = Settings.PREFS.get("look", null);
        if (s != null) {
            base = decode(s);
            return;
        }
        double bond = Settings.PREFS.getDouble("bond", 5.08), k = bond / 5.08;
        Look l = new Look();
        if (Math.abs(k - 1) > 1e-6) l = make(bond, l.size, l.line, 0.91 * k, 1.02 * k, 0.6, 0.71 * k);
        l.size = Settings.PREFS.getDouble("font", 3.53);
        l.line = Settings.PREFS.getDouble("line", 0.25);
        l.terminal = Settings.PREFS.getBoolean("terminalCarbons", true);
        l.colors = Settings.PREFS.getBoolean("colorAtoms", false);
        base = l;
    }

    static {
        load();
    }
}
