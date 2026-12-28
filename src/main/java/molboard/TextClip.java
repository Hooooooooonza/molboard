package molboard;

import java.awt.Color;
import java.awt.Font;
import java.awt.datatransfer.*;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formatted text on the clipboard: exact inside MolBoard, as HTML for word processors, plain for everything else. */
record TextClip(Rich text) implements Transferable {
    private static final DataFlavor OWN = new DataFlavor(DataFlavor.javaJVMLocalObjectMimeType + ";class=" + Rich.class.getName(), "MolBoard text");

    @Override
    public DataFlavor[] getTransferDataFlavors() {
        return new DataFlavor[]{OWN, DataFlavor.allHtmlFlavor, DataFlavor.stringFlavor};
    }

    @Override
    public boolean isDataFlavorSupported(DataFlavor f) {
        return Arrays.asList(getTransferDataFlavors()).contains(f);
    }

    @Override
    public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
        if (f.equals(OWN)) return text;
        if (f.equals(DataFlavor.allHtmlFlavor)) return html(text);
        if (f.equals(DataFlavor.stringFlavor)) return text.text;
        throw new UnsupportedFlavorException(f);
    }

    static boolean readable(Transferable t) {
        return t.isDataFlavorSupported(OWN) || t.isDataFlavorSupported(DataFlavor.stringFlavor);
    }

    /** Text from the clipboard. From other programs only bold, italic, underlining and indices are taken, the rest follows mark. */
    static Rich read(Transferable t, Rich.Mark mark, boolean plain) throws Exception {
        if (!plain && t.isDataFlavorSupported(OWN)) return (Rich) t.getTransferData(OWN);
        String s = ((String) t.getTransferData(DataFlavor.stringFlavor)).replace("\r\n", "\n").replace('\r', '\n').replaceAll("[\\p{Cntrl}&&[^\n\t]]", "");
        if (!plain)
            for (DataFlavor f : new DataFlavor[]{DataFlavor.allHtmlFlavor, DataFlavor.fragmentHtmlFlavor, DataFlavor.selectionHtmlFlavor}) {
                if (!t.isDataFlavorSupported(f)) continue;
                try {
                    Rich r = fromHtml((String) t.getTransferData(f), s, mark);
                    if (r != null) return r;
                } catch (java.io.IOException | UnsupportedFlavorException e) {
                    // the plain text will do
                }
                break;
            }
        return Rich.plain(s, mark);
    }

    static String html(Rich r) {
        StringBuilder b = new StringBuilder("<html><head><meta charset=\"utf-8\"></head><body>");
        int i = 0;
        for (Rich.Span s : r.spans()) {
            Rich.Mark m = s.mark();
            String family = switch (m.family()) {
                case Font.SANS_SERIF -> "Arial, sans-serif";
                case Font.SERIF -> "'Times New Roman', serif";
                case Font.MONOSPACED -> "'Courier New', monospace";
                default -> "'" + m.family().replaceAll("[^\\p{L}\\p{N} _-]", "") + "'";
            };
            b.append(String.format(Locale.ROOT, "<span style=\"font-family:%s;font-size:%.1fpt", family, m.size() * 72 / 25.4));
            Color c = m.color();
            if (c != null) b.append(String.format(";color:#%06x", c.getRGB() & 0xFFFFFF));
            b.append("\">");
            List<String> tags = new ArrayList<>();
            if (m.bold()) tags.add("b");
            if (m.italic()) tags.add("i");
            if (m.underline()) tags.add("u");
            if (m.strike()) tags.add("s");
            if (m.script() != 0) tags.add(m.script() > 0 ? "sub" : "sup");
            for (String x : tags) b.append('<').append(x).append('>');
            b.append(r.text.substring(i, i + s.length()).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>"));
            Collections.reverse(tags);
            for (String x : tags) b.append("</").append(x).append('>');
            b.append("</span>");
            i += s.length();
        }
        return b.append("</body></html>").toString();
    }

    private static final Pattern TOKEN = Pattern.compile("<(/?)([a-zA-Z][a-zA-Z0-9:]*)([^>]*)>|<[^>]*>|&(#?\\w+);|([^<&]+|[<&])");
    private static final Set<String> SINGLE = Set.of("br", "img", "hr", "meta", "link", "input", "col", "wbr");

    /** Look of the plain text according to its HTML form; null when the two do not say the same. */
    static Rich fromHtml(String html, String plain, Rich.Mark mark) {
        html = html.replaceAll("(?s)<!--.*?-->", "").replaceAll("(?is)<(head|style|script|title)\\b.*?</\\1\\s*>", "");
        Deque<Map.Entry<String, Rich.Mark>> open = new ArrayDeque<>();
        List<Rich.Mark> looks = new ArrayList<>();
        StringBuilder letters = new StringBuilder();
        Rich.Mark now = mark;
        for (Matcher m = TOKEN.matcher(html); m.find(); ) {
            if (m.group(2) != null) {
                String tag = m.group(2).toLowerCase(Locale.ROOT);
                if (SINGLE.contains(tag) || m.group(3).endsWith("/")) continue;
                if (!m.group(1).isEmpty()) {
                    // Unclosed tags inside end together with this one.
                    if (open.stream().noneMatch(e -> e.getKey().equals(tag))) continue;
                    Map.Entry<String, Rich.Mark> e;
                    do {
                        e = open.pop();
                        now = e.getValue();
                    } while (!e.getKey().equals(tag));
                    continue;
                }
                open.push(Map.entry(tag, now));
                String css = m.group(3).toLowerCase(Locale.ROOT).replaceAll("\\s", "");
                now = switch (tag) {
                    case "sub" -> now.script(1);
                    case "sup" -> now.script(-1);
                    case "b", "strong", "th" -> now.bold(true);
                    case "i", "em" -> now.italic(true);
                    case "u" -> now.underline(true);
                    case "s", "strike", "del" -> now.strike(true);
                    default -> now;
                };
                if (css.contains("vertical-align:sub")) now = now.script(1);
                if (css.contains("vertical-align:super")) now = now.script(-1);
                if (css.matches(".*font-weight:(bold|[6-9]00).*")) now = now.bold(true);
                if (css.matches(".*font-weight:(normal|400).*")) now = now.bold(false);
                if (css.contains("font-style:italic")) now = now.italic(true);
                continue;
            }
            String s = m.group(4) != null ? entity(m.group(4)) : m.group(5);
            if (s == null) continue;
            for (char c : s.toCharArray())
                if (!blank(c)) {
                    letters.append(c);
                    looks.add(now);
                }
        }
        Rich.Mark[] k = new Rich.Mark[plain.length()];
        int at = 0;
        for (int i = 0; i < k.length; i++) {
            char c = plain.charAt(i);
            if (blank(c)) {
                k[i] = i == 0 ? mark : k[i - 1].script(0);
                continue;
            }
            if (at >= letters.length() || letters.charAt(at) != c) return null;
            k[i] = looks.get(at++);
        }
        return at == letters.length() ? new Rich(plain, k) : null;
    }

    private static boolean blank(char c) {
        return Character.isWhitespace(c) || c == '\u00A0';
    }

    private static String entity(String e) {
        try {
            if (e.startsWith("#x") || e.startsWith("#X")) return Character.toString(Integer.parseInt(e.substring(2), 16));
            if (e.startsWith("#")) return Character.toString(Integer.parseInt(e.substring(1)));
        } catch (IllegalArgumentException x) {
            return "";
        }
        return switch (e) {
            case "amp" -> "&";
            case "lt" -> "<";
            case "gt" -> ">";
            case "quot" -> "\"";
            case "apos" -> "'";
            case "nbsp" -> " ";
            case "deg" -> "°";
            case "middot" -> "·";
            case "ndash" -> "–";
            case "mdash" -> "—";
            case "minus" -> "−";
            case "rarr" -> "→";
            case "times" -> "×";
            case "micro" -> "µ";
            default -> "&" + e + ";";
        };
    }
}
