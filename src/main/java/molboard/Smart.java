package molboard;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Recognises formulas, ions and similar things in written text, so that their indices need not be set by hand. */
final class Smart {
    /** New text for the characters start..end of the input, with the index (1 lower, -1 upper) of every character. */
    record Fix(int start, int end, String text, int[] script) {}

    private static final Set<String> ELEMENTS = Elements.ALL.keySet();
    private static final Pattern BODY, UNIT;
    private static final String COUNT = "(?:[2-9]|[1-9]\\d{1,2})";

    static {
        Set<String> all = new LinkedHashSet<>(ELEMENTS);
        all.addAll(List.of("D", "Me", "Et", "Ph", "Bu", "Bn", "Bz", "Ts", "Tf", "Ar", "R", "iPr", "tBu", "nBu", "acac", "bpy", "phen", "py", "en", "cod"));
        List<String> l = new ArrayList<>(all);
        l.sort(Comparator.comparingInt(String::length).reversed().thenComparing(Comparator.naturalOrder()));
        String atom = "(?:" + String.join("|", l) + ")", unit = atom + COUNT + "?", close = "[)\\]](?:" + COUNT + "|[nmx](?![a-z]))?";
        String inner = "(?:" + unit + ")+", nested = "(?:" + unit + "|[(\\[]" + inner + close + ")+";
        UNIT = Pattern.compile(atom);
        BODY = Pattern.compile("(\\d{0,3})((?:" + unit + "|[(\\[]" + nested + close + ")+)(?:(\\^?)(\\d?[+\\-−]))?((?:\\((?:s|l|g|aq)\\))?)");
    }

    /** Molecules of a single element; other letters with a number are more often names of something else. */
    private static final Set<String> MOLECULES = Set.of("H2", "D2", "N2", "O2", "O3", "F2", "Cl2", "Br2", "I2", "P4", "S8");
    private static final Set<String> CATIONS = Set.of("H", "D", "Li", "Na", "K", "Rb", "Cs", "Ag", "Cu", "Tl", "Au"), ANIONS = Set.of("F", "Cl", "Br", "I", "H", "D");
    /** Ions without any number in them; elsewhere a dash at the end is just a dash. */
    private static final Set<String> SMALL_IONS = Set.of("OH-", "HO-", "CN-", "NC-", "SCN-", "NCS-", "OCN-", "NCO-", "ClO-", "BrO-", "IO-", "HS-", "SH-", "RO-", "MeO-", "EtO-",
            "tBuO-", "iPrO-", "PhO-", "PhS-", "RS-", "NO+", "HO+");
    /** Ions where the number is a count, not a charge. */
    private static final Set<String> TRIATOMIC = Set.of("I3-", "Br3-", "N3-", "Cl3-");
    /** Terms with a fixed way of writing; the mask has d for a lower index. */
    private static final Map<String, String> TERMS = Map.ofEntries(Map.entry("pKa", "..d"), Map.entry("pKb", "..d"), Map.entry("pKw", "..d"), Map.entry("SN1", ".d."), Map.entry("SN2", ".d."),
            Map.entry("SNAr", ".d.."), Map.entry("IC50", "..dd"), Map.entry("EC50", "..dd"), Map.entry("LD50", "..dd"), Map.entry("LC50", "..dd"), Map.entry("GI50", "..dd"), Map.entry("ED50", "..dd"));
    private static final Map<String, String> SIGNS = Map.of("->", "→", "-->", "→", "<-", "←", "<->", "↔", "<=>", "⇌", "+/-", "±", "+-", "±");
    private static final Pattern NMR = Pattern.compile("(?:^|[\\s(])((?:\\d{1,3}[A-Z][a-z]?|\\{\\d{1,3}[A-Z][a-z]?\\}|[–,-](?=\\d))+)[ -]NMR$");
    private static final Pattern POWER = Pattern.compile("(.*[^\\s^])\\^([+\\-−]?[0-9A-Za-z.]{1,6}[+\\-−]?)"), INDEX = Pattern.compile("(\\p{L}{1,3})_([\\p{L}0-9/,+\\-]{1,6})");

    /** What to do with the last word of a line, just after it was typed; null when nothing. */
    static Fix fix(String line) {
        Matcher n = NMR.matcher(line);
        if (n.find()) {
            String s = n.group(1);
            int[] k = new int[s.length()];
            for (int i = 0; i < k.length; i++) if (Character.isDigit(s.charAt(i))) k[i] = -1;
            return new Fix(n.start(1), n.end(1), s, k);
        }
        int b = line.length(), a = b;
        while (a > 0 && !Character.isWhitespace(line.charAt(a - 1))) a--;
        String w = line.substring(a, b);
        if (w.isEmpty() || w.length() > 60) return null;
        if (SIGNS.containsKey(w)) return new Fix(a, b, SIGNS.get(w), new int[1]);
        // Punctuation around the word does not belong to it.
        while (b > a && ".,;:!?\"'“”…".indexOf(line.charAt(b - 1)) >= 0 || b > a && unpaired(line, a, b, false)) b--;
        while (b > a && "\"'„“".indexOf(line.charAt(a)) >= 0 || b > a && unpaired(line, a, b, true)) a++;
        w = line.substring(a, b);
        String mask = TERMS.get(w);
        if (mask != null) return new Fix(a, b, w, mask.chars().map(c -> c == 'd' ? 1 : 0).toArray());
        // Words joined by a slash, a dot and the like are judged one by one; so are both sides of a dash.
        StringBuilder out = new StringBuilder();
        List<Integer> script = new ArrayList<>();
        boolean any = false;
        for (int i = 0, j; i < w.length(); i = j + 1) {
            j = i;
            while (j < w.length() && !separator(w, i, j)) j++;
            any |= word(w.substring(i, j), w.length() == j - i || w.indexOf('-') < 0, out, script);
            if (j < w.length()) {
                out.append(w.charAt(j));
                script.add(0);
            }
        }
        return any ? new Fix(a, b, out.toString(), script.stream().mapToInt(x -> x).toArray()) : null;
    }

    private static boolean unpaired(String s, int a, int b, boolean first) {
        char c = s.charAt(first ? a : b - 1);
        int i = (first ? "([{" : ")]}").indexOf(c);
        if (i < 0) return false;
        int open = 0;
        for (int k = a; k < b; k++) open += s.charAt(k) == "([{".charAt(i) ? 1 : s.charAt(k) == ")]}".charAt(i) ? -1 : 0;
        return first ? open > 0 : open < 0;
    }

    private static boolean separator(String s, int from, int i) {
        char c = s.charAt(i);
        if ("/·•*×–—=≡→⇌,:".indexOf(c) >= 0) return s.lastIndexOf('_', i) < from;
        if ("+-−".indexOf(c) < 0 || i == from || i + 1 >= s.length()) return false;
        char d = s.charAt(i + 1);
        return s.charAt(i - 1) != '^' && s.charAt(i - 1) != '_' && (Character.isLetterOrDigit(d) || d == '(' || d == '[');
    }

    private static void put(StringBuilder out, List<Integer> script, String s, int k) {
        out.append(s);
        for (int i = 0; i < s.length(); i++) script.add(k);
    }

    private static boolean word(String s, boolean alone, StringBuilder out, List<Integer> script) {
        int[] k = formula(s, alone);
        if (k != null) {
            for (int i = 0; i < k.length; i++)
                if (s.charAt(i) != '^') put(out, script, s.substring(i, i + 1), k[i]);
            return true;
        }
        Matcher m = POWER.matcher(s);
        if (m.matches()) {
            put(out, script, m.group(1), 0);
            put(out, script, m.group(2), -1);
            return true;
        }
        m = INDEX.matcher(s);
        if (m.matches()) {
            put(out, script, m.group(1), 0);
            put(out, script, m.group(2), 1);
            return true;
        }
        put(out, script, s, 0);
        return false;
    }

    /** Indices of a formula with an optional charge; null when the word does not look like one. */
    private static int[] formula(String s, boolean alone) {
        Matcher m = BODY.matcher(s);
        if (!m.matches()) return null;
        String body = m.group(2), charge = m.group(4) == null ? "" : m.group(4), state = m.group(5);
        boolean caret = m.group(3) != null && !m.group(3).isEmpty(), digits = body.chars().anyMatch(Character::isDigit);
        List<String> atoms = new ArrayList<>();
        for (Matcher u = UNIT.matcher(body); u.find(); ) atoms.add(u.group());
        int chargeAt = s.length() - state.length() - charge.length();
        if (!charge.isEmpty() && !caret) {
            // The digits before the sign: Ca2+ is a charge, NH4+ a count, SO42- one of each, [Fe(CN)6]3- a charge.
            int end = m.end(2), run = end;
            while (Character.isDigit(s.charAt(run - 1))) run--;
            String ion = body + charge;
            if (charge.length() == 1 && end > run && !TRIATOMIC.contains(ion) && (end - run > 1 || atoms.size() == 1 || s.charAt(run - 1) == ']')) chargeAt--;
            boolean count = body.substring(0, chargeAt - m.start(2)).chars().anyMatch(Character::isDigit), minus = !charge.endsWith("+");
            boolean ok = SMALL_IONS.contains(ion.replace('−', '-')) || s.charAt(chargeAt - 1) == ']'
                    || (atoms.size() == 1 ? chargeAt < s.length() - state.length() - 1 || TRIATOMIC.contains(ion) || (minus ? ANIONS : CATIONS).contains(body) : count);
            if (!ok) return null;
            // CH3- is a group hanging on something, not an ion.
            if (minus && count && atoms.stream().allMatch(x -> x.equals("C") || x.equals("H"))) chargeAt = s.length();
            digits |= count;
        } else if (charge.isEmpty()) {
            if (!digits && body.indexOf(")n") < 0 && body.indexOf(")x") < 0 && body.indexOf("]n") < 0) return null;
            if (new HashSet<>(atoms).size() < 2 && !(alone && MOLECULES.contains(body))) return null;
        }
        // Names of proteins, plates and models look like formulas too.
        if (body.startsWith("CYP")) return null;
        for (Matcher d = Pattern.compile("\\d+").matcher(s.substring(m.start(2), Math.min(chargeAt, m.end(2)))); d.find(); )
            if (Integer.parseInt(d.group()) > 30 && !(atoms.contains("C") && atoms.contains("H"))) return null;
        int[] k = new int[s.length()];
        for (int i = m.start(2) + 1; i < m.end(2) && i < chargeAt; i++) {
            char c = s.charAt(i), p = s.charAt(i - 1);
            if (Character.isDigit(c) || (p == ')' || p == ']') && "nmx".indexOf(c) >= 0) k[i] = 1;
        }
        for (int i = chargeAt; i < s.length() - state.length(); i++) k[i] = -1;
        return k;
    }

    /** Indices for a word the user calls a formula: every number behind a letter or a bracket, and a charge at the end. */
    static Fix force(String s) {
        Fix f = fix(s);
        if (f != null && f.start == 0 && f.end == s.length()) return f;
        int[] k = new int[s.length()];
        for (int i = 1; i < k.length; i++) if (Character.isDigit(s.charAt(i)) && Text.subscriptAfter(s, i)) k[i] = 1;
        int n = s.length();
        if (n > 1 && "+-−".indexOf(s.charAt(n - 1)) >= 0) {
            k[n - 1] = -1;
            if (n > 3 && k[n - 2] == 1 && k[n - 3] == 1) k[n - 2] = -1;
        }
        return new Fix(0, n, s, k);
    }
}
