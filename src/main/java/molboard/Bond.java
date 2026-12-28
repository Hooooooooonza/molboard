package molboard;

import java.awt.Color;

final class Bond {
    enum Style { PLAIN, UP, DOWN, WAVY, BOLD, COORD, HBOND, DASHED, DELOC }

    /** Side of the second line of a double bond. */
    static final int SIDE_AUTO = 0, SIDE_LEFT = 1, SIDE_RIGHT = 2, SIDE_CENTER = 3;

    Atom a, b;
    int order = 1;
    Style style = Style.PLAIN;
    int side = SIDE_AUTO;
    Color color;
    /** Own appearance, or null for the default. */
    Look look;
    /** Requirement for structure search, one of {@link Search#BONDS}; empty for an ordinary bond. */
    String query = "";
    transient boolean sel;

    Bond(Atom a, Atom b, int order) {
        this.a = a;
        this.b = b;
        this.order = order;
    }

    Atom other(Atom x) {
        return x == a ? b : a;
    }

    void swap() {
        Atom t = a;
        a = b;
        b = t;
        if (side == SIDE_LEFT) side = SIDE_RIGHT;
        else if (side == SIDE_RIGHT) side = SIDE_LEFT;
    }

    /** Contribution to the valence; coordinating, hydrogen and partial bonds do not count. */
    int valence() {
        return style == Style.COORD || style == Style.HBOND || style == Style.DASHED ? 0 : order;
    }

    double length() {
        return Math.hypot(a.x - b.x, a.y - b.y);
    }

    double dist(double px, double py) {
        return java.awt.geom.Line2D.ptSegDist(a.x, a.y, b.x, b.y, px, py);
    }

    Bond copy(Atom na, Atom nb) {
        Bond c = new Bond(na, nb, order);
        c.style = style;
        c.side = side;
        c.color = color;
        c.look = look;
        c.query = query;
        c.sel = sel;
        return c;
    }
}
