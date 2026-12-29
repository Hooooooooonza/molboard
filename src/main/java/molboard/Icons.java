package molboard;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.*;

/** Toolbar icons, drawn in code on a 24 x 24 grid. */
final class Icons {
    private static final Color HOT = new Color(0xE07A2F);

    static Icon get(String name) {
        return new Vector(name);
    }

    /** Marks a tool that has options with a small corner triangle. */
    static Icon withOptions(Icon i) {
        return new Icon() {
            public int getIconWidth() {
                return i.getIconWidth();
            }

            public int getIconHeight() {
                return i.getIconHeight();
            }

            public void paintIcon(Component c, Graphics g0, int x, int y) {
                i.paintIcon(c, g0, x, y);
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(UIManager.getColor("Label.disabledForeground"));
                int r = x + getIconWidth() + 1, b = y + 25;
                g.fillPolygon(new int[]{r, r, r - 6}, new int[]{b, b - 6, b}, 3);
                g.dispose();
            }
        };
    }

    static Icon text(String s) {
        return new Vector("text:" + s);
    }

    private record Vector(String name) implements Icon {
        public int getIconWidth() {
            return name.startsWith("text:") ? Math.max(24, (int) (Text.width(name.substring(5), 12.5, Font.BOLD, true) + 6)) : 24;
        }

        public int getIconHeight() {
            return 24;
        }

        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            g.translate(x, y);
            if (!c.isEnabled()) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.35f));
            Color ink = UIManager.getColor("Label.foreground");
            g.setColor(ink == null ? Color.DARK_GRAY : ink);
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            if (name.startsWith("text:")) {
                g.fill(Text.centred(name.substring(5), getIconWidth() / 2.0, 12, 12.5, Font.BOLD, true));
            } else draw(new Pen(g));
            g.dispose();
        }

        private void draw(Pen p) {
            switch (name) {
                case "new" -> p.poly(true, 6, 3, 14, 3, 18, 7, 18, 21, 6, 21).hot().line(12, 10, 12, 16).line(9, 13, 15, 13);
                case "open" -> p.poly(true, 3, 6, 9, 6, 11, 8, 20, 8, 20, 19, 3, 19).hot().line(3, 12, 20, 12);
                case "save" -> p.poly(true, 4, 4, 17, 4, 20, 7, 20, 20, 4, 20).rect(8, 4, 7, 5).hot().rect(7, 13, 10, 7);
                case "export" -> p.poly(false, 9, 6, 4, 6, 4, 20, 18, 20, 18, 15).hot().line(9, 14, 20, 4).poly(false, 14, 4, 20, 4, 20, 10);
                case "print" -> p.rect(4, 9, 16, 8).rect(7, 3, 10, 6).hot().rect(7, 14, 10, 7);
                case "undo" -> p.arc(5, 7, 14, 12, -60, 210).poly(false, 4, 6, 5, 12, 11, 11);
                case "redo" -> p.arc(5, 7, 14, 12, 30, 210).poly(false, 20, 6, 19, 12, 13, 11);
                case "cut" -> p.line(7, 3, 15, 16).line(17, 3, 9, 16).hot().oval(5, 15, 5, 5).oval(14, 15, 5, 5);
                case "copy" -> p.rect(4, 4, 11, 12).hot().poly(false, 18, 9, 20, 9, 20, 20, 9, 20, 9, 18);
                case "paste" -> p.rect(5, 5, 14, 16).rect(9, 3, 6, 4).hot().line(8, 12, 16, 12).line(8, 16, 14, 16);
                case "zoomin", "zoomout" -> {
                    p.oval(4, 4, 12, 12).line(15, 15, 20, 20).hot().line(7, 10, 13, 10);
                    if (name.equals("zoomin")) p.line(10, 7, 10, 13);
                }
                case "SELECT" -> p.fill(6, 3, 17, 14, 12, 14, 15, 20, 12.5, 21, 9.8, 15, 6, 18);
                case "ROTATE" -> p.arc(4, 4, 16, 16, 75, 270).hot().fill(12, 0.5, 12, 8.5, 18, 4.5);
                case "ROTATE3D" -> p.oval(8, 3, 8, 18).hot().oval(3, 8, 18, 8);
                case "lasso" -> p.dash().oval(3, 4, 18, 12).solid().hot().line(7, 15, 5, 21);
                case "ERASE" -> p.poly(true, 4, 15, 13, 5, 20, 11, 12, 20, 8, 20).hot().line(8.5, 10, 15.5, 16);
                case "DRAW" -> p.line(4, 18, 19, 6).hot().dot(4, 18, 2.3).dot(19, 6, 2.3);
                case "CONTINUOUS" -> p.poly(false, 3, 17, 9, 8, 15, 17, 21, 8).hot().dot(21, 8, 2.3);
                case "CHAIN" -> p.poly(false, 2, 14, 6, 9, 10, 14, 14, 9, 18, 14, 22, 9).hot().line(4, 19, 20, 19);
                case "UP" -> p.fill(4, 20, 17, 3.5, 21, 7);
                case "DOWN" -> {
                    for (int i = 0; i < 7; i++) {
                        double t = i / 6.0, x = 5 + 14 * t, y = 19 - 14 * t, h = 0.4 + 2.8 * t;
                        p.line(x - h, y - h, x + h, y + h);
                    }
                }
                case "WAVY" -> {
                    double[] q = new double[82];
                    for (int i = 0; i <= 40; i++) {
                        double t = i / 40.0, h = 2 * Math.sin(t * Math.PI * 7);
                        q[2 * i] = 4 + 16 * t + h * 0.7;
                        q[2 * i + 1] = 20 - 16 * t + h * 0.7;
                    }
                    p.poly(false, q);
                }
                case "BOLD" -> p.wide(4).line(5, 19, 19, 5);
                case "COORD" -> p.line(4, 20, 17, 7).hot().fill(21, 3, 18.5, 11, 13, 5.5);
                case "HBOND" -> p.wide(2.4).dash().line(4, 20, 20, 4);
                case "PLUS" -> p.wide(2.6).line(12, 4, 12, 20).line(4, 12, 20, 12);
                case "ARROW", "arrow-END" -> p.line(2, 12, 17, 12).fill(22, 12, 14, 8, 16, 12, 14, 16);
                case "NOTE" -> p.line(2, 12, 18, 12).fill(23, 12, 15.5, 8.5, 17, 12, 15.5, 15.5).hot().fill(Text.centred("abc", 10.5, 5, 9.5, Font.BOLD, false)).fill(Text.centred("abc", 10.5, 18.5, 9.5, Font.BOLD, false));
                case "arrow-NONE", "LINE" -> p.line(3, 19, 21, 5);
                case "arrow-BOTH" -> p.line(6, 12, 18, 12).fill(22, 12, 15, 8.5, 15, 15.5).fill(2, 12, 9, 8.5, 9, 15.5);
                case "arrow-EQUILIBRIUM" -> p.line(2, 10, 21, 10).line(16, 6, 21, 10).line(3, 14, 22, 14).line(3, 14, 8, 18);
                case "arrow-RETRO" -> p.line(2, 10, 18, 10).line(2, 14, 18, 14).poly(false, 15, 6, 22, 12, 15, 18);
                case "arrow-CROSSED" -> p.line(2, 12, 20, 12).poly(false, 17, 8, 22, 12, 17, 16).hot().line(7, 8, 13, 16).line(13, 8, 7, 16);
                case "BRACKETS", "bracket-SQUARE" -> p.poly(false, 8, 4, 4, 4, 4, 20, 8, 20).poly(false, 16, 4, 20, 4, 20, 20, 16, 20);
                case "bracket-ROUND" -> p.arc(4, 3, 10, 18, 100, 160).arc(10, 3, 10, 18, -80, 160);
                case "bracket-CURLY" -> p.poly(false, 9, 4, 6, 5, 6, 10, 4, 12, 6, 14, 6, 19, 9, 20).poly(false, 15, 4, 18, 5, 18, 10, 20, 12, 18, 14, 18, 19, 15, 20);
                case "MAP" -> p.dot(5, 17, 2.6).dot(19, 17, 2.6).hot().arc(5, 5, 14, 20, 20, 140).fill(20, 13, 15, 10, 19.5, 7.5);
                case "CHANGE" -> p.line(5, 18, 17, 6).hot().dash().line(9, 21, 20, 10).line(3, 13, 12, 4);
                case "SETH" -> p.wide(2.6).line(4, 17, 20, 17).thin().hot().line(5, 12, 16, 4).arc(8, 4, 12, 12, -20, 50);
                case "SETV" -> p.wide(2.6).line(7, 4, 7, 20).thin().hot().line(12, 19, 20, 8).arc(8, 4, 12, 12, 60, 50);
                case "FLIPBOND" -> p.line(4, 20, 20, 4).hot().poly(true, 5, 5, 13, 5, 5, 13).poly(true, 19, 19, 11, 19, 19, 11);
                case "fliph" -> p.poly(true, 9, 5, 9, 19, 2, 19).hot().poly(true, 15, 5, 15, 19, 22, 19).solid().dash().line(12, 3, 12, 21);
                case "flipv" -> p.poly(true, 5, 9, 19, 9, 19, 2).hot().poly(true, 5, 15, 19, 15, 19, 22).dash().line(3, 12, 21, 12);
                case "INSTANT" -> p.hex(9, 14, 6.5).hot().hex(17, 7, 4.5);
                case "clean" -> p.hex(12, 12, 8).hot().poly(false, 8, 12, 11, 15, 16, 9);
                case "view3d" -> p.poly(true, 12, 3, 20, 7.5, 20, 16.5, 12, 21, 4, 16.5, 4, 7.5).hot().poly(false, 4, 7.5, 12, 12, 20, 7.5).line(12, 12, 12, 21);
                case "scales" -> p.line(12, 4, 12, 20).line(7, 20, 17, 20).line(4, 7, 20, 7).hot().poly(true, 4, 7, 1, 14, 7, 14).poly(true, 20, 7, 17, 14, 23, 14);
                case "naming" -> p.hex(7, 8, 5).hot().line(4, 20, 20, 20).solid().fill(Text.centred("abc", 14, 15, 9, Font.BOLD, false));
                case "stereo" -> p.fill(Text.centred("R/S", 12, 12, 11, Font.BOLD | Font.ITALIC, false));
                case "numbers" -> p.hex(10, 13, 7).hot().fill(Text.centred("1", 20, 6, 10, Font.BOLD, false));
                case "aromatic" -> p.hex(12, 12, 9).hot().oval(7.5, 7.5, 9, 9);
                case "calc" -> p.rect(5, 3, 14, 18).hot().rect(8, 6, 8, 3).dot(9, 13, 1.2).dot(12, 13, 1.2).dot(15, 13, 1.2).dot(9, 17, 1.2).dot(12, 17, 1.2).dot(15, 17, 1.2);
                case "template" -> p.hex(7.5, 8, 5).hot().poly(true, 14, 4, 21, 4, 21, 11, 14, 11).solid().poly(true, 4, 20, 8, 15, 12, 20).oval(15, 14, 6, 6);
                case "name" -> p.poly(true, 4, 5, 11, 4, 11, 20, 4, 20).poly(true, 20, 5, 13, 4, 13, 20, 20, 20).hot().line(6, 9, 9, 9).line(15, 9, 18, 9).line(15, 13, 18, 13);
                case "radicals" -> p.rect(4, 4, 7, 7).rect(4, 14, 7, 7).rect(14, 14, 7, 7).hot().rect(14, 4, 7, 7);
                case "user" -> p.oval(8, 3, 8, 8).arc(4, 13, 16, 14, 0, 180).hot().line(4, 21, 20, 21);
                case "table" -> p.poly(true, 3, 5, 7, 5, 7, 9, 17, 9, 17, 5, 21, 5, 21, 19, 3, 19).hot().line(3, 14, 21, 14).line(9, 9, 9, 19).line(15, 9, 15, 19);
                case "properties" -> p.line(4, 7, 20, 7).line(4, 12, 20, 12).line(4, 17, 20, 17).hot().dot(9, 7, 2.5).dot(15, 12, 2.5).dot(7, 17, 2.5);
                case "ring3" -> p.ngon(3, 12, 14, 9);
                case "ring4" -> p.rect(5, 5, 14, 14);
                case "ring5" -> p.ngon(5, 12, 13, 9.5);
                case "ring6" -> p.hex(12, 12, 9.5);
                case "ring7" -> p.ngon(7, 12, 12.5, 9.5);
                case "ring8" -> p.ngon(8, 12, 12, 9.5);
                case "benzene" -> p.hex(12, 12, 9.5).line(12, 5.8, 17.4, 8.9).line(17.4, 15.1, 12, 18.2).line(6.6, 15.1, 6.6, 8.9);
                case "LABEL" -> p.line(2, 20, 7, 14).fill(Text.centred("OH", 15, 9, 12, Font.BOLD, false));
                case "TEXT" -> p.fill(Text.centred("T", 12, 12, 20, Font.BOLD, false));
                case "bold" -> p.fill(Text.centred("B", 12, 12, 16, Font.BOLD, false));
                case "italic" -> p.fill(Text.centred("I", 12, 12, 16, Font.SERIF, Font.ITALIC | Font.BOLD, false));
                case "underline" -> p.fill(Text.centred("U", 12, 11, 14, Font.PLAIN, false)).line(6, 20, 18, 20);
                case "strike" -> p.fill(Text.centred("S", 12, 12, 16, Font.PLAIN, false)).hot().line(5, 12, 19, 12);
                case "colour" -> p.fill(Text.centred("A", 11, 10, 15, Font.BOLD, false));
                case "lower" -> p.fill(Text.centred("x", 9, 11, 17, Font.PLAIN, false)).hot().fill(Text.centred("2", 18, 17, 10, Font.BOLD, false));
                case "upper" -> p.fill(Text.centred("x", 9, 13, 17, Font.PLAIN, false)).hot().fill(Text.centred("2", 18, 7, 10, Font.BOLD, false));
                case "formula" -> p.fill(Text.centred("H", 5, 11, 12, Font.BOLD, false)).fill(Text.centred("O", 19, 11, 12, Font.BOLD, false)).hot().fill(Text.centred("2", 12, 16, 9, Font.BOLD, false));
                case "text-0" -> p.line(4, 5, 20, 5).line(4, 10, 14, 10).line(4, 15, 20, 15).line(4, 20, 14, 20);
                case "text-1" -> p.line(4, 5, 20, 5).line(7, 10, 17, 10).line(4, 15, 20, 15).line(7, 20, 17, 20);
                case "text-2" -> p.line(4, 5, 20, 5).line(10, 10, 20, 10).line(4, 15, 20, 15).line(10, 20, 20, 20);
                case "spacing" -> p.line(11, 5, 21, 5).line(11, 12, 21, 12).line(11, 19, 21, 19).hot().line(5, 5, 5, 19).poly(false, 2.5, 8, 5, 5, 7.5, 8).poly(false, 2.5, 16, 5, 19, 7.5, 16);
                case "clear" -> p.fill(Text.centred("A", 10, 11, 17, Font.PLAIN, false)).hot().line(14, 14, 21, 21).line(21, 14, 14, 21);
                case "CHARGE_UP" -> p.oval(4, 4, 16, 16).hot().line(12, 8, 12, 16).line(8, 12, 16, 12);
                case "CHARGE_DOWN" -> p.oval(4, 4, 16, 16).hot().line(8, 12, 16, 12);
                case "RADICAL" -> p.fill(Text.centred("R", 10, 13, 16, Font.BOLD, false)).hot().dot(19, 6, 2.3);
                case "PROPS" -> p.fill(Text.centred("A", 12, 13, 13, Font.BOLD, false)).hot().dot(5, 5, 1.7).dot(19, 5, 1.7).dot(5, 20, 1.7).dot(19, 20, 1.7);
                case "NUMBER" -> p.fill(Text.centred("1", 6, 12, 12, Font.BOLD, false)).hot().fill(Text.centred("2", 13, 12, 12, Font.BOLD, false)).fill(Text.centred("3", 20, 12, 12, Font.BOLD, false));
                case "NODES" -> p.poly(false, 5, 18, 10, 7, 19, 12).hot().rect(3, 16, 4, 4).rect(8, 5, 4, 4).rect(17, 10, 4, 4);
                case "ARC" -> p.arc(3, 6, 17, 20, 15, 165).hot().fill(21, 19, 16, 11.5, 23.5, 11);
                case "RGROUP" -> p.fill(Text.centred("R", 9, 13, 17, Font.BOLD, false)).hot().fill(Text.centred("1", 19, 7, 11, Font.BOLD, false));
                case "arrow-HALF" -> p.line(2, 12, 20, 12).fill(22, 12, 13, 7, 15, 12);
                case "CURVE" -> p.curve(3, 18, 9, -4, 14, 28, 21, 6);
                case "POLYLINE" -> p.poly(false, 3, 18, 8, 6, 14, 15, 21, 5);
                case "POLYGON" -> p.poly(true, 4, 9, 13, 3, 21, 10, 16, 20, 7, 19);
                case "RECT" -> p.rect(3, 6, 18, 12);
                case "ROUNDRECT" -> p.round(3, 6, 18, 12);
                case "ELLIPSE" -> p.oval(3, 6, 18, 12);
                case "image" -> p.rect(3, 5, 18, 14).poly(false, 4, 17, 9, 11, 13, 15, 16, 12, 20, 16).hot().dot(16, 9, 1.8);
                case "front" -> p.rect(9, 9, 11, 11).hot().fill(4, 4, 14, 4, 14, 14, 4, 14);
                case "back" -> p.fill(9, 9, 20, 9, 20, 20, 9, 20).hot().poly(false, 7, 14, 4, 14, 4, 4, 14, 4, 14, 7);
                case "rot90" -> p.rect(3, 12, 9, 9).hot().arc(6, 4, 14, 14, 0, 100).fill(20, 16, 16.5, 10.5, 23, 10.5);
                case "align-LEFT" -> p.line(4, 3, 4, 21).hot().rect(7, 5, 13, 5).rect(7, 14, 8, 5);
                case "align-CENTER" -> p.line(12, 3, 12, 21).hot().rect(5, 5, 14, 5).rect(8, 14, 8, 5);
                case "align-RIGHT" -> p.line(20, 3, 20, 21).hot().rect(4, 5, 13, 5).rect(9, 14, 8, 5);
                case "align-TOP" -> p.line(3, 4, 21, 4).hot().rect(5, 7, 5, 13).rect(14, 7, 5, 8);
                case "align-MIDDLE" -> p.line(3, 12, 21, 12).hot().rect(5, 5, 5, 14).rect(14, 8, 5, 8);
                case "align-BOTTOM" -> p.line(3, 20, 21, 20).hot().rect(5, 4, 5, 13).rect(14, 9, 5, 8);
                case "DASHED" -> p.wide(1.8).dash().line(4, 20, 20, 4);
                case "DELOC" -> p.line(3, 17, 17, 3).hot().dash().line(8, 21, 21, 8);
                case "QUERY" -> p.line(4, 20, 20, 4).hot().fill(Text.centred("?", 17, 16, 13, Font.BOLD, false));
                case "STEREO" -> p.fill(12, 13, 4, 21, 1.5, 17.5).line(12, 13, 12, 3).line(12, 13, 21, 19).hot().fill(Text.centred("R", 18, 7, 10, Font.BOLD, false));
                case "SCISSORS" -> p.line(3, 12, 21, 12).hot().line(8, 3, 14, 17).line(16, 3, 10, 17).oval(6.5, 17, 4, 4).oval(13.5, 17, 4, 4);
                case "PAIR" -> p.fill(Text.centred("O", 12, 13, 15, Font.BOLD, false)).hot().dot(9.5, 3.5, 1.7).dot(14.5, 3.5, 1.7).dot(9.5, 21.5, 1.7).dot(14.5, 21.5, 1.7);
                case "FORMAT" -> p.rect(4, 3, 14, 6).line(18, 6, 21, 6).poly(false, 21, 6, 21, 12, 11, 12, 11, 15).hot().fill(9, 15, 13, 15, 13, 22, 9, 22);
                case "TABLE" -> p.rect(3, 5, 18, 14).line(3, 14.5, 21, 14.5).line(9, 5, 9, 19).line(15, 5, 15, 19).hot().line(3, 10, 21, 10);
                case "CALLOUT" -> p.poly(true, 3, 4, 21, 4, 21, 15, 12, 15, 7, 21, 8, 15, 3, 15).hot().line(7, 8, 17, 8).line(7, 11, 14, 11);
                case "delocalise" -> p.ngon(5, 12, 12.5, 10).hot().dash().oval(7.5, 8.5, 9, 9);
                case "multicentre" -> p.ngon(5, 10, 14, 8).hot().line(10, 14, 21, 4).dot(10, 14, 2);
                case "database" -> p.oval(3, 3, 13, 5).line(3, 5.5, 3, 16).line(16, 5.5, 16, 10).line(3, 16, 5, 18).line(5, 18, 9, 18.6).line(3, 11, 5, 13).line(5, 13, 8, 13.4).hot().oval(11, 11, 8, 8).line(18, 18, 21.5, 21.5);
                case "search" -> p.hex(9, 9, 6).hot().oval(9, 9, 9, 9).line(17, 17, 21, 21);
                case "group" -> p.rect(5, 5, 8, 7).oval(11, 11, 8, 8).hot().dash().rect(2.5, 2.5, 19, 19);
                case "distribute-h" -> p.line(3, 3, 3, 21).line(21, 3, 21, 21).hot().rect(9, 6, 6, 12);
                case "distribute-v" -> p.line(3, 3, 21, 3).line(3, 21, 21, 21).hot().rect(6, 9, 12, 6);
                case "shapes" -> p.oval(8.5, 1.5, 7, 10).hot().oval(8.5, 12.5, 7, 10);
                case "prev" -> p.poly(false, 15, 5, 8, 12, 15, 19);
                case "next" -> p.poly(false, 9, 5, 16, 12, 9, 19);
                default -> p.fill(Text.centred("?", 12, 12, 16, Font.BOLD, false));
            }
        }
    }

    /** Tiny fluent drawing helper. */
    private static final class Pen {
        private final Graphics2D g;

        Pen(Graphics2D g) {
            this.g = g;
        }

        Pen hot() {
            g.setColor(HOT);
            return this;
        }

        Pen wide(double w) {
            g.setStroke(new BasicStroke((float) w));
            return this;
        }

        Pen thin() {
            return solid();
        }

        Pen solid() {
            g.setStroke(new BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            return this;
        }

        Pen dash() {
            g.setStroke(new BasicStroke(((BasicStroke) g.getStroke()).getLineWidth(), BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 10, new float[]{3, 2.4f}, 0));
            return this;
        }

        Pen line(double a, double b, double c, double d) {
            g.draw(new Line2D.Double(a, b, c, d));
            return this;
        }

        private static Path2D path(double... q) {
            Path2D p = new Path2D.Double();
            p.moveTo(q[0], q[1]);
            for (int i = 2; i < q.length; i += 2) p.lineTo(q[i], q[i + 1]);
            return p;
        }

        Pen poly(boolean close, double... q) {
            Path2D p = path(q);
            if (close) p.closePath();
            g.draw(p);
            return this;
        }

        Pen fill(double... q) {
            Path2D p = path(q);
            p.closePath();
            g.fill(p);
            return this;
        }

        Pen fill(Shape s) {
            g.fill(s);
            return this;
        }

        Pen rect(double x, double y, double w, double h) {
            g.draw(new Rectangle2D.Double(x, y, w, h));
            return this;
        }

        Pen round(double x, double y, double w, double h) {
            g.draw(new RoundRectangle2D.Double(x, y, w, h, 7, 7));
            return this;
        }

        Pen oval(double x, double y, double w, double h) {
            g.draw(new Ellipse2D.Double(x, y, w, h));
            return this;
        }

        Pen arc(double x, double y, double w, double h, double s, double e) {
            g.draw(new Arc2D.Double(x, y, w, h, s, e, Arc2D.OPEN));
            return this;
        }

        Pen curve(double... q) {
            g.draw(new CubicCurve2D.Double(q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7]));
            return this;
        }

        Pen dot(double x, double y, double r) {
            g.fill(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
            return this;
        }

        Pen ngon(int n, double x, double y, double r) {
            double[] q = new double[2 * n];
            for (int i = 0; i < n; i++) {
                q[2 * i] = x + r * Math.sin(2 * Math.PI * i / n);
                q[2 * i + 1] = y - r * Math.cos(2 * Math.PI * i / n);
            }
            return poly(true, q);
        }

        Pen hex(double x, double y, double r) {
            return ngon(6, x, y, r);
        }
    }
}
