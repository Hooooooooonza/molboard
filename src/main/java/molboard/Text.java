package molboard;

import java.awt.Font;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.util.LinkedHashMap;
import java.util.Map;

/** Text as outlines, so that drawings look the same on screen, on paper and in every export. */
final class Text {
    private static final int EM = 100;
    private static final FontRenderContext FRC = new FontRenderContext(null, true, true);
    /** Height of capitals relative to the font size. */
    static final double CAP = 0.72;
    /** Size of an index and the shifts of its baseline, relative to the font size. */
    static final double SCRIPT = 0.68, LOWER = 0.2, UPPER = -0.36;

    record Line(Shape shape, double width) {}

    /** Plain letters, em size 1; character i reaches from at[i] to at[i + 1]. */
    record Raw(Shape shape, double[] at) {}

    private static final Map<Key, Raw> RAW = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Raw> e) {
            return size() > 6000;
        }
    };

    /** Outlines of a run without any markup. Characters the font does not have are taken from the default one. */
    static synchronized Raw raw(String s, String family, int style) {
        Key key = new Key(s, family, style, false);
        Raw r = RAW.get(key);
        if (r != null) return r;
        Path2D.Double out = new Path2D.Double();
        double[] at = new double[s.length() + 1];
        Font own = new Font(family, style, EM);
        for (int i = 0, j; i < s.length(); i = j) {
            boolean ok = own.canDisplay(s.codePointAt(i));
            j = i + Character.charCount(s.codePointAt(i));
            while (j < s.length() && own.canDisplay(s.codePointAt(j)) == ok) j += Character.charCount(s.codePointAt(j));
            var gv = (ok ? own : new Font(Font.SANS_SERIF, style, EM)).createGlyphVector(FRC, s.substring(i, j));
            AffineTransform t = AffineTransform.getTranslateInstance(at[i], 0);
            t.scale(1.0 / EM, 1.0 / EM);
            out.append(t.createTransformedShape(gv.getOutline()), false);
            int n = gv.getNumGlyphs();
            double w = gv.getGlyphPosition(n).getX() / EM;
            for (int k = i + 1; k <= j; k++)
                at[k] = at[i] + (n == j - i ? gv.getGlyphPosition(k - i).getX() / EM : w * (k - i) / (j - i));
        }
        r = new Raw(out, at);
        RAW.put(key, r);
        return r;
    }

    private record Key(String s, String family, int style, boolean formula) {}

    private static final Map<Key, Line> CACHE = new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Key, Line> e) {
            return size() > 4000;
        }
    };

    /**
     * One line at the origin, em size 1. With formula set, digits after a letter or bracket are subscripts.
     * The markup _{...} and ^{...} is always understood.
     */
    static synchronized Line line(String s, String family, int style, boolean formula) {
        return CACHE.computeIfAbsent(new Key(s, family, style, formula), k -> build(s, family, style, formula));
    }

    private static Line build(String s, String family, int style, boolean formula) {
        Path2D.Double out = new Path2D.Double();
        double x = 0;
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            int shift = 0;
            String run;
            int close = (c == '_' || c == '^') && i + 1 < s.length() && s.charAt(i + 1) == '{' ? s.indexOf('}', i) : -1;
            if (close > 0) {
                shift = c == '_' ? 1 : -1;
                run = s.substring(i + 2, close);
                i = close + 1;
            } else {
                int j = i + 1;
                boolean digit = formula && i > 0 && Character.isDigit(c) && subscriptAfter(s, i);
                if (digit) {
                    shift = 1;
                    while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
                } else {
                    while (j < s.length() && !(formula && Character.isDigit(s.charAt(j)) && subscriptAfter(s, j))
                            && !((s.charAt(j) == '_' || s.charAt(j) == '^') && j + 1 < s.length() && s.charAt(j + 1) == '{')) j++;
                }
                run = s.substring(i, j);
                i = j;
            }
            if (run.isEmpty()) continue;
            double k = shift == 0 ? 1.0 : SCRIPT;
            Raw r = raw(run, family, style);
            AffineTransform t = new AffineTransform();
            t.translate(x, shift == 0 ? 0 : shift > 0 ? LOWER : UPPER);
            t.scale(k, k);
            out.append(t.createTransformedShape(r.shape), false);
            x += r.at[run.length()] * k;
        }
        return new Line(out, x);
    }

    static boolean subscriptAfter(String s, int i) {
        while (i > 0 && Character.isDigit(s.charAt(i))) i--;
        char p = s.charAt(i);
        return Character.isLetter(p) || p == ')' || p == ']';
    }

    static double width(String s, double size, int style, boolean formula) {
        return width(s, size, Font.SANS_SERIF, style, formula);
    }

    static double width(String s, double size, String family, int style, boolean formula) {
        return line(s, family, style, formula).width * size;
    }

    /** The line placed with its baseline starting at (x, y). */
    static Shape at(String s, double x, double y, double size, int style, boolean formula) {
        return at(s, x, y, size, Font.SANS_SERIF, style, formula);
    }

    static Shape at(String s, double x, double y, double size, String family, int style, boolean formula) {
        AffineTransform t = AffineTransform.getTranslateInstance(x, y);
        t.scale(size, size);
        return t.createTransformedShape(line(s, family, style, formula).shape);
    }

    static Shape centred(String s, double x, double y, double size, int style, boolean formula) {
        return centred(s, x, y, size, Font.SANS_SERIF, style, formula);
    }

    static Shape centred(String s, double x, double y, double size, String family, int style, boolean formula) {
        return at(s, x - width(s, size, family, style, formula) / 2, y + size * CAP / 2, size, family, style, formula);
    }
}
