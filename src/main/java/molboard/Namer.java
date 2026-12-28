package molboard;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Systematic names of drawn structures, made by the separately installed program Orthonym. */
final class Namer {
    /**
     * @param name     the name, or null when none could be made
     * @param verified true when reading the name back gave the same molecule
     * @param reason   why there is no name
     * @param bounds   place of the structure on the page
     */
    record Result(String formula, String name, boolean verified, String reason, Rectangle2D bounds) {}

    private static final String VERSION = "orthonym==1.2.1", READY = "molboard-ready";

    private static Path program(Path install, String name) {
        return install.resolve(Settings.WINDOWS ? "Scripts" : "bin").resolve(name + (Settings.WINDOWS ? ".exe" : ""));
    }

    /** Installation folder of Orthonym, or null when it is not installed. */
    static Path locate() {
        Path own = Settings.dataDir().resolve("orthonym");
        if (Files.exists(own.resolve(READY)) && Files.isExecutable(program(own, "orthonym"))) return own;
        // Older installations are next to the program.
        List<Path> l = new ArrayList<>();
        String home = System.getProperty("molboard.home");
        if (home != null) l.add(Path.of(home));
        try {
            // target/molboard.jar or target/classes
            Path p = Path.of(Namer.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getParent();
            if (p != null && p.getParent() != null) l.add(p.getParent());
        } catch (URISyntaxException | RuntimeException e) {
            // started in an unusual way; the property is still available
        }
        for (Path p : l) if (Files.isExecutable(program(p.resolve(".orthonym"), "orthonym"))) return p.resolve(".orthonym");
        return null;
    }

    /** Python that Orthonym and its libraries support, as the beginning of a command; null if there is none. */
    private static List<String> python() throws InterruptedException {
        List<List<String>> l = new ArrayList<>();
        if (Settings.WINDOWS) for (String v : new String[]{"-3.13", "-3.12", "-3.14", "-3.11", "-3"}) l.add(List.of("py", v));
        for (String n : new String[]{"python3", "python", "python3.13", "python3.12", "python3.14", "python3.11"}) l.add(List.of(n));
        for (List<String> c : l) {
            List<String> cmd = new ArrayList<>(c);
            cmd.addAll(List.of("-c", "import sys; sys.exit(0 if (3, 10) <= sys.version_info[:2] <= (3, 14) and sys.maxsize > 2**32 else 1)"));
            try {
                Process p = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
                if (p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0) return c;
                p.destroyForcibly();
            } catch (IOException e) {
                // not installed
            }
        }
        return null;
    }

    /**
     * Downloads Orthonym from PyPI into a folder of its own, which is all there is to delete to remove it again.
     * Interrupting the thread stops it.
     */
    static void install(java.util.function.Consumer<String> progress) throws IOException, InterruptedException {
        progress.accept("Looking for Python…");
        List<String> python = python();
        if (python == null)
            throw new IOException("Python 3.10 to 3.14 (64-bit) was not found.\n" + (Settings.WINDOWS ? "Install it from python.org or the Microsoft Store and try again."
                    : "Install the package python3 and try again."));
        Path dir = Settings.dataDir().resolve("orthonym").toAbsolutePath();
        Files.createDirectories(dir);
        Files.deleteIfExists(dir.resolve(READY));
        List<String> venv = new ArrayList<>(python);
        venv.addAll(List.of("-m", "venv", "--clear", dir.toString()));
        progress.accept("Preparing the folder…");
        step(venv, dir, progress);
        progress.accept("Downloading Orthonym…");
        step(List.of(program(dir, "python").toString(), "-m", "pip", "install", "--disable-pip-version-check", "--progress-bar", "off", "--only-binary", ":all:", VERSION), dir, progress);
        Files.createDirectories(dir.resolve("jars"));
        progress.accept("Downloading the name checker…");
        step(List.of(program(dir, "orthonym").toString(), "--fetch-jars"), dir, progress);
        Files.writeString(dir.resolve(READY), VERSION);
    }

    private static void step(List<String> cmd, Path install, java.util.function.Consumer<String> progress) throws IOException, InterruptedException {
        ProcessBuilder b = new ProcessBuilder(cmd).redirectErrorStream(true);
        environment(b, install);
        Process p = b.start();
        Deque<String> last = new ArrayDeque<>();
        Thread reader = Thread.ofVirtual().start(() -> {
            try (var in = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                for (String s; (s = in.readLine()) != null; ) {
                    if (s.isBlank()) continue;
                    synchronized (last) {
                        last.add(s.strip());
                        if (last.size() > 6) last.remove();
                    }
                    progress.accept(s.strip());
                }
            } catch (IOException e) {
                // the program was stopped
            }
        });
        try {
            int code = p.waitFor();
            reader.join();
            if (code == 0) return;
            synchronized (last) {
                String s = String.join("\n", last);
                throw new IOException(s.contains("ensurepip") ? "Python has no support for separate environments. Install the package python3-venv and try again."
                        : "The installation failed:\n" + s);
            }
        } catch (InterruptedException e) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
            throw e;
        }
    }

    private static void environment(ProcessBuilder b, Path install) {
        Map<String, String> env = b.environment();
        env.put("ORTHONYM_JAR_DIR", install.resolve("jars").toString());
        env.put("PYTHONIOENCODING", "utf-8");
        env.put("PYTHONUTF8", "1");
        // Orthonym needs Java too: without one in the system it uses the one running this program.
        if (Settings.WINDOWS || Settings.program(Settings.searchPath(), "java") == null) {
            String home = System.getProperty("java.home");
            env.put("JAVA_HOME", home);
            String path = env.keySet().stream().filter(k -> k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
            env.merge(path, Path.of(home, "bin").toString(), (old, own) -> own + java.io.File.pathSeparator + old);
        }
    }

    /** Names every molecule; ions are taken together as one salt. */
    static List<Result> name(Page p, Collection<Atom> which, Path install) throws Exception {
        Set<Atom> wanted = Collections.newSetFromMap(new IdentityHashMap<>());
        wanted.addAll(which);
        List<List<Atom>> parts = new ArrayList<>();
        List<Atom> salt = new ArrayList<>();
        for (List<Atom> c : p.components(which)) {
            c.removeIf(a -> !wanted.contains(a));
            if (c.stream().mapToInt(Elements::charge).sum() == 0) parts.add(c);
            else salt.addAll(c);
        }
        if (!salt.isEmpty()) parts.add(salt);
        List<String> smiles = new ArrayList<>(), formulas = new ArrayList<>();
        for (List<Atom> c : parts) {
            var m = Chem.toCdk(Chem.isolate(p, c));
            formulas.add(Chem.formulaText(Chem.formula(m)));
            smiles.add(Chem.smiles(m));
        }
        String[][] names = run(smiles, install);
        List<Result> out = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            Page q = new Page();
            q.atoms.addAll(parts.get(i));
            out.add(new Result(formulas.get(i), names[i][0], "opsin".equals(names[i][1]), names[i][2], q.bounds(false)));
        }
        return out;
    }

    /** For each SMILES: name or null, kind of verification, reason of failure. */
    private static String[][] run(List<String> smiles, Path install) throws IOException, InterruptedException {
        Path in = Files.createTempFile("molboard", ".smi"), out = Files.createTempFile("molboard", ".txt"), err = Files.createTempFile("molboard", ".log");
        try {
            Files.write(in, smiles);
            ProcessBuilder b = new ProcessBuilder(program(install, "orthonym").toString(), "--batch", in.toString(), "--provenance", "--time-limit", "60")
                    .redirectOutput(out.toFile()).redirectError(err.toFile());
            environment(b, install);
            Process p = b.start();
            if (!p.waitFor(60 + 60L * smiles.size(), TimeUnit.SECONDS)) {
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                throw new IOException("Naming took too long");
            }
            List<String> rows = Files.readAllLines(out, StandardCharsets.UTF_8).stream().filter(s -> s.contains("{\"")).toList();
            // Messages of the system may come in another encoding.
            List<String> log = new String(Files.readAllBytes(err), StandardCharsets.UTF_8).lines().toList();
            if (rows.size() != smiles.size())
                throw new IOException("Orthonym failed: " + (log.isEmpty() ? "no answer" : log.get(log.size() - 1)));
            String[][] r = new String[rows.size()][];
            for (int i = 0; i < r.length; i++) {
                String n = field(rows.get(i), "name"), why = null;
                if (n == null || n.isBlank()) {
                    n = null;
                    why = "no name could be verified";
                    for (String s : log) if (s.startsWith(smiles.get(i) + "\t")) why = s.substring(s.indexOf('\t') + 1).replaceFirst("^[A-Z_]+: ", "");
                }
                r[i] = new String[]{n, field(rows.get(i), "verified"), why};
            }
            return r;
        } finally {
            for (Path f : new Path[]{in, out, err}) Files.deleteIfExists(f);
        }
    }

    /** String field of a flat JSON object, null when missing or not a string. */
    static String field(String json, String key) {
        Matcher m = Pattern.compile("\"" + Pattern.quote(key) + "\": ?\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) return null;
        String s = m.group(1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c != '\\') {
                b.append(c);
                continue;
            }
            c = s.charAt(++i);
            switch (c) {
                case 'u' -> {
                    b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16));
                    i += 4;
                }
                case 'n' -> b.append('\n');
                case 't' -> b.append('\t');
                default -> b.append(c);
            }
        }
        return b.toString();
    }

    /** Breaks a long name after hyphens, commas or brackets. */
    static String wrap(String s, int width) {
        StringBuilder b = new StringBuilder();
        while (s.length() > width) {
            int cut = -1;
            for (int i = width - 1; i > width / 3; i--)
                if ("-)], ".indexOf(s.charAt(i)) >= 0 && "-)],".indexOf(s.charAt(i + 1)) < 0) {
                    cut = i + 1;
                    break;
                }
            if (cut < 0) cut = width;
            b.append(s, 0, cut).append('\n');
            s = s.substring(cut);
        }
        return b.append(s).toString();
    }
}
