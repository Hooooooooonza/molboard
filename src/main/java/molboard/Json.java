package molboard;

import java.util.*;

/** Reads JSON into maps, lists, strings, numbers (Long or Double), booleans and null. */
final class Json {
    private final String s;
    private int i;

    private Json(String s) {
        this.s = s;
    }

    static Object parse(String s) {
        Json j = new Json(s);
        Object v = j.value(0);
        j.space();
        if (j.i < s.length()) throw j.bad();
        return v;
    }

    // ---- reading what may not be there ---------------------------------------------------------

    /** The value under the keys, one inside another; numbers pick from a list. Null when anything is missing. */
    static Object at(Object v, Object... path) {
        for (Object k : path) {
            if (v instanceof Map<?, ?> m) v = m.get(k);
            else if (v instanceof List<?> l && k instanceof Integer n && n < l.size()) v = l.get(n);
            else return null;
        }
        return v;
    }

    static List<?> list(Object v, Object... path) {
        return at(v, path) instanceof List<?> l ? l : List.of();
    }

    /** Text or number as text; empty when missing. */
    static String text(Object v, Object... path) {
        Object x = at(v, path);
        return x instanceof String || x instanceof Number ? x.toString() : "";
    }

    static long number(Object v, Object... path) {
        return at(v, path) instanceof Number n ? n.longValue() : 0;
    }

    // ---- parsing -------------------------------------------------------------------------------

    private IllegalArgumentException bad() {
        return new IllegalArgumentException("Damaged data at " + i);
    }

    private void space() {
        while (i < s.length() && s.charAt(i) <= ' ') i++;
    }

    private char next() {
        space();
        if (i >= s.length()) throw bad();
        return s.charAt(i);
    }

    private Object value(int depth) {
        if (depth > 200) throw bad();
        switch (next()) {
            case '{' -> {
                Map<String, Object> m = new LinkedHashMap<>();
                i++;
                if (next() == '}') {
                    i++;
                    return m;
                }
                while (true) {
                    if (next() != '"') throw bad();
                    String k = string();
                    if (next() != ':') throw bad();
                    i++;
                    m.put(k, value(depth + 1));
                    if (more('}')) return m;
                }
            }
            case '[' -> {
                List<Object> l = new ArrayList<>();
                i++;
                if (next() == ']') {
                    i++;
                    return l;
                }
                while (true) {
                    l.add(value(depth + 1));
                    if (more(']')) return l;
                }
            }
            case '"' -> {
                return string();
            }
            default -> {
                int from = i;
                while (i < s.length() && "+-.".indexOf(s.charAt(i)) >= 0 | Character.isLetterOrDigit(s.charAt(i))) i++;
                String w = s.substring(from, i);
                switch (w) {
                    case "true":
                        return true;
                    case "false":
                        return false;
                    case "null":
                        return null;
                    default:
                        try {
                            if (w.matches("-?\\d{1,18}")) return Long.valueOf(w);
                            if (w.matches("-?\\d+(\\.\\d+)?([eE][+-]?\\d+)?")) return Double.valueOf(w);
                        } catch (NumberFormatException e) {
                            // reported below
                        }
                        i = from;
                        throw bad();
                }
            }
        }
    }

    /** After an item: true at the end, false when another one follows. */
    private boolean more(char end) {
        char c = next();
        if (c != end && c != ',') throw bad();
        i++;
        return c == end;
    }

    private String string() {
        StringBuilder b = new StringBuilder();
        for (i++; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') {
                i++;
                return b.toString();
            }
            if (c != '\\') {
                b.append(c);
                continue;
            }
            if (++i >= s.length()) break;
            switch (c = s.charAt(i)) {
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                case 'r' -> b.append('\r');
                case 'b' -> b.append('\b');
                case 'f' -> b.append('\f');
                case 'u' -> {
                    if (i + 4 >= s.length() || !s.substring(i + 1, i + 5).matches("[0-9a-fA-F]{4}")) throw bad();
                    b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                default -> b.append(c);
            }
        }
        throw bad();
    }
}
