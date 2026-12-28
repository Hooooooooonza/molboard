package molboard;

import org.openscience.cdk.interfaces.IAtom;
import org.openscience.cdk.interfaces.IAtomContainer;
import org.openscience.cdk.io.MDLV2000Reader;
import org.openscience.cdk.io.MDLV2000Writer;
import org.openscience.cdk.silent.SilentChemObjectBuilder;

import javax.vecmath.Point3d;
import java.io.*;
import java.net.StandardProtocolFamily;
import java.net.UnixDomainSocketAddress;
import java.nio.ByteBuffer;
import java.nio.channels.SocketChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * 3D view of the drawing in a stripped-down Avogadro 2 window. Avogadro runs with a configuration of its own,
 * so the user's regular installation is not affected, and receives molecules over its local socket.
 */
final class Viewer3D {
    enum Style {
        BALLS("Ball and Stick", "BallStick"), STICKS("Sticks", "Licorice"), SPACE("Space Filling", "VanDerWaals"), WIRES("Wireframe", "Wireframe");

        final String title, key;

        Style(String title, String key) {
            this.title = title;
            this.key = key;
        }
    }

    /** Hides everything except the 3D scene. */
    private static final String QSS = """
            QMenuBar, QToolBar, QStatusBar, QMainWindow > QTabBar, QDockWidget, QDockWidget > *,
            Avogadro--QtGui--ContainerWidget QPushButton, Avogadro--QtGui--ContainerWidget QToolButton, Avogadro--QtGui--ContainerWidget QLabel {
              min-width: 0px; max-width: 0px; min-height: 0px; max-height: 0px; border: 0; padding: 0; margin: 0; }
            QMainWindow { background: black; }
            QMainWindow::separator { width: 0px; height: 0px; background: black; }
            """;

    private Process process;
    private Path socket;
    private Style running;

    /** The Avogadro executable: the configured one, or the first found in the usual places; null if there is none. */
    static Path locate() {
        String set = Settings.PREFS.get("avogadro", "");
        if (!set.isEmpty() && Files.isRegularFile(Path.of(set)) && Files.isExecutable(Path.of(set))) return Path.of(set);
        List<String> dirs = Settings.searchPath();
        if (Settings.WINDOWS) for (String v : new String[]{"ProgramW6432", "ProgramFiles"}) dirs.add(System.getenv().getOrDefault(v, "C:\\Program Files") + "\\Avogadro2\\bin");
        else dirs.add(System.getProperty("user.home") + "/.local/bin");
        return Settings.program(dirs, "avogadro2", "avogadro");
    }

    // ---- geometry ------------------------------------------------------------------------------

    /** Molfile with 3D coordinates and explicit hydrogens; separate molecules are placed side by side. */
    static String molfile3d(Page p, Collection<Atom> which, Path avogadro) throws Exception {
        IAtomContainer all = SilentChemObjectBuilder.getInstance().newAtomContainer();
        Set<Atom> wanted = Collections.newSetFromMap(new IdentityHashMap<>());
        wanted.addAll(which);
        double right = 0;
        try (Babel babel = Babel.open(avogadro)) {
            for (List<Atom> comp : p.components(which)) {
                comp.removeIf(a -> !wanted.contains(a));
                IAtomContainer m = embed(Chem.toCdk(Chem.isolate(p, comp)), babel);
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
        }
        StringWriter w = new StringWriter();
        try (MDLV2000Writer out = new MDLV2000Writer(w)) {
            out.write(all);
        }
        return w.toString();
    }

    private static IAtomContainer embed(IAtomContainer m, Babel babel) throws Exception {
        String problem = "Open Babel is not available";
        if (babel != null) {
            try {
                String s = babel.run(Chem.molfile(m), "-imol", "-omol", "-h", "--gen3d");
                try (MDLV2000Reader r = new MDLV2000Reader(new StringReader(s))) {
                    IAtomContainer c = r.read(SilentChemObjectBuilder.getInstance().newAtomContainer());
                    if (c.getAtomCount() == 1 || spatial(c)) return c;
                    problem = "Open Babel found no geometry";
                }
            } catch (IOException | org.openscience.cdk.exception.CDKException e) {
                problem = e.getMessage();
            }
        }
        // CDK's own model builder covers the common organic structures.
        try {
            IAtomContainer c = m.clone();
            org.openscience.cdk.tools.manipulator.AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(c);
            org.openscience.cdk.tools.manipulator.AtomContainerManipulator.convertImplicitToExplicitHydrogens(c);
            c = org.openscience.cdk.modeling.builder3d.ModelBuilder3D.getInstance(SilentChemObjectBuilder.getInstance())
                    .generate3DCoordinates(c, false);
            if (c.getAtomCount() == 1 || spatial(c)) return c;
        } catch (Exception | LinkageError e) {
            // report the first problem below
        }
        throw new IOException("No 3D geometry could be calculated for this structure (" + problem + ")");
    }

    private static boolean spatial(IAtomContainer c) {
        Set<String> seen = new HashSet<>();
        for (IAtom a : c.atoms()) {
            Point3d q = a.getPoint3d();
            if (q == null || Double.isNaN(q.x + q.y + q.z) || !seen.add(Math.round(q.x * 100) + " " + Math.round(q.y * 100) + " " + Math.round(q.z * 100))) return false;
        }
        return c.getAtomCount() > 0;
    }

    /** Open Babel, either the copy that comes with Avogadro or the one installed in the system. */
    private static final class Babel implements Closeable {
        private final String program;
        private final Map<String, String> env = new HashMap<>();
        private Process mount;

        private Babel(String program) {
            this.program = program;
        }

        static Babel open(Path avogadro) throws IOException {
            if (avogadro != null && isAppImage(avogadro)) {
                Process m = new ProcessBuilder(avogadro.toString(), "--appimage-mount").redirectError(ProcessBuilder.Redirect.DISCARD).start();
                String dir = new BufferedReader(new InputStreamReader(m.getInputStream(), StandardCharsets.UTF_8)).readLine();
                if (dir != null && Files.isExecutable(Path.of(dir, "usr/bin/obabel"))) {
                    Babel b = new Babel(dir + "/usr/bin/obabel");
                    b.mount = m;
                    b.env.put("LD_LIBRARY_PATH", dir + "/usr/lib");
                    b.env.put("BABEL_LIBDIR", dir + "/usr/lib/openbabel");
                    try (DirectoryStream<Path> s = Files.newDirectoryStream(Path.of(dir, "usr/share/openbabel"))) {
                        for (Path p : s) b.env.put("BABEL_DATADIR", p.toString());
                    }
                    return b;
                }
                m.destroy();
            }
            List<String> dirs = Settings.searchPath();
            if (Settings.WINDOWS && avogadro != null && avogadro.getParent() != null) dirs.add(0, avogadro.getParent().toString());
            Path p = Settings.program(dirs, "obabel");
            if (p == null) return null;
            Babel b = new Babel(p.toString());
            if (Settings.WINDOWS && Files.isDirectory(p.resolveSibling("data"))) b.env.put("BABEL_DATADIR", p.resolveSibling("data").toString());
            return b;
        }

        private static boolean isAppImage(Path p) throws IOException {
            try (InputStream in = Files.newInputStream(p)) {
                byte[] h = in.readNBytes(11);
                return h.length == 11 && h[0] == 0x7F && h[8] == 'A' && h[9] == 'I' && h[10] == 2;
            }
        }

        String run(String input, String... args) throws IOException, InterruptedException {
            List<String> cmd = new ArrayList<>(List.of(program));
            cmd.addAll(List.of(args));
            Path in = Files.createTempFile("molboard", ".mol"), out = Files.createTempFile("molboard", ".mol");
            try {
                Files.writeString(in, input);
                ProcessBuilder pb = new ProcessBuilder(cmd).redirectInput(in.toFile()).redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
                pb.environment().putAll(env);
                Process p = pb.start();
                if (!p.waitFor(60, TimeUnit.SECONDS)) {
                    p.destroyForcibly();
                    throw new IOException("the calculation took too long");
                }
                return Files.readString(out).replace("\r", "");
            } finally {
                Files.deleteIfExists(in);
                Files.deleteIfExists(out);
            }
        }

        @Override
        public void close() {
            if (mount != null) mount.destroy();
        }
    }

    // ---- window --------------------------------------------------------------------------------

    /** Shows the molecule, starting the viewer when necessary. Blocks; call from a background thread. */
    synchronized void show(String molfile, Style style, Path avogadro) throws Exception {
        if (process != null && process.isAlive() && running != style) stop();
        if (process == null || !process.isAlive()) start(style, avogadro);
        String r = request("loadMolecule", "\"format\":\"mol\",\"content\":" + quote(molfile));
        if (!r.contains("\"result\"")) throw new IOException("Avogadro refused the molecule");
        if (Settings.WINDOWS) {
            // There the style cannot come from a private configuration.
            StringJoiner j = new StringJoiner(",");
            for (Style s : Style.values()) j.add(quote(s.key) + ":" + (s == style));
            request("setRenderTypes", j.toString());
        }
    }

    private void start(Style style, Path avogadro) throws Exception {
        Path dir = Files.createDirectories(Settings.dataDir().resolve("viewer").toAbsolutePath());
        // Private directory: the socket must not clash with an Avogadro the user has open.
        Path tmp = Files.createTempDirectory("molboard");
        tmp.toFile().deleteOnExit();
        Path conf = Files.createDirectories(dir.resolve("config/OpenChemistry")).resolve("Avogadro.conf");
        StringBuilder c = new StringBuilder("[General]\ncurrentVersion=2.0.0\nlayerDock=false\nmoleculeDock=false\nsceneDock=false\ntoolDock=false\nviewDock=false\n\n"
                + "[MainWindow]\nfirstRun=false\nLabel=false\nperspective=true\nsize=@Size(760 600)\n");
        for (Style s : Style.values()) c.append(s.key).append('=').append(s == style).append('\n');
        Files.writeString(conf, c);
        Path qss = dir.resolve("viewer.qss");
        Files.writeString(qss, QSS);
        List<String> cmd = new ArrayList<>(List.of(avogadro.toString(), "-stylesheet", qss.toString(), "-qwindowtitle", "MolBoard 3D"));
        // Windows has no separate folder for the socket, so it gets a name of its own (Avogadro 2.1 and newer).
        String name = "molboard-" + ProcessHandle.current().pid() + "-" + Long.toString(System.nanoTime(), 36);
        if (Settings.WINDOWS) cmd.addAll(List.of("--rpc-name", name, "--skip-autosave"));
        ProcessBuilder pb = new ProcessBuilder(cmd);
        pb.environment().put("XDG_CONFIG_HOME", dir.resolve("config").toString());
        pb.environment().put("XDG_DATA_HOME", Files.createDirectories(dir.resolve("data")).toString());
        pb.environment().put("TMPDIR", tmp.toString());
        pb.redirectErrorStream(true).redirectOutput(dir.resolve("viewer.log").toFile());
        process = pb.start();
        running = style;
        socket = Settings.WINDOWS ? Path.of("\\\\.\\pipe\\" + name) : tmp.resolve("avogadro");
        for (int i = 0; i < (Settings.WINDOWS ? 600 : 200); i++) {
            if (!process.isAlive()) throw new IOException(Settings.WINDOWS ? "Avogadro ended unexpectedly. The 3D view needs version 2.1 or newer and a graphics driver with OpenGL 4."
                    : "Avogadro ended unexpectedly. Details are in " + dir.resolve("viewer.log"));
            if (Settings.WINDOWS || Files.exists(socket)) {
                try {
                    // The answer comes only once the window is ready.
                    if (request("internalPing", "").contains("pong")) return;
                } catch (IOException e) {
                    // not listening yet
                }
            }
            Thread.sleep(100);
        }
        stop();
        throw new IOException("Avogadro did not respond");
    }

    /** One JSON-RPC call; messages are prefixed with their length. */
    private String request(String method, String params) throws IOException {
        byte[] d = ("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"" + method + "\",\"params\":{" + params + "}}").getBytes(StandardCharsets.UTF_8);
        if (Settings.WINDOWS) return overPipe(d);
        try (SocketChannel ch = SocketChannel.open(StandardProtocolFamily.UNIX)) {
            ch.connect(UnixDomainSocketAddress.of(socket));
            ByteBuffer b = ByteBuffer.allocate(d.length + 4).putInt(d.length).put(d).flip();
            while (b.hasRemaining()) ch.write(b);
            // Closing the channel ends the read if the program hangs.
            Thread guard = Thread.ofVirtual().start(() -> {
                try {
                    Thread.sleep(20_000);
                    ch.close();
                } catch (InterruptedException | IOException e) {
                    // answered in time
                }
            });
            try {
                ByteBuffer n = ByteBuffer.allocate(4);
                fill(ch, n);
                ByteBuffer r = ByteBuffer.allocate(Math.max(0, Math.min(1 << 20, n.flip().getInt())));
                fill(ch, r);
                return new String(r.array(), StandardCharsets.UTF_8);
            } finally {
                guard.interrupt();
            }
        }
    }

    /** The same call over a named pipe, which is what Avogadro listens on in Windows. */
    private String overPipe(byte[] d) throws IOException {
        RandomAccessFile pipe = null;
        for (int i = 0; pipe == null; i++)
            try {
                pipe = new RandomAccessFile(socket.toString(), "rw");
            } catch (FileNotFoundException e) {
                // Right after a call the pipe may still be busy.
                if (i == 10) throw e;
                try {
                    Thread.sleep(50);
                } catch (InterruptedException x) {
                    throw new InterruptedIOException();
                }
            }
        Process p = process;
        // A blocked read cannot be interrupted here, it ends together with the other side.
        Thread guard = Thread.ofPlatform().daemon().start(() -> {
            try {
                Thread.sleep(20_000);
                p.destroyForcibly();
            } catch (InterruptedException e) {
                // answered in time
            }
        });
        try (RandomAccessFile f = pipe) {
            f.write(ByteBuffer.allocate(d.length + 4).putInt(d.length).put(d).array());
            byte[] r = new byte[Math.max(0, Math.min(1 << 20, f.readInt()))];
            f.readFully(r);
            return new String(r, StandardCharsets.UTF_8);
        } finally {
            guard.interrupt();
        }
    }

    private static void fill(SocketChannel ch, ByteBuffer b) throws IOException {
        while (b.hasRemaining()) if (ch.read(b) < 0) throw new EOFException("Avogadro closed the connection");
    }

    static String quote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format("\\u%04x", (int) c));
            else b.append(c);
        }
        return b.append('"').toString();
    }

    boolean alive() {
        return process != null && process.isAlive();
    }

    void stop() {
        if (process == null) return;
        process.destroy();
        try {
            if (!process.waitFor(3, TimeUnit.SECONDS)) process.destroyForcibly();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        process = null;
    }
}
