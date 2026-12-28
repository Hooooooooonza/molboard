package molboard;

import java.util.*;

/** Peptides: from a typed sequence to residue labels or a full structure. */
final class Sequence {
    /** Side chains by three-letter code; the residue itself is N-CH(side)-C(=O). */
    private static final String[] DATA = {
        "A Ala C", "R Arg CCCNC(N)=N", "N Asn CC(N)=O", "D Asp CC(=O)O", "C Cys CS", "Q Gln CCC(N)=O", "E Glu CCC(=O)O", "G Gly -",
        "H His Cc1c[nH]cn1", "I Ile C(C)CC", "L Leu CC(C)C", "K Lys CCCCN", "M Met CCSC", "F Phe Cc1ccccc1", "P Pro CCC", "S Ser CO",
        "T Thr C(C)O", "W Trp Cc1c[nH]c2ccccc12", "Y Tyr Cc1ccc(O)cc1", "V Val C(C)C", "U Sec C[SeH]", "O Pyl CCCCNC(=O)C1N=CCC1C"};
    private static final Map<Character, String> ONE = new HashMap<>();
    /** Residue SMILES from N to C, "N" first and the carbonyl carbon marked with map number 2; D forms start with "D-". */
    static final Map<String, String> CODES = new LinkedHashMap<>();

    static {
        for (String d : DATA) {
            String[] f = d.split(" ");
            ONE.put(f[0].charAt(0), f[1]);
            for (boolean l : new boolean[]{true, false}) {
                String name = (l ? "" : "D-") + f[1], side = f[2];
                String s = switch (f[1]) {
                    case "Gly" -> "[NH2:1]C[CH:2]=O";
                    case "Pro" -> l ? "[NH:1]1CCC[C@H]1[CH:2]=O" : "[NH:1]1CCC[C@@H]1[CH:2]=O";
                    // The second centre of these two does not depend on the first being L or D in the usual names.
                    case "Ile" -> l ? "[NH2:1][C@@H]([C@@H](C)CC)[CH:2]=O" : "[NH2:1][C@H]([C@H](C)CC)[CH:2]=O";
                    case "Thr" -> l ? "[NH2:1][C@@H]([C@H](O)C)[CH:2]=O" : "[NH2:1][C@H]([C@@H](O)C)[CH:2]=O";
                    default -> "[NH2:1][C" + (l ? "@@" : "@") + "H](" + side + ")[CH:2]=O";
                };
                CODES.put(name, s);
            }
        }
    }

    /**
     * Residues of a sequence such as "GAV", "gAv", "Gly-Ala-Val" or "H-D-Ala-Gly-OH". Lower case letters are D residues.
     */
    static List<String> parse(String s) {
        s = s.trim();
        List<String> out = new ArrayList<>();
        boolean three = s.contains("-") || s.matches("(?i)([A-Z][a-z]{2}\\s*)+") && s.matches("([A-Za-z][a-z]{2}\\s*)+") && codes(s);
        if (three) {
            boolean d = false;
            String t = s.replaceAll("^H-", "").replaceAll("-(OH|NH2)$", "");
            for (String x : t.contains("-") || t.contains(" ") ? t.split("[-\\s]+") : t.split("(?<=\\G.{3})")) {
                if (x.equalsIgnoreCase("D") || x.equals("L")) {
                    d = x.equalsIgnoreCase("D");
                    continue;
                }
                if (x.isEmpty()) continue;
                String c = Character.toUpperCase(x.charAt(0)) + x.substring(1).toLowerCase(Locale.ROOT);
                if (!CODES.containsKey(c)) throw new IllegalArgumentException("Unknown amino acid \"" + x + "\"");
                out.add((d || Character.isLowerCase(x.charAt(0))) && !c.equals("Gly") ? "D-" + c : c);
                d = false;
            }
        } else
            for (char c : s.toCharArray()) {
                if (Character.isWhitespace(c) || Character.isDigit(c)) continue;
                String n = ONE.get(Character.toUpperCase(c));
                if (n == null) throw new IllegalArgumentException("Unknown amino acid \"" + c + "\"");
                out.add(Character.isLowerCase(c) && !n.equals("Gly") ? "D-" + n : n);
            }
        if (out.isEmpty()) throw new IllegalArgumentException("Type a sequence, for example GAVL or Gly-Ala-Val-Leu");
        if (out.size() > 400) throw new IllegalArgumentException("The sequence is longer than 400 residues");
        return out;
    }

    private static boolean codes(String s) {
        String t = s.replaceAll("\\s+", "");
        for (int i = 0; i + 3 <= t.length(); i += 3)
            if (!CODES.containsKey(Character.toUpperCase(t.charAt(i)) + t.substring(i + 1, i + 3))) return false;
        return true;
    }

    /** One-letter text in lines of the given length with residue numbers. */
    static String text(List<String> r, int perLine) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < r.size(); i++) {
            if (i % perLine == 0) b.append(i == 0 ? "" : "\n").append(String.format("%4d  ", i + 1));
            else if (i % 10 == 0) b.append(' ');
            String c = r.get(i).replace("D-", "");
            char one = ONE.entrySet().stream().filter(e -> e.getValue().equals(c)).findFirst().orElseThrow().getKey();
            b.append(r.get(i).startsWith("D-") ? Character.toLowerCase(one) : one);
        }
        return b.toString();
    }

    /** The chain as labels, each bond pointing from N to C; bridges are pairs of residue numbers from 1. */
    static Page labels(List<String> r, String start, String end, boolean cyclic, List<int[]> bridges, int perLine) {
        Page p = new Page();
        double step = Look.base.bond * 2.3, x = 0, y = 0;
        List<Atom> l = new ArrayList<>();
        Atom prev = cyclic ? null : label(p, start, 0, 0);
        double radius = step / 2 / Math.sin(Math.PI / Math.max(3, r.size()));
        for (int i = 0; i < r.size(); i++) {
            int row = i / perLine, col = i % perLine;
            // Every other row runs backwards, so neighbours stay next to each other.
            x = (row % 2 == 0 ? col : Math.min(perLine, r.size()) - 1 - col) * step + (cyclic ? 0 : step);
            y = row * step;
            if (cyclic) {
                double t = -Math.PI / 2 + 2 * Math.PI * i / r.size();
                x = radius * Math.cos(t);
                y = radius * Math.sin(t);
            }
            Atom a = label(p, r.get(i), x, y);
            a.number = (i + 1) % 5 == 0 || i == 0 ? String.valueOf(i + 1) : "";
            if (prev != null) p.addBond(prev, a, 1);
            l.add(a);
            prev = a;
        }
        if (cyclic && r.size() > 2) p.addBond(prev, l.get(0), 1);
        else if (!cyclic) p.addBond(prev, label(p, end, x + ((r.size() - 1) / perLine % 2 == 0 ? step : -step), y), 1);
        for (int[] b : bridges) {
            if (Math.abs(b[0] - b[1]) < 2) throw new IllegalArgumentException("A disulfide bridge needs two cysteines that are not neighbours");
            Bond s = p.addBond(cysteine(l, b[0]), cysteine(l, b[1]), 1);
            s.color = new java.awt.Color(0xB08A00);
        }
        p.reindex();
        return p;
    }

    private static Atom cysteine(List<Atom> l, int i) {
        if (i < 1 || i > l.size() || !l.get(i - 1).sym.endsWith("Cys")) throw new IllegalArgumentException("Residue " + i + " is not a cysteine");
        return l.get(i - 1);
    }

    private static Atom label(Page p, String s, double x, double y) {
        Atom a = p.addAtom(new Atom(s, x, y));
        a.label = !Elements.isElement(s);
        return a;
    }

    /** Replaces a residue label by its atoms; false when the label is not a residue. */
    static boolean expand(Page p, Atom a) {
        String smi = CODES.get(a.sym);
        if (smi == null) return false;
        Bond in = null, out = null, bridge = null;
        for (Bond b : a.bonds) {
            boolean cys = a.sym.endsWith("Cys") && b.color != null && b.color.getRGB() == 0xFFB08A00;
            if (cys) bridge = b;
            else if (b.b == a && in == null) in = b;
            else if (b.a == a && out == null) out = b;
            else return false;
        }
        Page f;
        try {
            f = Chem.fromSmiles(smi);
        } catch (org.openscience.cdk.exception.CDKException e) {
            throw new IllegalStateException(e);
        }
        Atom n = null, c = null, s = null;
        for (Atom x : f.atoms) {
            if (x.map == 1) n = x;
            if (x.map == 2) c = x;
            if (x.sym.equals("S")) s = x;
            x.map = 0;
            x.look = a.look;
            // Hydrogens follow from the bonds once the residue is linked.
            x.hydrogens = -1;
        }
        f.bonds.forEach(b -> b.look = a.look);
        double k = Look.of(a).bond / Look.base.bond;
        f.transform(java.awt.geom.AffineTransform.getScaleInstance(k, k), false);
        double t = in != null ? Math.atan2(a.y - in.a.y, a.x - in.a.x) : out != null ? Math.atan2(out.b.y - a.y, out.b.x - a.x) : 0;
        double now = Math.atan2(c.y - n.y, c.x - n.x);
        f.transform(java.awt.geom.AffineTransform.getRotateInstance(t - now), false);
        f.transform(java.awt.geom.AffineTransform.getTranslateInstance(a.x, a.y), false);
        Map<Atom, Atom> m = p.append(f, false);
        Atom[] ends = {m.get(n), m.get(c), s == null ? null : m.get(s)};
        Bond[] bonds = {in, out, bridge};
        for (int i = 0; i < 3; i++) {
            if (bonds[i] == null) continue;
            if (bonds[i].a == a) bonds[i].a = ends[i];
            else bonds[i].b = ends[i];
            if (i == 2) bonds[i].color = bonds[i].a.label || bonds[i].b.label ? bonds[i].color : null;
        }
        // A free end of the chain is an acid.
        if (out == null) {
            Atom o = p.addAtom(new Atom("O", ends[1].x + Look.of(a).bond, ends[1].y));
            o.look = a.look;
            p.bonds.add(new Bond(ends[1], o, 1));
            p.bonds.get(p.bonds.size() - 1).look = a.look;
        }
        p.reindex();
        p.remove(a);
        return true;
    }

    /** Full structure, laid out as one molecule. */
    static Page structure(List<String> r, String start, String end, boolean cyclic, List<int[]> bridges) throws Exception {
        Page p = labels(r, start, end, cyclic, bridges, 1000);
        p.atoms.forEach(a -> a.number = "");
        org.openscience.cdk.interfaces.IAtomContainer m = Chem.toCdk(Chem.isolate(p, p.atoms));
        return Chem.fromSmiles(Chem.smiles(m));
    }

    /** SMILES of residues assembled as text, independent of any drawing. */
    static String smiles(List<String> r) {
        StringBuilder b = new StringBuilder();
        for (String s : r) b.append(CODES.get(s).replace("[NH2:1]", "N").replace("[NH:1]1", "N1").replace("[CH:2]=O", "C(=O)"));
        return b.append("O").toString();
    }
}
