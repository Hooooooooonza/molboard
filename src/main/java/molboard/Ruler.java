package molboard;

import javax.swing.*;
import java.awt.*;

/** Millimetre scale along one edge of the canvas. */
final class Ruler extends JComponent {
    private final Canvas canvas;
    private final boolean vertical;

    Ruler(Canvas c, boolean vertical) {
        canvas = c;
        this.vertical = vertical;
    }

    @Override
    public Dimension getPreferredSize() {
        Dimension d = canvas.getPreferredSize();
        return vertical ? new Dimension(26, d.height) : new Dimension(d.width, 22);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0;
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setColor(UIManager.getColor("Panel.background"));
        g.fillRect(0, 0, getWidth(), getHeight());
        g.setColor(UIManager.getColor("Label.foreground"));
        g.setFont(getFont() == null ? g.getFont().deriveFont(9.5f) : getFont().deriveFont(9.5f));
        double z = canvas.zoom, len = vertical ? canvas.doc().height : canvas.doc().width,
                before = vertical ? canvas.top : canvas.left, after = vertical ? canvas.bottom : canvas.right;
        int step = z < 2 ? 50 : z < 5 ? 20 : 10, minor = z < 3 ? 10 : z < 5 ? 5 : 1;
        // Next to the page only when something is there.
        int first = before > Canvas.PAD ? -(int) (before / minor) * minor : 0;
        if (after > Canvas.PAD) len += after;
        for (int i = first; i <= len; i += minor) {
            int p = (int) Math.round((i + before) * z), size = i % step == 0 ? 10 : i % 5 == 0 ? 6 : 3;
            if (vertical) g.drawLine(getWidth() - size, p, getWidth(), p);
            else g.drawLine(p, getHeight() - size, p, getHeight());
            if (i % step == 0) {
                String s = String.valueOf(i);
                int w = g.getFontMetrics().stringWidth(s);
                if (vertical) g.drawString(s, getWidth() - w - 6, p - 2);
                else g.drawString(s, p + 2, 10);
            }
        }
    }
}
