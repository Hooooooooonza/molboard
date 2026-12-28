package molboard;

import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.interfaces.IBond;

import javax.vecmath.Point3d;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.stream.IntStream;

/**
 * Draws a molecule from shaded balls and rods. Every pixel is computed directly from the shapes, so it needs no graphics
 * driver and looks the same everywhere.
 */
final class Scene3D {
    enum Style {
        BALLS("Ball and Stick"), STICKS("Sticks"), SPACE("Space Filling"), WIRES("Wireframe");

        final String title;

        Style(String title) {
            this.title = title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    private static final Map<String, Integer> COLORS = new HashMap<>();
    private static final Map<String, Double> RADII = Map.ofEntries(Map.entry("H", 1.1), Map.entry("C", 1.7), Map.entry("N", 1.55), Map.entry("O", 1.52), Map.entry("F", 1.47),
            Map.entry("P", 1.8), Map.entry("S", 1.8), Map.entry("Cl", 1.75), Map.entry("Br", 1.85), Map.entry("I", 1.98), Map.entry("Si", 2.1), Map.entry("B", 1.92),
            Map.entry("He", 1.4), Map.entry("Ne", 1.54), Map.entry("Ar", 1.88), Map.entry("Se", 1.9));

    static {
        for (String s : ("H FFFFFF C 8C8C8C N 3A5CF5 O F01818 F 8FDC50 Cl 25D825 Br A83232 I 9410A0 S F5DC28 P FF8A10 B FFB0B0 Si E8C09A Se FFA100 Li CC80FF Na AB5CF2 K 8F40D4 Mg 7CE000 "
                + "Ca 3DDC10 Al BFA6A6 Ti BFC2C7 Cr 8A99C7 Mn 9C7AC7 Fe E06633 Co F090A0 Ni 50D050 Cu C88033 Zn 7D80B0 Mo 54B5B5 Ru 248F8F Rh 0A7D8C Pd 2A7D95 Ag C0C0C0 Sn 668080 "
                + "Pt D0D0E0 Au FFD123 Hg B8B8D0 Pb 575961 Ir 175487 He D9FFFF Ne B3E3F5 Ar 80D1E3 Xe 429EB0").replaceAll(" ([0-9A-F]{6})", "=$1").split(" ")) {
            int i = s.indexOf('=');
            COLORS.put(s.substring(0, i), Integer.parseInt(s.substring(i + 1), 16));
        }
    }

    final IAtomContainer molecule;
    private final Point3d[] at;
    private final int[] color;
    private final double[] radius;
    private final boolean[] hydrogen;
    private final double size;

    Style style = Style.BALLS;
    boolean hydrogens = true;
    Color background = Color.BLACK;
    double zoom = 1, panX, panY;
    /** Rows of the rotation matrix. */
    private double[] turn = {1, 0, 0, 0, 1, 0, 0, 0, 1};

    // Result of the last drawing, for picking atoms with the mouse.
    private int[] owner = {};
    private int ownerWidth;
    private double k, cx, cy, eye;
    private double[][] seen = {};

    Scene3D(IAtomContainer m) {
        molecule = m;
        int n = m.getAtomCount();
        at = new Point3d[n];
        color = new int[n];
        radius = new double[n];
        hydrogen = new boolean[n];
        Point3d c = new Point3d();
        for (IAtom a : m.atoms()) c.scaleAdd(1.0 / n, a.getPoint3d(), c);
        double r = 0;
        for (int i = 0; i < n; i++) {
            IAtom a = m.getAtom(i);
            at[i] = new Point3d(a.getPoint3d());
            at[i].sub(c);
            color[i] = COLORS.getOrDefault(a.getSymbol(), 0xD070A8);
            radius[i] = RADII.getOrDefault(a.getSymbol(), 2.0);
            hydrogen[i] = "H".equals(a.getSymbol());
            r = Math.max(r, at[i].distance(new Point3d()) + 0.8 * radius[i]);
        }
        size = Math.max(r, 2.2);
    }

    /** Turns the molecule around the axes of the screen, in radians. */
    void rotate(double aboutX, double aboutY, double aboutZ) {
        double[][] axes = {{1, 0, 0, aboutX}, {0, 1, 0, aboutY}, {0, 0, 1, aboutZ}};
        for (double[] a : axes) {
            if (a[3] == 0) continue;
            double c = Math.cos(a[3]), s = Math.sin(a[3]);
            double[] r = a[0] == 1 ? new double[]{1, 0, 0, 0, c, -s, 0, s, c} : a[1] == 1 ? new double[]{c, 0, s, 0, 1, 0, -s, 0, c} : new double[]{c, -s, 0, s, c, 0, 0, 0, 1};
            double[] t = new double[9];
            for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) for (int q = 0; q < 3; q++) t[3 * i + j] += r[3 * i + q] * turn[3 * q + j];
            turn = t;
        }
        // Rounding must not deform the molecule after many small turns.
        double l = Math.sqrt(turn[0] * turn[0] + turn[1] * turn[1] + turn[2] * turn[2]);
        for (int i = 0; i < 3; i++) turn[i] /= l;
        double d = turn[0] * turn[3] + turn[1] * turn[4] + turn[2] * turn[5];
        for (int i = 0; i < 3; i++) turn[3 + i] -= d * turn[i];
        l = Math.sqrt(turn[3] * turn[3] + turn[4] * turn[4] + turn[5] * turn[5]);
        for (int i = 0; i < 3; i++) turn[3 + i] /= l;
        turn[6] = turn[1] * turn[5] - turn[2] * turn[4];
        turn[7] = turn[2] * turn[3] - turn[0] * turn[5];
        turn[8] = turn[0] * turn[4] - turn[1] * turn[3];
    }

    void reset() {
        turn = new double[]{1, 0, 0, 0, 1, 0, 0, 0, 1};
        zoom = 1;
        panX = panY = 0;
    }

    boolean visible(int i) {
        // The hydrogens of H2 or of water are the molecule itself.
        return hydrogens || !hydrogen[i] || molecule.getAtom(i).getBondCount() == 0 || "H".equals(molecule.getAtom(i).bonds().iterator().next().getOther(molecule.getAtom(i)).getSymbol());
    }

    private double[] view(double x, double y, double z) {
        return new double[]{turn[0] * x + turn[1] * y + turn[2] * z, turn[3] * x + turn[4] * y + turn[5] * z, turn[6] * x + turn[7] * y + turn[8] * z};
    }

    private double ball(int i) {
        return switch (style) {
            case BALLS -> hydrogen[i] ? 0.27 : 0.18 + 0.14 * radius[i];
            case STICKS -> 0.17;
            case SPACE -> radius[i];
            case WIRES -> 0.035;
        };
    }

    /** A ball (b is null) or a rod with a colour for each half. */
    private record Shape(double[] a, double[] b, double r, int first, int second, int atom) {}

    private List<Shape> shapes() {
        List<Shape> l = new ArrayList<>();
        seen = new double[at.length][];
        for (int i = 0; i < at.length; i++) {
            if (!visible(i)) continue;
            seen[i] = view(at[i].x, at[i].y, at[i].z);
            l.add(new Shape(seen[i], null, ball(i), color[i], color[i], i));
        }
        if (style == Style.SPACE) return l;
        for (IBond b : molecule.bonds()) {
            int i = b.getBegin().getIndex(), j = b.getEnd().getIndex();
            if (seen[i] == null || seen[j] == null) continue;
            int o = b.getOrder() == IBond.Order.TRIPLE ? 3 : b.getOrder() == IBond.Order.DOUBLE ? 2 : 1;
            double r = switch (style) {
                case BALLS -> o == 1 ? 0.1 : o == 2 ? 0.07 : 0.055;
                case STICKS -> 0.17;
                default -> 0.035;
            }, gap = style == Style.BALLS ? o == 2 ? 0.115 : 0.15 : style == Style.WIRES ? 0.1 : 0;
            if (gap == 0) o = 1;
            double[] side = o == 1 ? new double[3] : side(i, j);
            for (int c = 0; c < o; c++) {
                double q = gap * (o == 2 ? 2 * c - 1 : c - 1);
                double[] p = {seen[i][0] + q * side[0], seen[i][1] + q * side[1], seen[i][2] + q * side[2]}, e = {seen[j][0] + q * side[0], seen[j][1] + q * side[1], seen[j][2] + q * side[2]};
                l.add(new Shape(p, e, r, color[i], color[j], -1));
            }
        }
        return l;
    }

    /** Direction in which the rods of a multiple bond lie next to each other: in the plane of the neighbours. */
    private double[] side(int i, int j) {
        Point3d u = new Point3d(at[j]);
        u.sub(at[i]);
        double l = u.distance(new Point3d());
        u.scale(1 / l);
        double[] best = null;
        for (int e : new int[]{i, j})
            for (IBond b : molecule.getAtom(e).bonds()) {
                int o = b.getOther(molecule.getAtom(e)).getIndex();
                if (o == i || o == j) continue;
                double x = at[o].x - at[e].x, y = at[o].y - at[e].y, z = at[o].z - at[e].z, d = x * u.x + y * u.y + z * u.z;
                double[] v = {x - d * u.x, y - d * u.y, z - d * u.z};
                double q = v[0] * v[0] + v[1] * v[1] + v[2] * v[2];
                if (best == null && q > 0.05) best = new double[]{v[0] / Math.sqrt(q), v[1] / Math.sqrt(q), v[2] / Math.sqrt(q)};
            }
        if (best == null) {
            // Nothing decides, any perpendicular direction will do.
            double[] v = Math.abs(u.x) < 0.8 ? new double[]{0, u.z, -u.y} : new double[]{-u.z, 0, u.x};
            double q = Math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]);
            best = new double[]{v[0] / q, v[1] / q, v[2] / q};
        }
        return view(best[0], best[1], best[2]);
    }

    /** Draws into a new picture; fine means smooth edges at four times the work. */
    BufferedImage draw(int width, int height, boolean fine) {
        int f = fine ? 2 : 1, w = Math.max(1, width) * f, h = Math.max(1, height) * f;
        List<Shape> l = shapes();
        eye = 4.5 * size;
        k = 0.92 * Math.min(w, h) / 2 / size * zoom;
        cx = w / 2.0 + panX * Math.min(w, h);
        cy = h / 2.0 + panY * Math.min(w, h);
        int[] rgb = new int[w * h];
        float[] depth = new float[w * h];
        owner = new int[w * h];
        ownerWidth = w;
        int back = background.getRGB() | 0xFF000000;
        Arrays.fill(rgb, back);
        Arrays.fill(depth, Float.NEGATIVE_INFINITY);
        Arrays.fill(owner, -1);
        int bands = Math.min(h, 4 * Runtime.getRuntime().availableProcessors());
        IntStream.range(0, bands).parallel().forEach(b -> {
            int from = (int) ((long) h * b / bands), to = (int) ((long) h * (b + 1) / bands);
            for (Shape s : l) if (s.b == null) ball(s, rgb, depth, w, from, to, back);
                else rod(s, rgb, depth, w, from, to, back);
        });
        BufferedImage im = new BufferedImage(w / f, h / f, BufferedImage.TYPE_INT_RGB);
        int[] out = ((java.awt.image.DataBufferInt) im.getRaster().getDataBuffer()).getData();
        if (f == 1) System.arraycopy(rgb, 0, out, 0, out.length);
        else
            for (int y = 0; y < h / 2; y++)
                for (int x = 0; x < w / 2; x++) {
                    int p = 2 * y * w + 2 * x, a = rgb[p], b = rgb[p + 1], c = rgb[p + w], d = rgb[p + w + 1];
                    int rb = (a & 0xFF00FF) + (b & 0xFF00FF) + (c & 0xFF00FF) + (d & 0xFF00FF), g = (a & 0xFF00) + (b & 0xFF00) + (c & 0xFF00) + (d & 0xFF00);
                    out[y * (w / 2) + x] = rb >> 2 & 0xFF00FF | g >> 2 & 0xFF00;
                }
        return im;
    }

    /** Pixel columns and rows that the ball can touch. */
    private int[] box(double[] c, double r) {
        double near = k * eye / Math.max(0.05 * eye, eye - c[2] - r), far = k * eye / (eye - c[2] + r), px = 2;
        double x1 = Math.min((c[0] - r) * near, (c[0] - r) * far), x2 = Math.max((c[0] + r) * near, (c[0] + r) * far);
        double y1 = Math.min((c[1] - r) * near, (c[1] - r) * far), y2 = Math.max((c[1] + r) * near, (c[1] + r) * far);
        return new int[]{(int) (cx + x1 - px), (int) (cx + x2 + px), (int) (cy - y2 - px), (int) (cy - y1 + px)};
    }

    private void ball(Shape s, int[] rgb, float[] depth, int w, int from, int to, int back) {
        int[] b = box(s.a, s.r);
        double ex = -s.a[0], ey = -s.a[1], ez = eye - s.a[2], c = ex * ex + ey * ey + ez * ez - s.r * s.r;
        for (int py = Math.max(from, b[2]); py < Math.min(to, b[3] + 1); py++) {
            double dy = (cy - py - 0.5) / k;
            for (int px = Math.max(0, b[0]); px < Math.min(w, b[1] + 1); px++) {
                double dx = (px + 0.5 - cx) / k, dz = -eye, a = dx * dx + dy * dy + dz * dz, h = ex * dx + ey * dy + ez * dz, q = h * h - a * c;
                if (q <= 0) continue;
                double t = (-h - Math.sqrt(q)) / a, z = eye + t * dz;
                int p = py * w + px;
                if (z <= depth[p] || t <= 0) continue;
                depth[p] = (float) z;
                owner[p] = s.atom;
                rgb[p] = shade(s.first, (ex + t * dx) / s.r, (ey + t * dy) / s.r, (ez + t * dz) / s.r, z, back);
            }
        }
    }

    private void rod(Shape s, int[] rgb, float[] depth, int w, int from, int to, int back) {
        int[] b1 = box(s.a, s.r), b2 = box(s.b, s.r);
        double ux = s.b[0] - s.a[0], uy = s.b[1] - s.a[1], uz = s.b[2] - s.a[2], len = Math.sqrt(ux * ux + uy * uy + uz * uz);
        ux /= len;
        uy /= len;
        uz /= len;
        double ex = -s.a[0], ey = -s.a[1], ez = eye - s.a[2], eu = ex * ux + ey * uy + ez * uz, mx = ex - eu * ux, my = ey - eu * uy, mz = ez - eu * uz;
        double c = mx * mx + my * my + mz * mz - s.r * s.r;
        for (int py = Math.max(from, Math.min(b1[2], b2[2])); py < Math.min(to, Math.max(b1[3], b2[3]) + 1); py++) {
            double dy = (cy - py - 0.5) / k;
            for (int px = Math.max(0, Math.min(b1[0], b2[0])); px < Math.min(w, Math.max(b1[1], b2[1]) + 1); px++) {
                double dx = (px + 0.5 - cx) / k, dz = -eye, du = dx * ux + dy * uy + dz * uz, nx = dx - du * ux, ny = dy - du * uy, nz = dz - du * uz;
                double a = nx * nx + ny * ny + nz * nz, h = mx * nx + my * ny + mz * nz, q = h * h - a * c;
                if (q <= 0 || a < 1e-12) continue;
                double t = (-h - Math.sqrt(q)) / a, along = eu + t * du, z = eye + t * dz;
                if (along < 0 || along > len || t <= 0) continue;
                int p = py * w + px;
                if (z <= depth[p]) continue;
                depth[p] = (float) z;
                owner[p] = -1;
                rgb[p] = shade(along < len / 2 ? s.first : s.second, (mx + t * nx) / s.r, (my + t * ny) / s.r, (mz + t * nz) / s.r, z, back);
            }
        }
    }

    /** Light from the upper left, a highlight, and what is far away fades into the background. */
    private int shade(int c, double nx, double ny, double nz, double z, int back) {
        double light = Math.max(0, -0.42 * nx + 0.55 * ny + 0.72 * nz), spark = Math.max(0, -0.23 * nx + 0.30 * ny + 0.925 * nz);
        spark *= spark;
        spark *= spark;
        spark *= spark;
        spark *= spark;
        spark *= spark;
        double fog = Math.min(0.45, Math.max(0, 0.22 * (1 - z / size))), m = 0.38 + 0.74 * light, s = 95 * spark;
        int out = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            double v = Math.min(255, (c >> shift & 0xFF) * m + s);
            v += ((back >> shift & 0xFF) - v) * fog;
            out |= (int) v << shift;
        }
        return out;
    }

    /** Place of an atom in the last picture, as a fraction of its size; null when it is not drawn. */
    double[] place(int i) {
        if (i >= seen.length || seen[i] == null || owner.length == 0) return null;
        double p = k * eye / (eye - seen[i][2]);
        return new double[]{(cx + p * seen[i][0]) / ownerWidth, (cy - p * seen[i][1]) * ownerWidth / owner.length, p * ball(i) / ownerWidth};
    }

    /** False when something else in the last picture covers the atom. */
    boolean uncovered(int i) {
        double p = k * eye / (eye - seen[i][2]);
        int x = (int) (cx + p * seen[i][0]), y = (int) (cy - p * seen[i][1]);
        if (x < 0 || x >= ownerWidth || y < 0 || y * ownerWidth >= owner.length) return false;
        return owner[y * ownerWidth + x] == i || style == Style.WIRES || style == Style.STICKS;
    }

    /** Atom at a place given as a fraction of the picture, or -1. */
    int pick(double fx, double fy) {
        if (owner.length == 0) return -1;
        int h = owner.length / ownerWidth, x = (int) (fx * ownerWidth), y = (int) (fy * h);
        if (x < 0 || y < 0 || x >= ownerWidth || y >= h) return -1;
        if (owner[y * ownerWidth + x] >= 0) return owner[y * ownerWidth + x];
        int best = -1;
        double d = Math.max(0.012 * ownerWidth, 0.25 * k);
        for (int i = 0; i < seen.length; i++) {
            if (seen[i] == null) continue;
            double p = k * eye / (eye - seen[i][2]), q = Math.hypot(cx + p * seen[i][0] - x, cy - p * seen[i][1] - y);
            if (q < d) {
                d = q;
                best = i;
            }
        }
        return best;
    }
}
