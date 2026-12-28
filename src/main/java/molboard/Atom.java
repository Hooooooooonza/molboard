package molboard;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

/** An atom (or a text label standing for a group). Coordinates are in millimetres, y pointing down. */
final class Atom {
    /** Placement of the implicit hydrogens relative to the symbol. */
    static final int H_AUTO = 0, H_RIGHT = 1, H_LEFT = 2, H_UP = 3, H_DOWN = 4;

    double x, y, z;
    String sym = "C";
    /** True when {@link #sym} is a group label such as "COOH" rather than an element. */
    boolean label;
    int charge;
    /** Metals drawn as free ions lose charge as bonds are attached. */
    boolean autoIon;
    /** 0 none, 1 monoradical, 2 singlet biradical, 3 triplet biradical. */
    int radical;
    int isotope;
    /** Forced hydrogen count, or -1 to derive it from the valence. */
    int hydrogens = -1;
    int hpos = H_AUTO;
    int map;
    String number = "";
    Color color;
    /** Own appearance, or null for the default. */
    Look look;
    /** 0 automatic, 1 always show the symbol, 2 never. */
    int show;
    /** Shift of the number from its automatic place, mm. */
    double numberX, numberY;
    /** Put the charge next to the symbol even when hydrogens follow. */
    boolean chargeAtSymbol;
    boolean showValence;
    /** Lone electron pairs to draw. */
    int lonePairs;
    /** Objects with the same non-zero number move together in Draw mode. */
    int gid;
    /** Not null for an invisible anchor standing in the middle of these atoms: a multi-centre or variable bond. */
    List<Atom> group;

    transient boolean sel;
    /** Kept up to date by {@link Page#reindex()}. */
    transient List<Bond> bonds = new ArrayList<>(4);

    Atom(String sym, double x, double y) {
        this.sym = sym;
        this.x = x;
        this.y = y;
    }

    Atom copy() {
        Atom a = new Atom(sym, x, y);
        a.z = z;
        a.sel = sel;
        a.hpos = hpos;
        a.map = map;
        a.number = number;
        a.color = color;
        a.look = look;
        a.show = show;
        a.numberX = numberX;
        a.numberY = numberY;
        a.chargeAtSymbol = chargeAtSymbol;
        a.showValence = showValence;
        a.lonePairs = lonePairs;
        a.gid = gid;
        a.copyChemistry(this);
        return a;
    }

    void copyChemistry(Atom o) {
        sym = o.sym;
        label = o.label;
        charge = o.charge;
        autoIon = o.autoIon;
        radical = o.radical;
        isotope = o.isotope;
        hydrogens = o.hydrogens;
    }

    /** Turns this atom into a fresh atom of the given element. */
    void setElement(String s) {
        sym = s;
        label = false;
        radical = 0;
        isotope = 0;
        hydrogens = -1;
        charge = Elements.commonIon(s);
        autoIon = charge != 0;
    }

    double dist(double px, double py) {
        return Math.hypot(x - px, y - py);
    }
}
