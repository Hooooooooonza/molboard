package molboard;

import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.io.MDLV2000Writer;
import org.openscience.cdk.silent.SilentChemObjectBuilder;

import javax.swing.*;
import javax.vecmath.Matrix3d;
import javax.vecmath.Point2d;
import javax.vecmath.Point3d;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;

/** Window with the 3D shape of the drawing: turning, measuring and saving. */
final class Viewer3D extends JFrame {
    private static final String HELP = "Drag to turn, wheel to zoom, right drag to move. Click 2 to 4 atoms to measure.";

    private Scene3D scene;
    private String name = "structure";
    private final List<Integer> picked = new ArrayList<>();
    private final View view = new View();
    private final JLabel status = new JLabel(HELP);
    private final JComboBox<Scene3D.Style> style = new JComboBox<>(Scene3D.Style.values());
    private final JCheckBox hydrogens = new JCheckBox("Hydrogens", true), labels = new JCheckBox("Labels"), spin = new JCheckBox("Spin"), white = new JCheckBox("White");
    private final javax.swing.Timer timer = new javax.swing.Timer(33, e -> {
        scene.rotate(0, 0.02, 0);
        view.repaint();
    });

    // ---- shape ---------------------------------------------------------------------------------

    /** The drawn molecules in 3D with explicit hydrogens, turned like in the drawing and placed side by side. */
    static IAtomContainer shape(Page drawing) throws Exception {
        IAtomContainer all = SilentChemObjectBuilder.getInstance().newAtomContainer();
        Page p = drawing.copy();
        // A bond to the centre of a ring becomes a bond to each of its atoms; their hydrogens stay as they were.
        for (Atom a : List.copyOf(p.anchors)) {
            if (!Chem.haptic(a)) continue;
            List<Atom> ring = List.copyOf(a.group), metals = a.bonds.stream().map(b -> b.other(a)).toList();
            for (Atom x : ring) x.hydrogens = Elements.hydrogens(x);
            for (Atom x : metals) x.hydrogens = Elements.hydrogens(x);
            p.remove(a);
            for (Atom m : metals) for (Atom x : ring) if (p.bondBetween(m, x) == null) p.addBond(m, x, 1);
        }
        p.reindex();
        List<List<Atom>> parts = new ArrayList<>(p.components(p.atoms));
        parts.sort(Comparator.comparingDouble(c -> c.stream().mapToDouble(a -> a.x).average().orElse(0)));
        double right = 0;
        for (List<Atom> c : parts) {
            IAtomContainer m = Geometry.build(Chem.toCdk(Chem.isolate(p, c)));
            align(m);
            double lo = 1e9, hi = -1e9, cy = 0, cz = 0;
            for (IAtom a : m.atoms()) {
                lo = Math.min(lo, a.getPoint3d().x);
                hi = Math.max(hi, a.getPoint3d().x);
                cy += a.getPoint3d().y / m.getAtomCount();
                cz += a.getPoint3d().z / m.getAtomCount();
            }
            double shift = all.isEmpty() ? 0 : right + 3.5 - lo;
            for (IAtom a : m.atoms()) {
                Point3d q = a.getPoint3d();
                a.setPoint3d(new Point3d(q.x + shift, q.y - cy, q.z - cz));
            }
            right = hi + shift;
            all.add(m);
        }
        return all;
    }

    /** Turns the shape so that it looks as much as possible like the drawing. */
    static void align(IAtomContainer m) {
        List<Point3d> a = new ArrayList<>(), b = new ArrayList<>();
        for (IAtom x : m.atoms()) {
            Point2d q = x.getPoint2d();
            if (q == null || x.getAtomicNumber() == 1 && x.getBondCount() > 0) continue;
            a.add(new Point3d(x.getPoint3d()));
            b.add(new Point3d(q.x, q.y, 0));
        }
        if (a.size() < 2) return;
        Point3d ca = new Point3d(), cb = new Point3d();
        a.forEach(ca::add);
        b.forEach(cb::add);
        ca.scale(1.0 / a.size());
        cb.scale(1.0 / b.size());
        double[][] s = new double[3][3];
        double norm = 0;
        for (int i = 0; i < a.size(); i++) {
            Point3d u = a.get(i), v = b.get(i);
            u.sub(ca);
            v.sub(cb);
            double[] p = {u.x, u.y, u.z}, q = {v.x, v.y, v.z};
            for (int j = 0; j < 3; j++) for (int k = 0; k < 3; k++) s[j][k] += p[j] * q[k];
            norm += u.distance(new Point3d()) * v.distance(new Point3d());
        }
        // The best rotation is the main eigenvector of this matrix, taken as a quaternion (Horn 1987).
        double[][] h = {{s[0][0] + s[1][1] + s[2][2], s[1][2] - s[2][1], s[2][0] - s[0][2], s[0][1] - s[1][0]},
                {s[1][2] - s[2][1], s[0][0] - s[1][1] - s[2][2], s[0][1] + s[1][0], s[2][0] + s[0][2]},
                {s[2][0] - s[0][2], s[0][1] + s[1][0], s[1][1] - s[0][0] - s[2][2], s[1][2] + s[2][1]},
                {s[0][1] - s[1][0], s[2][0] + s[0][2], s[1][2] + s[2][1], s[2][2] - s[0][0] - s[1][1]}};
        double[] q = {0.9, 0.31, 0.23, 0.17};
        for (int it = 0; it < 500; it++) {
            double[] r = new double[4];
            double l = 0;
            for (int i = 0; i < 4; i++) {
                r[i] = norm * q[i];
                for (int j = 0; j < 4; j++) r[i] += h[i][j] * q[j];
                l += r[i] * r[i];
            }
            if (l < 1e-12) return;
            for (int i = 0; i < 4; i++) q[i] = r[i] / Math.sqrt(l);
        }
        double w = q[0], x = q[1], y = q[2], z = q[3];
        Matrix3d t = new Matrix3d(1 - 2 * (y * y + z * z), 2 * (x * y - w * z), 2 * (x * z + w * y), 2 * (x * y + w * z), 1 - 2 * (x * x + z * z), 2 * (y * z - w * x),
                2 * (x * z - w * y), 2 * (y * z + w * x), 1 - 2 * (x * x + y * y));
        for (IAtom c : m.atoms()) {
            Point3d p = new Point3d(c.getPoint3d());
            p.sub(ca);
            t.transform(p);
            c.setPoint3d(p);
        }
    }

    // ---- files ---------------------------------------------------------------------------------

    static String molfile(IAtomContainer m) throws Exception {
        StringWriter w = new StringWriter();
        try (MDLV2000Writer out = new MDLV2000Writer(w)) {
            out.write(m);
        }
        return w.toString();
    }

    static String xyz(IAtomContainer m, String title) {
        StringBuilder b = new StringBuilder().append(m.getAtomCount()).append('\n').append(title.replaceAll("\\s+", " ")).append('\n');
        for (IAtom a : m.atoms()) b.append(String.format(Locale.ROOT, "%-2s %12.6f %12.6f %12.6f%n", a.getSymbol(), a.getPoint3d().x, a.getPoint3d().y, a.getPoint3d().z).replace("\r", ""));
        return b.toString();
    }

    /** Asks for a file and saves the coordinates; the ending decides about the format. */
    static void save(Component parent, IAtomContainer m, String name) {
        JFileChooser c = new JFileChooser(Settings.PREFS.get("dir", System.getProperty("user.home")));
        var mol = new javax.swing.filechooser.FileNameExtensionFilter("Molfile (*.mol)", "mol");
        var xyz = new javax.swing.filechooser.FileNameExtensionFilter("XYZ, for ORCA and other programs (*.xyz)", "xyz");
        c.setAcceptAllFileFilterUsed(false);
        c.addChoosableFileFilter(mol);
        c.addChoosableFileFilter(xyz);
        c.setFileFilter(Settings.PREFS.get("format3d", "mol").equals("xyz") ? xyz : mol);
        c.setSelectedFile(new File(name + "-3d"));
        if (c.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;
        File f = c.getSelectedFile();
        String e = FileIO.extension(f);
        if (!e.equals("mol") && !e.equals("xyz")) f = new File(f.getPath() + "." + (e = c.getFileFilter() == xyz ? "xyz" : "mol"));
        if (f.exists() && JOptionPane.showConfirmDialog(parent, f.getName() + " already exists. Replace it?", "MolBoard", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return;
        Settings.PREFS.put("format3d", e);
        try {
            FileIO.write(f.toPath(), (e.equals("xyz") ? xyz(m, name) : molfile(m)).getBytes(StandardCharsets.UTF_8));
        } catch (Exception x) {
            Dialogs.error(parent, new Exception("Cannot save: " + x.getMessage()));
        }
    }

    // ---- window --------------------------------------------------------------------------------

    Viewer3D() {
        super("MolBoard 3D");
        setDefaultCloseOperation(HIDE_ON_CLOSE);
        try {
            style.setSelectedItem(Scene3D.Style.valueOf(Settings.PREFS.get("style3d", "BALLS")));
        } catch (IllegalArgumentException e) {
            // an older or damaged setting
        }
        white.setSelected(Settings.PREFS.getBoolean("white3d", false));
        style.addActionListener(e -> {
            Settings.PREFS.put("style3d", ((Scene3D.Style) style.getSelectedItem()).name());
            apply();
        });
        white.addActionListener(e -> {
            Settings.PREFS.putBoolean("white3d", white.isSelected());
            apply();
        });
        white.setToolTipText("White background");
        hydrogens.addActionListener(e -> apply());
        labels.addActionListener(e -> view.repaint());
        spin.addActionListener(e -> run());
        JToolBar b = new JToolBar();
        b.setFloatable(false);
        style.setMaximumSize(style.getPreferredSize());
        for (JComponent c : new JComponent[]{style, hydrogens, labels, white, spin}) {
            // The keys belong to the picture, not to the last clicked control.
            c.setFocusable(false);
            b.add(c);
            b.add(Box.createHorizontalStrut(6));
        }
        b.add(Box.createHorizontalGlue());
        b.add(button("Reset", "Back to the first view (Home)", this::reset));
        b.add(button("Copy", "Copy the picture (Ctrl+C)", this::copy));
        b.add(button("Save Picture…", "Save as PNG", this::savePicture));
        b.add(button("Save Structure…", "Save the coordinates as MOL or XYZ (Ctrl+S)", () -> save(this, scene.molecule, name)));
        status.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        add(b, BorderLayout.NORTH);
        add(view, BorderLayout.CENTER);
        add(status, BorderLayout.SOUTH);
        key("HOME", this::reset);
        key("ctrl C", this::copy);
        key("ctrl S", () -> save(this, scene.molecule, name));
        key("ESCAPE", () -> setVisible(false));
        key("LEFT", () -> turn(0, -0.12));
        key("RIGHT", () -> turn(0, 0.12));
        key("UP", () -> turn(-0.12, 0));
        key("DOWN", () -> turn(0.12, 0));
        key("PLUS", () -> zoom(1.15));
        key("ADD", () -> zoom(1.15));
        key("EQUALS", () -> zoom(1.15));
        key("MINUS", () -> zoom(1 / 1.15));
        key("SUBTRACT", () -> zoom(1 / 1.15));
        addComponentListener(new ComponentAdapter() {
            @Override
            public void componentHidden(ComponentEvent e) {
                timer.stop();
            }
        });
        setSize(820, 680);
    }

    private static JButton button(String text, String tip, Runnable r) {
        JButton b = new JButton(text);
        b.setToolTipText(tip);
        b.setFocusable(false);
        b.addActionListener(e -> r.run());
        return b;
    }

    private void key(String stroke, Runnable r) {
        view.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), stroke);
        view.getActionMap().put(stroke, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        });
    }

    /** Shows a molecule, in the same window when it is open. */
    void show(IAtomContainer m, String name, Component near) {
        scene = new Scene3D(m);
        this.name = name;
        setTitle(name + " – MolBoard 3D");
        picked.clear();
        apply();
        if (!isVisible()) {
            if (!isLocationByPlatform() && getX() == 0 && getY() == 0) setLocationRelativeTo(near);
            setVisible(true);
        }
        setState(NORMAL);
        toFront();
        run();
    }

    Scene3D scene() {
        return scene;
    }

    private void run() {
        if (spin.isSelected() && isVisible()) timer.start();
        else timer.stop();
        view.repaint();
    }

    private void apply() {
        if (scene == null) return;
        scene.style = (Scene3D.Style) style.getSelectedItem();
        scene.hydrogens = hydrogens.isSelected();
        scene.background = white.isSelected() ? Color.WHITE : Color.BLACK;
        picked.removeIf(i -> !scene.visible(i));
        measure();
        view.repaint();
    }

    private void reset() {
        scene.reset();
        view.repaint();
    }

    private void turn(double x, double y) {
        scene.rotate(x, y, 0);
        view.repaint();
    }

    private void zoom(double f) {
        scene.zoom = Math.max(0.2, Math.min(12, scene.zoom * f));
        view.repaint();
    }

    private BufferedImage picture() {
        double k = Math.max(1, 1600.0 / Math.max(view.getWidth(), view.getHeight()));
        int w = (int) (view.getWidth() * k), h = (int) (view.getHeight() * k);
        BufferedImage im = scene.draw(w, h, true);
        Graphics2D g = im.createGraphics();
        view.marks(g, w, h, k);
        g.dispose();
        view.repaint();
        return im;
    }

    private void copy() {
        BufferedImage im = picture();
        getToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.Transferable() {
            @Override
            public java.awt.datatransfer.DataFlavor[] getTransferDataFlavors() {
                return new java.awt.datatransfer.DataFlavor[]{java.awt.datatransfer.DataFlavor.imageFlavor};
            }

            @Override
            public boolean isDataFlavorSupported(java.awt.datatransfer.DataFlavor f) {
                return f.equals(java.awt.datatransfer.DataFlavor.imageFlavor);
            }

            @Override
            public Object getTransferData(java.awt.datatransfer.DataFlavor f) {
                return im;
            }
        }, null);
        status.setText("The picture is in the clipboard.");
    }

    private void savePicture() {
        JFileChooser c = new JFileChooser(Settings.PREFS.get("dir", System.getProperty("user.home")));
        c.setSelectedFile(new File(name + "-3d.png"));
        if (c.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        File f = c.getSelectedFile();
        if (!FileIO.extension(f).equals("png")) f = new File(f.getPath() + ".png");
        if (f.exists() && JOptionPane.showConfirmDialog(this, f.getName() + " already exists. Replace it?", "MolBoard", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION)
            return;
        try {
            var o = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(picture(), "png", o);
            FileIO.write(f.toPath(), o.toByteArray());
        } catch (java.io.IOException e) {
            Dialogs.error(this, new Exception("Cannot save: " + e.getMessage()));
        }
    }

    // ---- measuring -----------------------------------------------------------------------------

    /** Distance of two atoms, angle of three or dihedral angle of four. */
    static String measure(IAtomContainer m, List<Integer> l) {
        StringJoiner names = new StringJoiner("–");
        for (int i : l) names.add(m.getAtom(i).getSymbol() + (i + 1));
        Point3d[] p = l.stream().map(i -> m.getAtom(i).getPoint3d()).toArray(Point3d[]::new);
        return switch (p.length) {
            case 0 -> "";
            case 1 -> names + " (click more atoms to measure)";
            case 2 -> String.format(Locale.ROOT, "%s   distance %.3f Å", names, p[0].distance(p[1]));
            case 3 -> {
                double a = p[1].distance(p[0]), b = p[1].distance(p[2]), c = p[0].distance(p[2]);
                yield String.format(Locale.ROOT, "%s   angle %.1f°", names, Math.toDegrees(Math.acos(Math.max(-1, Math.min(1, (a * a + b * b - c * c) / (2 * a * b))))));
            }
            default -> String.format(Locale.ROOT, "%s   dihedral angle %.1f°", names, Math.toDegrees(Geometry.dihedral(p[0], p[1], p[2], p[3])));
        };
    }

    private void measure() {
        status.setText(picked.isEmpty() ? HELP : measure(scene.molecule, picked));
    }

    /** The drawn picture and the mouse. */
    private final class View extends JComponent {
        private Point last;
        private boolean moved;
        private long took;

        View() {
            MouseAdapter a = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    last = e.getPoint();
                    moved = false;
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (last == null || !moved && last.distance(e.getPoint()) < 4) return;
                    moved = true;
                    double dx = e.getX() - last.x, dy = e.getY() - last.y, s = Math.max(1, Math.min(getWidth(), getHeight()));
                    if (SwingUtilities.isLeftMouseButton(e) && !e.isControlDown() && !e.isShiftDown()) scene.rotate(dy * 3.6 / s, dx * 3.6 / s, 0);
                    else if (e.isShiftDown()) scene.rotate(0, 0, -dx * 3.6 / s);
                    else {
                        scene.panX += dx / s;
                        scene.panY += dy / s;
                    }
                    last = e.getPoint();
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    boolean click = last != null && !moved && SwingUtilities.isLeftMouseButton(e);
                    last = null;
                    moved = false;
                    if (click) {
                        int i = scene.pick((double) e.getX() / getWidth(), (double) e.getY() / getHeight());
                        if (i < 0) picked.clear();
                        else if (!picked.remove((Integer) i)) {
                            if (picked.size() == 4) picked.clear();
                            picked.add(i);
                        }
                        measure();
                    }
                    repaint();
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    if (e.isShiftDown()) return; // two fingers moving sideways
                    zoom(Math.pow(1.12, -e.getPreciseWheelRotation()));
                }
            };
            addMouseListener(a);
            addMouseMotionListener(a);
            addMouseWheelListener(a);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (scene == null) return;
            Graphics2D g = (Graphics2D) g0.create();
            double k = Math.max(1, g.getTransform().getScaleX());
            int w = (int) Math.round(getWidth() * k), h = (int) Math.round(getHeight() * k);
            // While it moves, smoothness matters more than fine edges.
            boolean moving = moved || timer.isRunning(), fine = !moving || took < 25_000_000L;
            long t = System.nanoTime();
            BufferedImage im = scene.draw(w, h, fine);
            t = System.nanoTime() - t;
            took = fine ? t : 4 * t;
            g.drawImage(im, 0, 0, getWidth(), getHeight(), null);
            marks(g, getWidth(), getHeight(), 1);
            g.dispose();
        }

        /** Labels and the measured atoms over the picture. */
        void marks(Graphics2D g, int w, int h, double k) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            Point last = null;
            g.setStroke(new BasicStroke((float) (2 * k)));
            for (int i : picked) {
                double[] p = scene.place(i);
                if (p == null) continue;
                double x = p[0] * w, y = p[1] * h, r = Math.max(6 * k, p[2] * w + 2 * k);
                g.setColor(new Color(0xF2A65A));
                g.draw(new Ellipse2D.Double(x - r, y - r, 2 * r, 2 * r));
                Point q = new Point((int) x, (int) y);
                if (last != null) g.drawLine(last.x, last.y, q.x, q.y);
                last = q;
            }
            if (!labels.isSelected()) return;
            g.setFont(getFont().deriveFont(Font.BOLD, (float) (12 * k)));
            FontMetrics f = g.getFontMetrics();
            for (int i = 0; i < scene.molecule.getAtomCount(); i++) {
                double[] p = scene.place(i);
                if (p == null || !scene.uncovered(i)) continue;
                String s = scene.molecule.getAtom(i).getSymbol() + (i + 1);
                float x = (float) (p[0] * w - f.stringWidth(s) / 2.0), y = (float) (p[1] * h + f.getAscent() / 2.0 - k);
                g.setColor(new Color(0, 0, 0, 170));
                for (int d = 0; d < 4; d++) g.drawString(s, x + (float) k * (d % 2 * 2 - 1), y + (float) k * (d / 2 * 2 - 1));
                g.setColor(Color.WHITE);
                g.drawString(s, x, y);
            }
        }
    }
}
