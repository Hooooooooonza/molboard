package molboard;

enum Tool {
    SELECT("Select / Move"), ROTATE("Select / Rotate / Resize"), ROTATE3D("Rotate in 3D"), ERASE("Erase"),
    DRAW("Draw bonds one by one"), CONTINUOUS("Draw bonds continuously"), CHAIN("Draw chains"),
    UP("Wedge bond (towards viewer)"), DOWN("Hashed bond (away from viewer)"), WAVY("Wavy bond (unknown stereo)"),
    BOLD("Bold bond"), COORD("Coordinating bond"), HBOND("Hydrogen bond"),
    DASHED("Partial bond"), DELOC("Delocalised bond"), QUERY("Query bond for searching"),
    STEREO("Set R / S / none, E / Z"), SCISSORS("Fragment masses: click the bond to cut"), PAIR("Lone electron pairs"), FORMAT("Copy style from one object to others"), PASTE("Paste"),
    PLUS("Reaction plus"), ARROW("Reaction arrow"), NOTE("Text above and below an arrow"), BRACKETS("Brackets"), MAP("Map reaction atoms"),
    CHANGE("Change position of double bond / hydrogens / label"), SETH("Turn bond horizontal"), SETV("Turn bond vertical"),
    FLIPBOND("Flip on bond"), INSTANT("Pick up structure as template"), TEMPLATE("Template"),
    LABEL("Group label"), RGROUP("R group"), TEXT("Text"), CHARGE_UP("Increase charge"), CHARGE_DOWN("Decrease charge"), RADICAL("Radical"),
    PROPS("Atom properties"), NUMBER("Number atoms"),
    NODES("Edit nodes"), LINE("Line"), ARC("Curved arrow / arc"), CURVE("Curve"), POLYLINE("Polyline"), POLYGON("Polygon"),
    TABLE("Table"), CALLOUT("Callout"), RECT("Rectangle"), ROUNDRECT("Rounded rectangle"), ELLIPSE("Ellipse");

    final String title;

    Tool(String title) {
        this.title = title;
    }

    boolean drawsBonds() {
        return switch (this) {
            case DRAW, CONTINUOUS, UP, DOWN, WAVY, BOLD, COORD, HBOND, DASHED, DELOC, QUERY -> true;
            default -> false;
        };
    }

    boolean usesElement() {
        return drawsBonds() || this == CHAIN;
    }

    Bond.Style style() {
        return switch (this) {
            case UP -> Bond.Style.UP;
            case DOWN -> Bond.Style.DOWN;
            case WAVY -> Bond.Style.WAVY;
            case BOLD -> Bond.Style.BOLD;
            case COORD -> Bond.Style.COORD;
            case HBOND -> Bond.Style.HBOND;
            case DASHED -> Bond.Style.DASHED;
            case DELOC -> Bond.Style.DELOC;
            default -> Bond.Style.PLAIN;
        };
    }
}
