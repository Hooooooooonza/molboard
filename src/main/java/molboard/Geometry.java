package molboard;

import org.openscience.cdk.aromaticity.Aromaticity;
import org.openscience.cdk.aromaticity.ElectronDonation;
import org.openscience.cdk.exception.CDKException;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;
import org.openscience.cdk.interfaces.IStereoElement;
import org.openscience.cdk.tools.manipulator.AtomContainerManipulator;

import javax.vecmath.Point2d;
import javax.vecmath.Point3d;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Builds the 3D shape of one molecule: random placement that respects the known distances and the configuration of
 * stereocentres (distance geometry), followed by minimisation in a simple force field. The best of several attempts wins.
 * The result is a sensible starting geometry, not a calculated structure.
 */
final class Geometry {
    static final int LIMIT = 1000;

    /** Covalent radii of single bonds in pm by atomic number (Pyykkö and Atsumi 2009). */
    private static final int[] RADIUS = {100, 32, 46, 133, 102, 85, 75, 71, 63, 64, 67, 155, 139, 126, 116, 111, 103, 99, 96, 196, 171, 148, 136, 134, 122, 119,
            116, 111, 110, 112, 118, 124, 121, 121, 116, 114, 117, 210, 185, 163, 154, 147, 138, 128, 125, 125, 120, 128, 136, 142, 140, 140, 136, 133, 131,
            232, 196, 180, 163, 176, 174, 173, 172, 168, 169, 168, 167, 166, 165, 164, 170, 162, 152, 146, 137, 131, 129, 122, 123, 124, 133, 144, 144, 151,
            145, 147, 142, 223, 201, 186, 175, 169, 170, 171, 172};
    private static final Set<Integer> NONMETALS = Set.of(1, 2, 5, 6, 7, 8, 9, 10, 14, 15, 16, 17, 18, 32, 33, 34, 35, 36, 51, 52, 53, 54, 85, 86);
    /** Metals that prefer a square of four ligands. */
    private static final Set<Integer> SQUARE = Set.of(29, 45, 46, 77, 78, 79);

    private enum Shape { ANY, LINEAR, PLANAR, TETRAHEDRAL, SPREAD }

    private final IAtomContainer m;
    /** Atoms of the molecule, and all points including the lone pairs of hypervalent atoms. */
    private final int atoms;
    private int n;
    private int[] z;
    private final int[][] nb;
    private final double[][] order;
    private final boolean[][] haptic;
    private final Shape[] shape;
    private final int[] charge;
    private int[][] ring;

    // Terms of the force field: indices and parameters side by side.
    private final List<int[]> bonds = new ArrayList<>(), angles = new ArrayList<>(), torsions = new ArrayList<>(), planes = new ArrayList<>(), centres = new ArrayList<>(), pairs = new ArrayList<>();
    private final List<double[]> bondP = new ArrayList<>(), angleP = new ArrayList<>(), torsionP = new ArrayList<>(), planeP = new ArrayList<>(), centreP = new ArrayList<>(), pairP = new ArrayList<>();
    /** Double bonds with a known arrangement: four atoms and +1 for the same side, -1 for opposite sides. */
    private final List<int[]> sides = new ArrayList<>();
    private float[][] lower, upper;

    /** A copy of the molecule with explicit hydrogens and 3D coordinates. */
    static IAtomContainer build(IAtomContainer molecule) throws CDKException {
        IAtomContainer c;
        try {
            c = molecule.clone();
        } catch (CloneNotSupportedException e) {
            throw new CDKException("The structure could not be copied", e);
        }
        AtomContainerManipulator.convertImplicitToExplicitHydrogens(c);
        if (c.getAtomCount() > LIMIT) throw new CDKException("The structure is too large for the 3D view (over " + LIMIT + " atoms with hydrogens)");
        double[] x = new Geometry(c).solve();
        if (x == null) throw new CDKException("No 3D shape was found for this structure. It may be impossibly strained.");
        for (int i = 0; i < c.getAtomCount(); i++) c.getAtom(i).setPoint3d(new Point3d(x[4 * i], x[4 * i + 1], x[4 * i + 2]));
        return c;
    }

    Geometry(IAtomContainer m) throws CDKException {
        this.m = m;
        atoms = n = m.getAtomCount();
        z = new int[n];
        charge = new int[n];
        for (int i = 0; i < n; i++) {
            Integer a = m.getAtom(i).getAtomicNumber(), q = m.getAtom(i).getFormalCharge();
            z[i] = a == null ? 0 : a;
            charge[i] = q == null ? 0 : q;
        }
        Set<Long> aromatic = aromaticBonds();
        nb = new int[n][];
        order = new double[n][];
        haptic = new boolean[n][];
        shape = new Shape[n];
        for (int i = 0; i < n; i++) {
            List<IBond> l = new ArrayList<>();
            m.getAtom(i).bonds().forEach(l::add);
            nb[i] = new int[l.size()];
            order[i] = new double[l.size()];
            haptic[i] = new boolean[l.size()];
            for (int k = 0; k < l.size(); k++) {
                IBond b = l.get(k);
                nb[i][k] = b.getOther(m.getAtom(i)).getIndex();
                order[i][k] = aromatic.contains((long) i * n + nb[i][k]) ? 1.5 : b.getOrder() == IBond.Order.TRIPLE ? 3 : b.getOrder() == IBond.Order.DOUBLE ? 2 : 1;
            }
        }
        // A metal bound to neighbouring atoms sits on their common face, it does not take part in their shape.
        for (int i = 0; i < n; i++)
            for (int k = 0; k < nb[i].length; k++)
                if (metal(i) != metal(nb[i][k]))
                    for (int o : nb[i]) for (int p : nb[nb[i][k]]) if (o == p) haptic[i][k] = true;
        rings();
        for (int i = 0; i < n; i++) shape[i] = shapeOf(i);
        terms();
    }

    /** Aromatic bonds as pairs of atoms. Bonds to metals are left out, they would spoil the count of electrons. */
    private Set<Long> aromaticBonds() throws CDKException {
        IAtomContainer c;
        try {
            c = m.clone();
        } catch (CloneNotSupportedException e) {
            throw new CDKException("The structure could not be copied", e);
        }
        c.setStereoElements(List.of());
        for (int i = c.getBondCount() - 1; i >= 0; i--) if (metal(c.getBond(i).getBegin().getIndex()) || metal(c.getBond(i).getEnd().getIndex())) c.removeBond(i);
        new Aromaticity(ElectronDonation.daylight(), Cycles.or(Cycles.all(6), Cycles.relevant())).apply(c);
        Set<Long> s = new HashSet<>();
        for (IBond b : c.bonds()) if (b.isAromatic()) {
            long i = b.getBegin().getIndex(), j = b.getEnd().getIndex();
            s.add(i * n + j);
            s.add(j * n + i);
        }
        return s;
    }

    private boolean metal(int i) {
        return z[i] > 0 && !NONMETALS.contains(z[i]);
    }

    private static int valenceElectrons(int z) {
        return switch (z) {
            case 5, 13, 31, 49 -> 3;
            case 6, 14, 32, 50 -> 4;
            case 7, 15, 33, 51 -> 5;
            case 8, 16, 34, 52 -> 6;
            case 9, 17, 35, 53, 85 -> 7;
            case 10, 18, 36, 54, 86 -> 8;
            default -> z <= 2 ? z : 4;
        };
    }

    private int lonePairs(int i) {
        double sum = 0;
        for (IBond b : m.getAtom(i).bonds()) sum += b.getOrder() == IBond.Order.TRIPLE ? 3 : b.getOrder() == IBond.Order.DOUBLE ? 2 : 1;
        return (int) Math.max(0, Math.floor((valenceElectrons(z[i]) - charge[i] - sum) / 2));
    }

    /** Neighbours that decide about the shape. */
    private int degree(int i) {
        int d = 0;
        for (boolean h : haptic[i]) if (!h) d++;
        return d;
    }

    private boolean pi(int i) {
        for (double o : order[i]) if (o > 1) return true;
        return z[i] == 6 && charge[i] > 0 || z[i] == 5 && nb[i].length == 3;
    }

    /** The atom holds a lone pair next to a multiple bond, so it is flat. */
    private boolean conjugated(int i) {
        if (pi(i) || charge[i] > 0 || z[i] != 7 && z[i] != 8 || smallestRing(i) == 3) return false;
        // The shared atom of two small rings, as in penicillin, cannot be flat.
        int small = 0;
        boolean four = false;
        for (int x = 0; x < nb[i].length; x++)
            for (int y = 0; y < x; y++) {
                int r = ringOf(i, x, y);
                if (r > 0 && r <= 5) small++;
                if (r == 4) four = true;
            }
        if (four && small > 1) return false;
        for (int o : nb[i]) if (z[o] <= 8 && z[o] > 4 && pi(o)) return true;
        return false;
    }

    private Shape shapeOf(int i) {
        int d = degree(i);
        if (metal(i) || z[i] == 0) return d > 1 ? Shape.SPREAD : Shape.ANY;
        if (nb[i].length < 2) return Shape.ANY;
        int two = 0, three = 0, aromatic = 0;
        for (double o : order[i]) {
            if (o == 2) two++;
            if (o == 3) three++;
            if (o == 1.5) aromatic++;
        }
        if (z[i] <= 9) {
            if (d > 4) return Shape.SPREAD;
            if (three > 0 || two > 1) return Shape.LINEAR;
            if (two > 0 || aromatic > 0 || pi(i)) return Shape.PLANAR;
            boolean radical = z[i] == 6 && d == 3 && m.getConnectedSingleElectronsCount(m.getAtom(i)) == 1;
            return radical || conjugated(i) ? Shape.PLANAR : Shape.TETRAHEDRAL;
        }
        if (aromatic > 0) return Shape.PLANAR;
        int s = d + lonePairs(i);
        return s <= 2 ? Shape.LINEAR : s == 3 ? Shape.PLANAR : s == 4 ? Shape.TETRAHEDRAL : Shape.SPREAD;
    }

    // ---- rings ---------------------------------------------------------------------------------

    private void rings() throws CDKException {
        ring = new int[n][];
        Set<Integer> skip = new HashSet<>();
        for (int i = 0; i < n; i++) {
            ring[i] = new int[nb[i].length * nb[i].length];
            if (metal(i)) skip.add(i);
        }
        // Size of the smallest ring through each pair of bonds of an atom; metals are left out.
        for (int i = 0; i < n; i++) {
            if (skip.contains(i)) continue;
            int d = nb[i].length;
            for (int a = 0; a < d; a++) {
                if (skip.contains(nb[i][a]) || nb[nb[i][a]].length < 2) continue;
                int[] dist = new int[n];
                Arrays.fill(dist, -1);
                ArrayDeque<Integer> q = new ArrayDeque<>(List.of(nb[i][a]));
                dist[nb[i][a]] = 0;
                while (!q.isEmpty()) {
                    int v = q.poll();
                    if (dist[v] > 7) break;
                    for (int w : nb[v]) if (w != i && dist[w] < 0 && !skip.contains(w)) {
                        dist[w] = dist[v] + 1;
                        q.add(w);
                    }
                }
                for (int b = 0; b < d; b++) if (b != a && dist[nb[i][b]] > 0) ring[i][a * d + b] = dist[nb[i][b]] + 2;
            }
        }
    }

    private int ringOf(int i, int a, int b) {
        return ring[i][a * nb[i].length + b];
    }

    private int smallestRing(int i) {
        int s = 0;
        for (int r : ring[i]) if (r > 0 && (s == 0 || r < s)) s = r;
        return s;
    }

    /** Smallest ring that contains the bond, 0 for none. */
    private int ringOfBond(int i, int k) {
        int s = 0;
        for (int b = 0; b < nb[i].length; b++) {
            int r = b == k ? 0 : ringOf(i, k, b);
            if (r > 0 && (s == 0 || r < s)) s = r;
        }
        return s;
    }

    // ---- parameters ----------------------------------------------------------------------------

    private int hybrid(int i) {
        return shape[i] == Shape.LINEAR || nb[i].length == 1 && order[i][0] == 3 ? 1 : pi(i) ? 2 : 3;
    }

    private boolean carbonyl(int i) {
        if (z[i] != 6) return false;
        for (int k = 0; k < nb[i].length; k++) if (order[i][k] == 2 && (z[nb[i][k]] == 8 || z[nb[i][k]] == 16)) return true;
        return false;
    }

    private double length(int i, int k) {
        int j = nb[i][k];
        double o = order[i][k];
        if (z[i] > z[j] || z[i] == z[j] && i > j) {
            for (int q = 0; q < nb[j].length; q++) if (nb[j][q] == i) return length(j, q);
        }
        int a = z[i], b = z[j];
        double plain = (RADIUS[Math.min(a, RADIUS.length - 1)] + RADIUS[Math.min(b, RADIUS.length - 1)]) / 100.0;
        if (haptic[i][k]) return plain + 0.13;
        // Nitrogen and oxygen mostly donate a lone pair to a metal, which makes a longer bond.
        if ((a == 7 || a == 8) && metal(j)) return plain + 0.1;
        int hi = hybrid(i), hj = hybrid(j);
        if (a == 1)
            return switch (b) {
                case 1 -> 0.74;
                case 5 -> 1.19;
                case 6 -> hj == 3 ? 1.093 : hj == 2 ? 1.085 : 1.065;
                case 7 -> 1.015;
                case 8 -> 0.97;
                case 9 -> 0.92;
                default -> plain;
            };
        if (a == 6 && b == 6) {
            if (o == 3) return 1.20;
            if (o == 2) return hi == 1 || hj == 1 ? 1.31 : 1.335;
            if (o == 1.5) return 1.395;
            int s = hi + hj;
            return s == 6 ? 1.53 : s == 5 ? 1.505 : s == 4 ? hi == 2 ? 1.47 : 1.465 : s == 3 ? 1.43 : 1.38;
        }
        if (a == 6 && b == 7) {
            if (o == 3) return 1.16;
            if (o == 2) return hi == 1 ? 1.20 : 1.285;
            if (o == 1.5) return 1.35;
            if (hi == 3) return charge[j] > 0 ? 1.50 : 1.46;
            return hi == 1 ? 1.35 : carbonyl(i) ? 1.36 : hj == 3 && charge[j] > 0 ? 1.47 : 1.385;
        }
        if (a == 6 && b == 8) {
            if (o == 3) return 1.13;
            if (o == 2) return hi == 1 ? 1.17 : 1.22;
            if (o == 1.5) return 1.365;
            return hi == 3 ? 1.42 : carbonyl(i) ? charge[j] < 0 ? 1.26 : 1.35 : charge[j] < 0 ? 1.28 : 1.365;
        }
        if (a == 6 && b == 16) return o == 1.5 ? 1.72 : o == 2 ? 1.65 : hi == 3 ? 1.815 : 1.77;
        if (a == 6 && b == 9) return 1.35;
        if (a == 6 && b == 17) return hi == 3 ? 1.78 : 1.74;
        if (a == 6 && b == 35) return hi == 3 ? 1.95 : 1.90;
        if (a == 6 && b == 53) return hi == 3 ? 2.15 : 2.10;
        if (a == 7 && b == 7) return o == 3 ? 1.11 : o == 2 ? hi == 1 || hj == 1 ? 1.18 : 1.25 : o == 1.5 ? 1.34 : pi(i) || pi(j) ? 1.37 : 1.43;
        if (a == 7 && b == 8) return o == 2 || charge[i] > 0 && charge[j] < 0 ? 1.225 : o == 1.5 ? 1.39 : 1.41;
        if (a == 8 && b == 8) return o > 1 ? 1.22 : 1.46;
        // Bonds of oxygen without a hydrogen or carbon to phosphorus and sulfur are all short.
        if (a == 8 && (b == 15 || b == 16)) return nb[i].length == 1 ? b == 15 ? 1.49 : 1.45 : b == 15 ? 1.61 : 1.60;
        if (a == 7 && b == 16) return o > 1 ? 1.55 : 1.65;
        if (a == 16 && b == 16) return o > 1 ? 1.90 : 2.05;
        return plain * (o == 3 ? 0.78 : o == 2 ? 0.87 : o == 1.5 ? 0.92 : 1);
    }

    private static double inner(int size) {
        return size == 0 ? 0 : 180.0 * (size - 2) / size;
    }

    /** Preferred angle between two bonds of an atom, in degrees. */
    private double angle(int i, int a, int b) {
        int r = ringOf(i, a, b), d = nb[i].length;
        if (shape[i] == Shape.LINEAR) return 180;
        if (shape[i] == Shape.PLANAR) {
            if (r > 0 && r <= 5) return z[i] >= 16 ? 93 : inner(r);
            if (r == 6) return 120;
            // What the small rings leave over is shared by the other angles.
            double taken = 0;
            int others = 0;
            if (degree(i) == 3 && d == 3) {
                for (int x = 0; x < 3; x++)
                    for (int y = x + 1; y < 3; y++) {
                        int s = ringOf(i, x, y);
                        if (s > 0 && s <= 6) taken += inner(s);
                        else others++;
                    }
                if (taken > 0 && others > 0) return Math.min(160, (360 - taken) / others);
                int two = -1;
                for (int x = 0; x < 3; x++) if (order[i][x] == 2) two = two < 0 ? x : 9;
                if (two >= 0 && two < 3) return a == two || b == two ? 122.5 : 115;
            }
            if (d == 2 && z[i] == 8) return pi(i) ? 107 : z[nb[i][a]] == 1 || z[nb[i][b]] == 1 ? 108 : 117;
            if (d == 2 && z[i] == 7) return z[nb[i][a]] == 1 || z[nb[i][b]] == 1 ? 111 : 117;
            return 120;
        }
        if (r == 3) return 60;
        if (r == 4) return 89;
        int s = smallestRing(i);
        if (d == 4) return s == 3 ? 117 : s == 4 ? 113 : r == 5 ? 104 : 109.5;
        return switch (z[i]) {
            case 6 -> 109.5;
            case 7 -> 108;
            case 8 -> z[nb[i][a]] == 1 && z[nb[i][b]] == 1 ? 104.5 : z[nb[i][a]] == 1 || z[nb[i][b]] == 1 ? 107 : r == 5 ? 107 : 112;
            case 15 -> 100;
            case 16 -> d == 2 ? 99 : 103;
            default -> z[i] > 16 ? 95 : 109.5;
        };
    }

    // ---- terms ---------------------------------------------------------------------------------

    private void terms() {
        List<int[]> lone = new ArrayList<>();
        for (int i = 0; i < atoms; i++)
            if (shape[i] == Shape.SPREAD && !metal(i) && z[i] > 9) for (int k = lonePairs(i); k > 0; k--) lone.add(new int[]{i, n++});
        z = Arrays.copyOf(z, n);
        double[][] near = new double[n][n];
        for (int i = 0; i < atoms; i++)
            for (int k = 0; k < nb[i].length; k++) {
                int j = nb[i][k];
                near[i][j] = length(i, k);
                if (i < j) {
                    bonds.add(new int[]{i, j});
                    bondP.add(new double[]{haptic[i][k] || metal(i) || metal(j) ? 150 : 350, near[i][j]});
                }
            }
        for (int[] l : lone) {
            z[l[1]] = -1;
            near[l[0]][l[1]] = near[l[1]][l[0]] = 1;
            bonds.add(l);
            bondP.add(new double[]{350, 1});
        }
        double[][] second = new double[n][n];
        for (int i = 0; i < atoms; i++) {
            int d = nb[i].length;
            if (shape[i] == Shape.SPREAD) {
                spread(i, lone, near, second);
                continue;
            }
            for (int a = 0; a < d; a++)
                for (int b = a + 1; b < d; b++) {
                    int p = nb[i][a], q = nb[i][b];
                    if (haptic[i][a] || haptic[i][b]) {
                        second[p][q] = second[q][p] = Math.max(second[p][q], 0.01);
                        continue;
                    }
                    double t = Math.toRadians(angle(i, a, b)), c = Math.cos(t), s = Math.sin(t);
                    angles.add(new int[]{p, i, q});
                    angleP.add(new double[]{t > 3.1 ? 0 : 1, (t > 3.1 ? 40 : 50) / Math.max(0.3, t > 3.1 ? 1 : s * s), c, 0});
                    if (near[p][q] == 0) second[p][q] = second[q][p] = Math.sqrt(near[i][p] * near[i][p] + near[i][q] * near[i][q] - 2 * near[i][p] * near[i][q] * c);
                }
            if (shape[i] == Shape.PLANAR && degree(i) == 3) {
                int[] t = new int[4];
                t[0] = i;
                double len = 1;
                for (int k = 0, c = 1; k < d; k++) if (!haptic[i][k]) {
                    t[c++] = nb[i][k];
                    len *= near[i][nb[i][k]];
                }
                planes.add(t);
                planeP.add(new double[]{pi(i) ? 40 : carbonylNext(i) ? 8 : 3, len});
            }
        }
        stereo(near);
        for (int j = 0; j < atoms; j++) for (int k = 0; k < nb[j].length; k++) if (j < nb[j][k] && !haptic[j][k]) torsion(j, k);
        nonbonded(near, second);
        bounds(near, second);
    }

    private boolean carbonylNext(int i) {
        for (int o : nb[i]) if (carbonyl(o)) return true;
        return false;
    }

    /** Ligands keep away from each other; opposite ones are taken from the drawing when it shows them. */
    private void spread(int i, List<int[]> lone, double[][] near, double[][] second) {
        List<Integer> l = new ArrayList<>();
        for (int o : nb[i]) l.add(o);
        for (int[] x : lone) if (x[0] == i) l.add(x[1]);
        int[] opposite = opposite(i, l);
        // Atoms of one ring that the metal sits on belong together.
        int[] group = new int[l.size()];
        for (int a = 0; a < group.length; a++) group[a] = a;
        for (boolean more = true; more; ) {
            more = false;
            for (int a = 0; a < group.length; a++)
                for (int b = 0; b < a; b++) if (near[l.get(a)][l.get(b)] > 0 && group[a] != group[b]) {
                    group[a] = group[b] = Math.min(group[a], group[b]);
                    more = true;
                }
        }
        for (int a = 0; a < l.size(); a++)
            for (int b = a + 1; b < l.size(); b++) {
                int p = l.get(a), q = l.get(b);
                boolean bound = near[p][q] > 0;
                double far = near[i][p] + near[i][q];
                if (second[p][q] == 0 && !bound) second[p][q] = second[q][p] = 0.01;
                if (bound || group[a] == group[b]) continue;
                double w = (p >= atoms ? 2 : 1) * (q >= atoms ? 2 : 1);
                angles.add(new int[]{p, i, q});
                angleP.add(new double[]{2, 14 * w, 0, 0});
                if (opposite == null) continue;
                double c = opposite[a] == b ? -1 : 0;
                angles.add(new int[]{p, i, q});
                angleP.add(new double[]{c < 0 ? 0 : 1, 40, c, 0});
                second[p][q] = second[q][p] = c < 0 ? far : Math.hypot(near[i][p], near[i][q]);
            }
    }

    private int[] opposite(int i, List<Integer> l) {
        if (!metal(i) || l.size() != 6 && (l.size() != 4 || !SQUARE.contains(z[i]))) return null;
        int d = l.size();
        for (int a = 0; a < d; a++) for (int k = 0; k < nb[i].length; k++) if (haptic[i][k]) return null;
        int[] r = new int[d];
        Arrays.fill(r, -1);
        Point2d c = m.getAtom(i).getPoint2d();
        double[] t = new double[d];
        for (int a = 0; a < d; a++) {
            Point2d q = m.getAtom(l.get(a)).getPoint2d();
            if (c == null || q == null) return null;
            t[a] = Math.atan2(q.y - c.y, q.x - c.x);
        }
        if (d == 4) {
            Integer[] o = {0, 1, 2, 3};
            Arrays.sort(o, Comparator.comparingDouble(x -> t[x]));
            for (int k = 0; k < 4; k++) r[o[k]] = o[(k + 2) % 4];
            return r;
        }
        for (int a = 0; a < d; a++)
            for (int b = 0; b < d; b++) if (a != b && Math.cos(t[a] - t[b]) < -0.94) {
                if (r[a] >= 0) return null;
                r[a] = b;
            }
        for (int a = 0; a < d; a++) if (r[a] < 0 || r[r[a]] != a) return null;
        return r;
    }

    private void stereo(double[][] near) {
        for (IStereoElement<?, ?> e : m.stereoElements()) {
            int cls = e.getConfigClass(), cfg = e.getConfigOrder();
            if (cls == IStereoElement.TH || cls == IStereoElement.AL) {
                int f = ((IAtom) e.getFocus()).getIndex();
                List<Integer> c = new ArrayList<>();
                for (Object o : e.getCarriers()) c.add(((IAtom) o).getIndex());
                if (c.size() != 4) continue;
                double s = cfg == IStereoElement.LEFT ? -1 : 1;
                if (cls == IStereoElement.AL) {
                    // An end that stands for its own hydrogen.
                    for (int k = 0; k < 4; k++) {
                        int end = c.get(k);
                        for (int o : nb[end]) if (m.getBond(m.getAtom(end), m.getAtom(f)) != null && o != f && !c.contains(o)) c.set(k, o);
                    }
                    if (new HashSet<>(c).size() < 4) continue;
                    centres.add(new int[]{c.get(0), c.get(1), c.get(2), c.get(3)});
                    centreP.add(new double[]{s, 6, 0.4});
                    continue;
                }
                int gap = c.indexOf(f);
                int[][] even = {{0, 1, 2, 3}, {1, 0, 3, 2}, {2, 0, 1, 3}, {3, 0, 2, 1}};
                for (int k = 0; k < 4; k++) {
                    if (gap >= 0 && gap != k) continue;
                    int a = c.get(even[k][1]), b = c.get(even[k][2]), d = c.get(even[k][3]);
                    centres.add(new int[]{f, a, b, d});
                    centreP.add(new double[]{s, near[f][a] * near[f][b] * near[f][d], smallestRing(f) == 3 ? 0.25 : 0.45});
                }
            } else if (cls == IStereoElement.CT) {
                IBond f = (IBond) e.getFocus(), a = (IBond) e.getCarriers().get(0), b = (IBond) e.getCarriers().get(1);
                IAtom x = f.getBegin(), y = f.getEnd();
                if (!a.contains(x)) {
                    IAtom t = x;
                    x = y;
                    y = t;
                }
                sides.add(new int[]{a.getOther(x).getIndex(), x.getIndex(), y.getIndex(), b.getOther(y).getIndex(), cfg == IStereoElement.TOGETHER ? 1 : -1});
            }
        }
    }

    private void torsion(int j, int k) {
        int c = nb[j][k];
        double o = order[j][k];
        if (nb[c].length < 2 || nb[j].length < 2 || shape[j] == Shape.LINEAR || shape[c] == Shape.LINEAR || shape[j] == Shape.SPREAD || shape[c] == Shape.SPREAD
                || ringOfBond(j, k) == 3) return;
        for (int[] s : sides) if (s[1] == j && s[2] == c || s[1] == c && s[2] == j) {
            torsions.add(new int[]{s[0], s[1], s[2], s[3]});
            torsionP.add(new double[]{60, 1, s[4]});
        }
        List<int[]> l = new ArrayList<>();
        for (int a = 0; a < nb[j].length; a++)
            for (int b = 0; b < nb[c].length; b++)
                if (nb[j][a] != c && nb[c][b] != j && nb[j][a] != nb[c][b] && !haptic[j][a] && !haptic[c][b]) l.add(new int[]{nb[j][a], j, c, nb[c][b], a, b});
        if (l.isEmpty()) return;
        boolean fj = shape[j] == Shape.PLANAR, fc = shape[c] == Shape.PLANAR;
        double v, sign;
        int fold;
        if (fj && fc) {
            fold = 2;
            sign = 1;
            boolean amide = z[j] == 7 && carbonyl(c) || z[c] == 7 && carbonyl(j), hetero = z[j] == 7 || z[c] == 7;
            boolean oxygen = z[j] == 8 || z[c] == 8;
            v = o == 2 ? 50 : o == 1.5 ? 28 : amide ? 18 : oxygen ? carbonyl(j) || carbonyl(c) ? 10 : 3 : hetero ? 6 : ringOfBond(j, k) > 0 ? 5 : aromatic(j) && aromatic(c) ? 2.5 : 5;
            if (oxygen && o == 1 && (carbonyl(j) || carbonyl(c)))
                // Esters and acids: the substituent of the oxygen is on the side of the double bond.
                for (int[] t : l) if ((carbonyl(j) ? order[j][t[4]] : order[c][t[5]]) == 2) {
                    torsions.add(new int[]{t[0], t[1], t[2], t[3]});
                    torsionP.add(new double[]{5, 1, 1});
                }
        } else if (fj || fc) {
            fold = 3;
            v = 1.2;
            sign = 1;
            // Only the double bond has a preference, it eclipses a bond of the neighbour.
            l.removeIf(t -> (fj ? order[j][t[4]] : order[c][t[5]]) != 2);
            if (l.isEmpty()) return;
        } else if ((z[j] == 8 || z[j] == 16 || z[j] == 34 || z[j] == 7) && (z[c] == 8 || z[c] == 16 || z[c] == 34 || z[c] == 7) && nb[j].length < 4 && nb[c].length < 4) {
            fold = 2;
            v = z[j] >= 16 && z[c] >= 16 ? 8 : 4;
            sign = -1;
        } else {
            fold = 3;
            boolean light = z[j] == 6 && z[c] == 6;
            v = light ? 2.4 : z[j] > 9 || z[c] > 9 ? 1 : 1.4;
            sign = -1;
        }
        for (int[] t : l) {
            torsions.add(new int[]{t[0], t[1], t[2], t[3]});
            torsionP.add(new double[]{v / l.size(), fold, sign});
        }
    }

    private boolean aromatic(int i) {
        for (double o : order[i]) if (o == 1.5) return true;
        return false;
    }

    /** Distance of the energy minimum and its depth, after the Universal Force Field. */
    private static double[] sphere(int z) {
        return switch (z) {
            case 1 -> new double[]{2.75, 0.044};
            case 5 -> new double[]{4.08, 0.18};
            case 6 -> new double[]{3.75, 0.105};
            case 7 -> new double[]{3.55, 0.069};
            case 8 -> new double[]{3.4, 0.06};
            case 9 -> new double[]{3.3, 0.05};
            case 14 -> new double[]{4.3, 0.2};
            case 15 -> new double[]{4.1, 0.2};
            case 16 -> new double[]{4.0, 0.2};
            case 17 -> new double[]{3.9, 0.2};
            case 35 -> new double[]{4.1, 0.2};
            case 53 -> new double[]{4.4, 0.25};
            default -> new double[]{z > 18 ? 3.3 : 3.0, 0.06};
        };
    }

    private boolean polar(int h) {
        return z[h] == 1 && nb[h].length == 1 && (z[nb[h][0]] == 7 || z[nb[h][0]] == 8);
    }

    private boolean acceptor(int i) {
        return i < atoms && (z[i] == 8 || z[i] == 7 && !conjugated(i) && charge[i] <= 0 && nb[i].length < 4 && !(pi(i) && nb[i].length > 2));
    }

    private void nonbonded(double[][] near, double[][] second) {
        for (int i = 0; i < atoms; i++) {
            Set<Integer> third = new HashSet<>();
            for (int a : nb[i]) for (int b : nb[a]) if (b != i) for (int c : nb[b]) if (c != a) third.add(c);
            for (int j = i + 1; j < atoms; j++) {
                if (near[i][j] > 0 || second[i][j] > 0) continue;
                double[] a = sphere(z[i]), b = sphere(z[j]);
                double r = Math.sqrt(a[0] * b[0]), e = Math.sqrt(a[1] * b[1]);
                if (!third.contains(j) && (polar(i) && acceptor(j) || polar(j) && acceptor(i))) {
                    r = 1.95;
                    e = 2;
                }
                pairs.add(new int[]{i, j});
                pairP.add(new double[]{r, e});
            }
        }
    }

    // ---- energy --------------------------------------------------------------------------------

    /** Energy in roughly kcal/mol and its gradient; four coordinates per point, the last one is not used here. */
    double energy(double[] x, double[] g) {
        Arrays.fill(g, 0);
        double e = 0;
        for (int t = 0; t < bonds.size(); t++) {
            int i = 4 * bonds.get(t)[0], j = 4 * bonds.get(t)[1];
            double[] p = bondP.get(t);
            double dx = x[i] - x[j], dy = x[i + 1] - x[j + 1], dz = x[i + 2] - x[j + 2], r = Math.sqrt(dx * dx + dy * dy + dz * dz) + 1e-12, d = r - p[1];
            e += p[0] * d * d;
            push(g, i, j, 2 * p[0] * d / r, dx, dy, dz);
        }
        for (int t = 0; t < angles.size(); t++) e += bend(x, g, angles.get(t), angleP.get(t));
        for (int t = 0; t < torsions.size(); t++) e += twist(x, g, torsions.get(t), torsionP.get(t));
        for (int t = 0; t < planes.size(); t++) {
            double[] p = planeP.get(t);
            double v = volume(x, planes.get(t)) / p[1];
            e += p[0] * v * v;
            volumeGradient(x, g, planes.get(t), 2 * p[0] * v / p[1]);
        }
        e += chirality(x, g, 60);
        for (int t = 0; t < pairs.size(); t++) {
            int i = 4 * pairs.get(t)[0], j = 4 * pairs.get(t)[1];
            double[] p = pairP.get(t);
            double dx = x[i] - x[j], dy = x[i + 1] - x[j + 1], dz = x[i + 2] - x[j + 2], q = dx * dx + dy * dy + dz * dz;
            if (q > 144) continue;
            double r = Math.sqrt(q) + 1e-12, c = 0.65 * p[0], u = Math.max(r, c), s = p[0] / u, s6 = s * s * s * s * s * s;
            double f = 12 * p[1] * (s6 - s6 * s6) / u, v = p[1] * (s6 * s6 - 2 * s6);
            // Atoms on top of each other: a constant force instead of an infinite one.
            if (r < c) v += f * (r - c);
            e += v;
            push(g, i, j, f / r, dx, dy, dz);
        }
        return e;
    }

    private static void push(double[] g, int i, int j, double k, double dx, double dy, double dz) {
        g[i] += k * dx;
        g[i + 1] += k * dy;
        g[i + 2] += k * dz;
        g[j] -= k * dx;
        g[j + 1] -= k * dy;
        g[j + 2] -= k * dz;
    }

    private static double bend(double[] x, double[] g, int[] t, double[] p) {
        int a = 4 * t[0], c = 4 * t[1], b = 4 * t[2];
        double ux = x[a] - x[c], uy = x[a + 1] - x[c + 1], uz = x[a + 2] - x[c + 2], vx = x[b] - x[c], vy = x[b + 1] - x[c + 1], vz = x[b + 2] - x[c + 2];
        double uu = ux * ux + uy * uy + uz * uz + 1e-12, vv = vx * vx + vy * vy + vz * vz + 1e-12, w = 1 / Math.sqrt(uu * vv), cos = (ux * vx + uy * vy + uz * vz) * w, e, d;
        if (p[0] == 0) {
            e = p[1] * (1 + cos);
            d = p[1];
        } else if (p[0] == 1) {
            e = p[1] * (cos - p[2]) * (cos - p[2]);
            d = 2 * p[1] * (cos - p[2]);
        } else {
            e = p[1] / (1.05 - cos);
            d = p[1] / ((1.05 - cos) * (1.05 - cos));
        }
        double ax = d * (vx * w - cos * ux / uu), ay = d * (vy * w - cos * uy / uu), az = d * (vz * w - cos * uz / uu);
        double bx = d * (ux * w - cos * vx / vv), by = d * (uy * w - cos * vy / vv), bz = d * (uz * w - cos * vz / vv);
        g[a] += ax;
        g[a + 1] += ay;
        g[a + 2] += az;
        g[b] += bx;
        g[b + 1] += by;
        g[b + 2] += bz;
        g[c] -= ax + bx;
        g[c + 1] -= ay + by;
        g[c + 2] -= az + bz;
        return e;
    }

    /** V/2 (1 - s cos nφ). */
    private static double twist(double[] x, double[] g, int[] t, double[] p) {
        int i = 4 * t[0], j = 4 * t[1], k = 4 * t[2], l = 4 * t[3];
        double fx = x[i] - x[j], fy = x[i + 1] - x[j + 1], fz = x[i + 2] - x[j + 2], gx = x[j] - x[k], gy = x[j + 1] - x[k + 1], gz = x[j + 2] - x[k + 2];
        double hx = x[l] - x[k], hy = x[l + 1] - x[k + 1], hz = x[l + 2] - x[k + 2];
        double ax = fy * gz - fz * gy, ay = fz * gx - fx * gz, az = fx * gy - fy * gx, bx = hy * gz - hz * gy, by = hz * gx - hx * gz, bz = hx * gy - hy * gx;
        double aa = ax * ax + ay * ay + az * az, bb = bx * bx + by * by + bz * bz, gg = Math.sqrt(gx * gx + gy * gy + gz * gz);
        if (aa < 1e-4 || bb < 1e-4 || gg < 1e-4) return 0;
        double w = 1 / Math.sqrt(aa * bb), cos = (ax * bx + ay * by + az * bz) * w;
        double sin = ((by * az - bz * ay) * gx + (bz * ax - bx * az) * gy + (bx * ay - by * ax) * gz) * w / gg, phi = Math.atan2(sin, cos);
        double d = p[0] / 2 * p[2] * p[1] * Math.sin(p[1] * phi), fg = (fx * gx + fy * gy + fz * gz) / (aa * gg), hg = (hx * gx + hy * gy + hz * gz) / (bb * gg);
        double ia = -gg / aa * d, lb = gg / bb * d, ja = (gg / aa + fg) * d, jb = -hg * d, ka = -fg * d, kb = (hg - gg / bb) * d;
        g[i] += ia * ax;
        g[i + 1] += ia * ay;
        g[i + 2] += ia * az;
        g[j] += ja * ax + jb * bx;
        g[j + 1] += ja * ay + jb * by;
        g[j + 2] += ja * az + jb * bz;
        g[k] += ka * ax + kb * bx;
        g[k + 1] += ka * ay + kb * by;
        g[k + 2] += ka * az + kb * bz;
        g[l] += lb * bx;
        g[l + 1] += lb * by;
        g[l + 2] += lb * bz;
        return p[0] / 2 * (1 - p[2] * Math.cos(p[1] * phi));
    }

    /** Triple product of the vectors from the first point to the other three. */
    private static double volume(double[] x, int[] t) {
        int c = 4 * t[0], a = 4 * t[1], b = 4 * t[2], d = 4 * t[3];
        double ax = x[a] - x[c], ay = x[a + 1] - x[c + 1], az = x[a + 2] - x[c + 2], bx = x[b] - x[c], by = x[b + 1] - x[c + 1], bz = x[b + 2] - x[c + 2];
        double dx = x[d] - x[c], dy = x[d + 1] - x[c + 1], dz = x[d + 2] - x[c + 2];
        return ax * (by * dz - bz * dy) + ay * (bz * dx - bx * dz) + az * (bx * dy - by * dx);
    }

    private static void volumeGradient(double[] x, double[] g, int[] t, double f) {
        int c = 4 * t[0];
        for (int k = 1; k < 4; k++) {
            int a = 4 * t[k], b = 4 * t[k % 3 + 1], d = 4 * t[(k + 1) % 3 + 1];
            double bx = x[b] - x[c], by = x[b + 1] - x[c + 1], bz = x[b + 2] - x[c + 2], dx = x[d] - x[c], dy = x[d + 1] - x[c + 1], dz = x[d + 2] - x[c + 2];
            double vx = f * (by * dz - bz * dy), vy = f * (bz * dx - bx * dz), vz = f * (bx * dy - by * dx);
            push(g, a, c, 1, vx, vy, vz);
        }
    }

    private double chirality(double[] x, double[] g, double k) {
        double e = 0;
        for (int t = 0; t < centres.size(); t++) {
            double[] p = centreP.get(t);
            double miss = p[2] - p[0] * volume(x, centres.get(t)) / p[1];
            if (miss <= 0) continue;
            e += k * miss * miss;
            volumeGradient(x, g, centres.get(t), -2 * k * miss * p[0] / p[1]);
        }
        return e;
    }

    // ---- placement -----------------------------------------------------------------------------

    private void bounds(double[][] near, double[][] second) {
        lower = new float[n][n];
        upper = new float[n][n];
        for (int i = 0; i < n; i++)
            for (int j = 0; j < i; j++) {
                float lo, hi = 1e4f;
                if (near[i][j] > 0) lo = hi = (float) near[i][j];
                else if (second[i][j] > 0.1) {
                    lo = (float) second[i][j] * 0.99f;
                    hi = (float) second[i][j] * 1.01f;
                } else lo = second[i][j] > 0 ? 1.3f : z[i] == 1 && z[j] == 1 ? 1.9f : z[i] == 1 || z[j] == 1 ? 2.3f : 2.7f;
                lower[i][j] = lower[j][i] = lo;
                upper[i][j] = upper[j][i] = hi;
            }
        // Atoms three bonds apart: between the cis and trans distance, or exactly one of them.
        for (int t = 0; t < torsions.size(); t++) {
            int[] a = torsions.get(t);
            double[] p = torsionP.get(t);
            int i = a[0], l = a[3];
            if (near[i][l] > 0 || second[i][l] > 0) continue;
            double r = near[a[1]][a[2]], u = near[i][a[1]], v = near[l][a[2]], p1 = second[i][a[2]], p2 = second[l][a[1]];
            if (p1 < 0.1 || p2 < 0.1) continue;
            double x1 = (u * u + r * r - p1 * p1) / (2 * r), y1 = Math.sqrt(Math.max(0, u * u - x1 * x1)), x2 = r - (v * v + r * r - p2 * p2) / (2 * r), y2 = Math.sqrt(Math.max(0, p2 * p2 - x2 * x2));
            double cis = Math.hypot(x2 - x1, y2 - y1), trans = Math.hypot(x2 - x1, y2 + y1);
            boolean fixed = p[1] == 1 && p[0] > 50;
            float lo = (float) (fixed && p[2] < 0 ? trans : cis) * 0.98f, hi = (float) (fixed && p[2] > 0 ? cis : trans) * 1.02f;
            if (fixed || upper[i][l] > 1e3) {
                lower[i][l] = lower[l][i] = lo;
                upper[i][l] = upper[l][i] = hi;
            }
        }
        for (int k = 0; k < n; k++)
            for (int i = 0; i < n; i++) {
                float a = upper[i][k];
                if (a > 1e3) continue;
                for (int j = 0; j < n; j++) if (a + upper[k][j] < upper[i][j]) upper[i][j] = a + upper[k][j];
            }
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) if (lower[i][j] > upper[i][j]) lower[i][j] = upper[i][j];
    }

    /** Coordinates in four dimensions from distances chosen at random within their limits. */
    private double[] scatter(Random rnd) {
        double[][] g = new double[n][n];
        double[] mean = new double[n];
        double all = 0, bias = rnd.nextDouble();
        for (int i = 0; i < n; i++)
            for (int j = 0; j < i; j++) {
                double d = lower[i][j] + (upper[i][j] - lower[i][j]) * (0.3 + 0.5 * bias * rnd.nextDouble() + 0.2 * rnd.nextDouble());
                g[i][j] = g[j][i] = d * d;
            }
        for (int i = 0; i < n; i++) {
            for (double v : g[i]) mean[i] += v / n;
            all += mean[i] / n;
        }
        for (int i = 0; i < n; i++) for (int j = 0; j < n; j++) g[i][j] = -0.5 * (g[i][j] - mean[i] - mean[j] + all);
        double[] x = new double[4 * n];
        double[][] vec = new double[4][];
        for (int k = 0; k < 4; k++) {
            double[] v = new double[n];
            for (int i = 0; i < n; i++) v[i] = rnd.nextGaussian();
            double value = 0;
            for (int it = 0; it < 40; it++) {
                double[] w = new double[n];
                for (int i = 0; i < n; i++) {
                    double s = 0;
                    double[] row = g[i];
                    for (int j = 0; j < n; j++) s += row[j] * v[j];
                    w[i] = s;
                }
                for (int q = 0; q < k; q++) {
                    double s = 0;
                    for (int i = 0; i < n; i++) s += w[i] * vec[q][i];
                    for (int i = 0; i < n; i++) w[i] -= s * vec[q][i];
                }
                value = 0;
                for (double y : w) value += y * y;
                value = Math.sqrt(value);
                if (value < 1e-9) break;
                for (int i = 0; i < n; i++) v[i] = w[i] / value;
            }
            vec[k] = v;
            for (int i = 0; i < n; i++) x[4 * i + k] = v[i] * Math.sqrt(value) + 0.05 * rnd.nextGaussian();
        }
        return x;
    }

    /** How far the distances are outside their limits; the fourth dimension lets atoms pass each other. */
    private double violation(double[] x, double[] g, double fourth, double chiral) {
        Arrays.fill(g, 0);
        double e = chirality(x, g, chiral);
        for (int i = 0; i < n; i++) {
            int a = 4 * i;
            e += fourth * x[a + 3] * x[a + 3];
            g[a + 3] += 2 * fourth * x[a + 3];
            for (int j = 0; j < i; j++) {
                int b = 4 * j;
                double dx = x[a] - x[b], dy = x[a + 1] - x[b + 1], dz = x[a + 2] - x[b + 2], dw = x[a + 3] - x[b + 3], q = dx * dx + dy * dy + dz * dz + dw * dw;
                double lo = lower[i][j], hi = upper[i][j];
                if (q >= lo * lo && q <= hi * hi) continue;
                double r = Math.sqrt(q) + 1e-9, d = r - (r < lo ? lo : hi), k = hi - lo < 0.2 ? 10 : 2;
                e += k * d * d;
                double f = 2 * k * d / r;
                push(g, a, b, f, dx, dy, dz);
                g[a + 3] += f * dw;
                g[b + 3] -= f * dw;
            }
        }
        // Flat atoms and double bonds.
        for (int t = 0; t < planes.size(); t++) {
            double[] p = planeP.get(t);
            double v = volume(x, planes.get(t)) / p[1];
            e += 5 * v * v;
            volumeGradient(x, g, planes.get(t), 10 * v / p[1]);
        }
        return e;
    }

    private interface Function {
        double at(double[] x, double[] g);
    }

    /** Limited-memory BFGS with a simple line search. */
    private static double minimise(Function f, double[] x, int steps, double tolerance) {
        int len = x.length, keep = 8;
        double[] g = new double[len], y = new double[len], h = new double[len], d = new double[len];
        double[][] s = new double[keep][], t = new double[keep][];
        double[] rho = new double[keep], alpha = new double[keep];
        int count = 0;
        double e = f.at(x, g);
        for (int it = 0; it < steps; it++) {
            double norm = 0;
            for (double v : g) norm = Math.max(norm, Math.abs(v));
            if (norm < tolerance || Double.isNaN(e)) break;
            for (int i = 0; i < len; i++) d[i] = -g[i];
            for (int k = count - 1; k >= Math.max(0, count - keep); k--) {
                int c = k % keep;
                alpha[c] = rho[c] * dot(s[c], d);
                add(d, t[c], -alpha[c]);
            }
            if (count > 0) {
                int c = (count - 1) % keep;
                double k = 1 / (rho[c] * dot(t[c], t[c]));
                for (int i = 0; i < len; i++) d[i] *= k;
            }
            for (int k = Math.max(0, count - keep); k < count; k++) {
                int c = k % keep;
                add(d, s[c], alpha[c] - rho[c] * dot(t[c], d));
            }
            double slope = dot(d, g);
            if (slope >= 0) {
                count = 0;
                for (int i = 0; i < len; i++) d[i] = -g[i];
                slope = -dot(g, g);
            }
            double big = 0;
            for (double v : d) big = Math.max(big, Math.abs(v));
            double step = Math.min(1, 0.4 / big), next = e;
            boolean ok = false;
            for (int k = 0; k < 20; k++, step /= 2.5) {
                for (int i = 0; i < len; i++) y[i] = x[i] + step * d[i];
                next = f.at(y, h);
                if (next <= e + 1e-4 * step * slope) {
                    ok = true;
                    break;
                }
            }
            if (!ok) {
                if (count == 0) break;
                count = 0;
                continue;
            }
            double[] ds = new double[len], dg = new double[len];
            for (int i = 0; i < len; i++) {
                ds[i] = y[i] - x[i];
                dg[i] = h[i] - g[i];
            }
            double c = dot(ds, dg);
            if (c > 1e-10) {
                s[count % keep] = ds;
                t[count % keep] = dg;
                rho[count % keep] = 1 / c;
                count++;
            }
            System.arraycopy(y, 0, x, 0, len);
            System.arraycopy(h, 0, g, 0, len);
            e = next;
        }
        return e;
    }

    private static double dot(double[] a, double[] b) {
        double s = 0;
        for (int i = 0; i < a.length; i++) s += a[i] * b[i];
        return s;
    }

    private static void add(double[] a, double[] b, double k) {
        for (int i = 0; i < a.length; i++) a[i] += k * b[i];
    }

    private record Attempt(double[] x, double energy) {}

    private double[] solve() {
        if (n == 1) return new double[4];
        int heavy = 0;
        for (int v : z) if (v > 1) heavy++;
        int tries = heavy <= 3 ? 4 : n > 300 ? 3 : n > 150 ? 8 : 24;
        long end = System.nanoTime() + 20_000_000_000L;
        Attempt best = null;
        // Difficult cages and many stereocentres may need more attempts.
        for (int round = 0; round < 5 && best == null && (round == 0 || System.nanoTime() < end); round++) {
            int seed = 7919 * round;
            best = IntStream.range(0, tries).parallel().mapToObj(k -> attempt(seed + k, k > 1 && System.nanoTime() > end)).filter(Objects::nonNull)
                    .min(Comparator.comparingDouble(Attempt::energy)).orElse(null);
        }
        if (best == null) return null;
        minimise(this::energy, best.x, n > 300 ? 300 : 3000, 0.01);
        return best.x;
    }

    private Attempt attempt(int seed, boolean late) {
        if (late) return null;
        double[] x = scatter(new Random(seed * 104729L + 17));
        int steps = n > 300 ? 120 : 250;
        minimise((a, g) -> violation(a, g, 0.1, 20), x, steps, 0.05);
        minimise((a, g) -> violation(a, g, 3, 40), x, steps, 0.05);
        for (int i = 0; i < n; i++) x[4 * i + 3] = 0;
        double e = minimise(this::energy, x, n > 300 ? 300 : 500, 0.1);
        return Double.isFinite(e) && valid(x) ? new Attempt(x, e) : null;
    }

    private boolean valid(double[] x) {
        for (int t = 0; t < centres.size(); t++) if (centreP.get(t)[0] * volume(x, centres.get(t)) / centreP.get(t)[1] < 0.6 * centreP.get(t)[2]) return false;
        for (int[] s : sides) if (Math.cos(dihedral(x, s[0], s[1], s[2], s[3])) * s[4] < 0.5) return false;
        for (int t = 0; t < bonds.size(); t++) {
            double r = distance(x, bonds.get(t)[0], bonds.get(t)[1]) / bondP.get(t)[1];
            if (r < 0.8 || r > 1.25) return false;
        }
        for (int[] p : pairs) if (distance(x, p[0], p[1]) < (z[p[0]] == 1 || z[p[1]] == 1 ? 1.2 : 1.8)) return false;
        return true;
    }

    static double distance(double[] x, int i, int j) {
        double dx = x[4 * i] - x[4 * j], dy = x[4 * i + 1] - x[4 * j + 1], dz = x[4 * i + 2] - x[4 * j + 2];
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private static double dihedral(double[] x, int i, int j, int k, int l) {
        Point3d[] p = new Point3d[4];
        int c = 0;
        for (int a : new int[]{i, j, k, l}) p[c++] = new Point3d(x[4 * a], x[4 * a + 1], x[4 * a + 2]);
        return dihedral(p[0], p[1], p[2], p[3]);
    }

    /** Dihedral angle in radians, positive clockwise when looking along the middle bond. */
    static double dihedral(Point3d a, Point3d b, Point3d c, Point3d d) {
        javax.vecmath.Vector3d u = new javax.vecmath.Vector3d(b), v = new javax.vecmath.Vector3d(c), w = new javax.vecmath.Vector3d(d), p = new javax.vecmath.Vector3d(), q = new javax.vecmath.Vector3d();
        u.sub(a);
        v.sub(b);
        w.sub(c);
        p.cross(u, v);
        q.cross(v, w);
        return Math.atan2(v.length() * u.dot(q), p.dot(q));
    }

    int points() {
        return n;
    }
}
