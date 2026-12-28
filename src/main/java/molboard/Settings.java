package molboard;

import java.nio.file.Path;
import java.util.prefs.Preferences;

/** User preferences, persisted between sessions. */
final class Settings {
    static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");

    static final Preferences PREFS = Preferences.userRoot().node(System.getProperty("molboard.prefs", "molboard"));

    /** Dragging a corner of a structure also scales its text and lines. */
    static boolean scaleLook = PREFS.getBoolean("scaleLook", true);
    static boolean showErrors = PREFS.getBoolean("showErrors", true);
    static boolean fixedBonds = PREFS.getBoolean("fixedBonds", true);
    static boolean grid = PREFS.getBoolean("grid", false);
    static boolean snap = PREFS.getBoolean("snap", false);
    /** Indices of formulas are set while typing a text. */
    static boolean smartText = PREFS.getBoolean("smartText", true);
    /** New versions are downloaded when the program starts. */
    static boolean updates = PREFS.getBoolean("updates", true);
    static boolean dark = PREFS.getBoolean("dark", false);
    static boolean darkPage = PREFS.getBoolean("darkPage", false);
    /** Own colours of elements, over the standard ones. */
    static final java.util.Map<String, java.awt.Color> ELEMENT_COLORS = new java.util.TreeMap<>();
    /** Unit in which lengths are shown: mm, cm, pt or in. */
    static String unit = PREFS.get("unit", "mm");

    static {
        for (String s : "O=#d03030 N=#3560d0 S=#b08a00 P=#d07000 F=#209040 Cl=#209040 Br=#8a3a20 I=#7030a0".split(" ")) color(s);
        for (String s : PREFS.get("elementColors", "").split(" ")) color(s);
    }

    private static void color(String s) {
        int i = s.indexOf('=');
        if (i > 0) ELEMENT_COLORS.put(s.substring(0, i), java.awt.Color.decode(s.substring(i + 1)));
    }

    static final double GRID = 5;

    static void save() {
        PREFS.putBoolean("scaleLook", scaleLook);
        PREFS.putBoolean("showErrors", showErrors);
        PREFS.putBoolean("fixedBonds", fixedBonds);
        PREFS.put("unit", unit);
        StringBuilder b = new StringBuilder();
        ELEMENT_COLORS.forEach((k, v) -> b.append(k).append(String.format("=#%06x ", v.getRGB() & 0xFFFFFF)));
        PREFS.put("elementColors", b.toString().trim());
        PREFS.putBoolean("grid", grid);
        PREFS.putBoolean("snap", snap);
        PREFS.putBoolean("smartText", smartText);
        PREFS.putBoolean("updates", updates);
        PREFS.putBoolean("dark", dark);
        PREFS.putBoolean("darkPage", darkPage);
    }

    /** First existing program among the names in the folders, or null. */
    static Path program(java.util.List<String> dirs, String... names) {
        for (String n : names)
            for (String d : dirs)
                try {
                    // Entries of PATH may be quoted or damaged on Windows.
                    Path p = Path.of(d.replace("\"", ""), n + (WINDOWS ? ".exe" : ""));
                    if (!d.isBlank() && java.nio.file.Files.isRegularFile(p) && java.nio.file.Files.isExecutable(p)) return p;
                } catch (java.nio.file.InvalidPathException e) {
                    // not a folder
                }
        return null;
    }

    static java.util.List<String> searchPath() {
        return new java.util.ArrayList<>(java.util.List.of(System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator)));
    }

    /** Autosaves, user templates and the installed naming program live here. */
    static Path dataDir() {
        String set = System.getProperty("molboard.data"), local = System.getenv("LOCALAPPDATA");
        if (set != null) return Path.of(set);
        if (WINDOWS && local != null && !local.isBlank()) return Path.of(local, "MolBoard");
        String x = System.getenv("XDG_DATA_HOME");
        Path base = x != null && !x.isBlank() ? Path.of(x) : Path.of(System.getProperty("user.home"), ".local", "share");
        return base.resolve("molboard");
    }
}
