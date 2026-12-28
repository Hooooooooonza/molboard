package molboard;

import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IElement;
import org.openscience.cdk.interfaces.IMolecularFormula;
import org.openscience.cdk.tools.manipulator.MolecularFormulaManipulator;

import java.math.BigInteger;
import java.util.*;

/** Stoichiometry of a drawn reaction: finds the participants, balances them and keeps the amounts consistent. */
final class Reaction {
    enum Role { REACTANT, AGENT, PRODUCT }

    static final class Row {
        final Role role;
        final String formula;
        final double molarMass;
        final Map<String, Integer> elements = new TreeMap<>();
        int charge;
        int coef = 1;
        /** Moles used; derived from the extent for products. */
        double moles;
        double purity = 100, yield = 100;
        /** g/mL, 0 when unknown. */
        double density;

        Row(Role role, String formula, double molarMass) {
            this.role = role;
            this.formula = formula;
            this.molarMass = molarMass;
        }

        /** Grams to weigh, impurities included. */
        double mass() {
            return moles * molarMass * 100 / purity;
        }

        double volume() {
            return density > 0 ? mass() / density : Double.NaN;
        }
    }

    final List<Row> rows = new ArrayList<>();
    boolean balanced;

    private static final double REACH = 40;

    /** Reads the reaction around an arrow of the page: the selected one, or the first. */
    static Reaction read(Page p) throws Exception {
        List<Fig> arrows = new ArrayList<>();
        for (Fig f : p.figs) if (!f.boxLike() && f.kind != Fig.Kind.POLYGON && f.kind != Fig.Kind.ARC && f.kind != Fig.Kind.CURVE && f.head != Fig.Head.NONE && f.pts.size() > 1) arrows.add(f);
        if (arrows.isEmpty()) throw new IllegalArgumentException("Draw a reaction first: reactants, an arrow and products.");
        Fig arrow = arrows.stream().filter(f -> f.sel).findFirst().orElse(arrows.get(0));
        double[] s = ends(arrow);
        double len = Math.hypot(s[2] - s[0], s[3] - s[1]), ux = (s[2] - s[0]) / len, uy = (s[3] - s[1]) / len;
        // Neighbouring steps on the same line limit what belongs to this arrow.
        double from = Double.NEGATIVE_INFINITY, to = Double.POSITIVE_INFINITY;
        for (Fig f : arrows) {
            if (f == arrow) continue;
            double[] e = ends(f);
            double mx = (e[0] + e[2]) / 2 - s[0], my = (e[1] + e[3]) / 2 - s[1], t = mx * ux + my * uy;
            if (Math.abs(my * ux - mx * uy) > REACH) continue;
            double t0 = (e[0] - s[0]) * ux + (e[1] - s[1]) * uy, t1 = (e[2] - s[0]) * ux + (e[3] - s[1]) * uy;
            if (t < 0) from = Math.max(from, Math.max(t0, t1));
            else if (t > len) to = Math.min(to, Math.min(t0, t1));
        }
        Reaction r = new Reaction();
        Map<String, Row> known = new HashMap<>();
        for (List<Atom> c : p.components(p.atoms)) {
            double x = 0, y = 0;
            for (Atom a : c) {
                x += a.x / c.size() - s[0] / c.size();
                y += a.y / c.size() - s[1] / c.size();
            }
            double t = x * ux + y * uy, off = Math.abs(y * ux - x * uy);
            if (t < from || t > to || arrows.size() > 1 && nearer(arrows, arrow, x + s[0], y + s[1], off)) continue;
            Role role = t < 0 ? Role.REACTANT : t > len ? Role.PRODUCT : Role.AGENT;
            if (c.stream().allMatch(a -> a.group != null)) continue;
            IAtomContainer m = Chem.toCdk(Chem.isolate(p, c));
            IMolecularFormula f = Chem.formula(m);
            Row row = new Row(role, Chem.formulaText(f), Chem.mass(f));
            for (IElement e : MolecularFormulaManipulator.elements(f)) row.elements.put(e.getSymbol(), MolecularFormulaManipulator.getElementCount(f, e.getSymbol()));
            row.charge = f.getCharge() == null ? 0 : f.getCharge();
            // The same molecule drawn twice is one substance.
            if (known.putIfAbsent(role + Chem.smiles(m), row) == null) r.rows.add(row);
        }
        r.rows.sort(Comparator.comparing(q -> q.role));
        if (r.of(Role.REACTANT).isEmpty() || r.of(Role.PRODUCT).isEmpty())
            throw new IllegalArgumentException("There must be a structure before the arrow and another one after it.");
        r.balance();
        r.reset();
        return r;
    }

    private static double[] ends(Fig f) {
        var a = f.pts.get(0);
        var b = f.pts.get(f.pts.size() - 1);
        return new double[]{a.x, a.y, b.x, b.y};
    }

    /** Is another arrow's line, on a different row of the page, closer to the point? */
    private static boolean nearer(List<Fig> arrows, Fig mine, double x, double y, double off) {
        double[] m = ends(mine);
        double len = Math.hypot(m[2] - m[0], m[3] - m[1]), ux = (m[2] - m[0]) / len, uy = (m[3] - m[1]) / len;
        for (Fig f : arrows) {
            if (f == mine) continue;
            double[] e = ends(f);
            double gap = Math.abs(((e[1] + e[3]) / 2 - m[1]) * ux - ((e[0] + e[2]) / 2 - m[0]) * uy);
            if (gap > REACH / 4 && java.awt.geom.Line2D.ptLineDist(e[0], e[1], e[2], e[3], x, y) < off) return true;
        }
        return false;
    }

    List<Row> of(Role role) {
        return rows.stream().filter(r -> r.role == role).toList();
    }

    // ---- balancing -----------------------------------------------------------------------------

    /** Finds the smallest whole coefficients; leaves ones when there is no unique solution. */
    void balance() {
        List<Row> q = rows.stream().filter(r -> r.role != Role.AGENT).toList();
        q.forEach(r -> r.coef = 1);
        balanced = checkBalance();
        if (balanced) return;
        Set<String> el = new TreeSet<>();
        q.forEach(r -> el.addAll(r.elements.keySet()));
        int n = q.size();
        List<BigInteger[]> m = new ArrayList<>();
        for (String e : el) m.add(line(q, r -> r.elements.getOrDefault(e, 0)));
        m.add(line(q, r -> r.charge));
        // Fraction-free elimination to reduced row echelon form.
        int rank = 0;
        int[] pivot = new int[n];
        List<Integer> free = new ArrayList<>();
        for (int c = 0; c < n; c++) {
            int k = rank;
            while (k < m.size() && m.get(k)[c].signum() == 0) k++;
            if (k == m.size()) {
                free.add(c);
                continue;
            }
            Collections.swap(m, k, rank);
            BigInteger[] a = m.get(rank);
            for (int i = 0; i < m.size(); i++) {
                BigInteger[] b = m.get(i);
                if (i == rank || b[c].signum() == 0) continue;
                BigInteger x = a[c], y = b[c], g = BigInteger.ZERO;
                for (int j = 0; j < n; j++) {
                    b[j] = b[j].multiply(x).subtract(a[j].multiply(y));
                    g = g.gcd(b[j]);
                }
                if (g.signum() != 0) for (int j = 0; j < n; j++) b[j] = b[j].divide(g);
            }
            pivot[rank++] = c;
        }
        if (free.size() != 1) return;
        int f = free.get(0);
        // x[pivot] = -a[f] / a[pivot] for x[f] = 1; scale to whole numbers.
        BigInteger lcm = BigInteger.ONE;
        for (int i = 0; i < rank; i++) {
            BigInteger d = m.get(i)[pivot[i]].abs();
            lcm = lcm.divide(lcm.gcd(d)).multiply(d);
        }
        BigInteger[] x = new BigInteger[n];
        x[f] = lcm;
        BigInteger g = lcm;
        for (int i = 0; i < rank; i++) {
            x[pivot[i]] = m.get(i)[f].negate().multiply(lcm).divide(m.get(i)[pivot[i]]);
            g = g.gcd(x[pivot[i]]);
        }
        for (BigInteger v : x) if (v.signum() <= 0 || v.divide(g).bitLength() > 20) return;
        for (int i = 0; i < n; i++) q.get(i).coef = x[i].divide(g).intValue();
        balanced = true;
    }

    private static BigInteger[] line(List<Row> q, java.util.function.ToIntFunction<Row> f) {
        return q.stream().map(r -> BigInteger.valueOf(r.role == Role.PRODUCT ? -f.applyAsInt(r) : f.applyAsInt(r))).toArray(BigInteger[]::new);
    }

    boolean checkBalance() {
        Map<String, Integer> sum = new HashMap<>();
        for (Row r : rows) {
            if (r.role == Role.AGENT) continue;
            int s = r.role == Role.PRODUCT ? -r.coef : r.coef;
            r.elements.forEach((e, n) -> sum.merge(e, n * s, Integer::sum));
            sum.merge("charge", r.charge * s, Integer::sum);
        }
        return balanced = sum.values().stream().allMatch(v -> v == 0);
    }

    // ---- amounts -------------------------------------------------------------------------------

    /** Stoichiometric amounts for one millimole of reaction. */
    void reset() {
        for (Row r : rows) r.moles = 0.001 * r.coef;
        update();
    }

    /** Moles of reaction the limiting reactant allows. */
    double extent() {
        return of(Role.REACTANT).stream().mapToDouble(r -> r.moles / r.coef).min().orElse(0);
    }

    boolean limiting(Row r) {
        return r.role == Role.REACTANT && r.moles / r.coef <= extent() * (1 + 1e-9);
    }

    double equivalents(Row r) {
        double e = extent();
        return e == 0 ? 0 : r.moles / (r.coef * e);
    }

    void update() {
        double e = extent();
        for (Row r : rows) if (r.role == Role.PRODUCT) r.moles = e * r.coef * r.yield / 100;
    }

    /**
     * Sets the amount of one substance. With scale on, the whole reaction grows or shrinks with it; otherwise only
     * this amount changes, which for a product means the yield.
     */
    void setMoles(Row r, double moles, boolean scale) {
        if (moles <= 0 || Double.isNaN(moles) || Double.isInfinite(moles)) throw new IllegalArgumentException("The amount must be positive");
        if (scale) {
            double k = moles / r.moles;
            for (Row q : rows) if (q.role != Role.PRODUCT) q.moles *= k;
        } else if (r.role == Role.PRODUCT) {
            r.yield = 100 * moles / (extent() * r.coef);
        } else {
            r.moles = moles;
        }
        update();
    }

    void setMass(Row r, double grams, boolean scale) {
        setMoles(r, grams * r.purity / 100 / r.molarMass, scale);
    }

    void setVolume(Row r, double ml, boolean scale) {
        if (r.density <= 0) throw new IllegalArgumentException("Enter the density first");
        setMass(r, ml * r.density, scale);
    }

    void setEquivalents(Row r, double eq) {
        if (r.role == Role.PRODUCT) return;
        setMoles(r, eq * r.coef * extent(), false);
    }

    void setCoefficient(Row r, int c) {
        if (c < 1) throw new IllegalArgumentException("The coefficient must be a whole number from 1");
        double eq = equivalents(r), e = extent();
        r.coef = c;
        if (r.role != Role.PRODUCT) r.moles = eq * c * e;
        checkBalance();
        update();
    }

    String equation() {
        StringBuilder b = new StringBuilder();
        Role last = Role.REACTANT;
        boolean first = true;
        for (Row r : rows) {
            if (r.role == Role.AGENT) continue;
            if (r.role != last) b.append("  \u2192  ");
            else if (!first) b.append(" + ");
            b.append(r.coef > 1 ? r.coef + " " : "").append(r.formula);
            last = r.role;
            first = false;
        }
        return b.toString();
    }
}
