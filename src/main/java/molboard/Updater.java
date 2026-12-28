package molboard;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.*;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Keeps the program up to date. A new jar is downloaded next to the user's data and the installed program starts it instead of itself.
 * The installed files are never touched: on Windows they are locked while the program runs, and they may not be writable at all.
 */
final class Updater {
    private static final String REPO = "Hooooooooonza/molboard";
    /** Another server for trying this out. */
    private static final String API = System.getProperty("molboard.update.api", "https://api.github.com/repos/" + REPO + "/releases/latest"),
            FILES = System.getProperty("molboard.update.files", "https://github.com/" + REPO + "/releases/download/");
    private static final Pattern NUMBER = Pattern.compile("\\d{1,6}(\\.\\d{1,6}){0,3}"), JAR = Pattern.compile("molboard-(" + NUMBER.pattern() + ")\\.jar");

    /** Version of the running program; null when it runs from a development folder. */
    static final String VERSION = Updater.class.getPackage().getImplementationVersion();

    record Release(String version, String sha256) {}

    static int compare(String a, String b) {
        String[] x = a.split("\\."), y = b.split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int d = Integer.compare(i < x.length ? Integer.parseInt(x[i]) : 0, i < y.length ? Integer.parseInt(y[i]) : 0);
            if (d != 0) return d;
        }
        return 0;
    }

    static Path dir() {
        return Settings.dataDir().resolve("updates");
    }

    // ---- downloading ---------------------------------------------------------------------------

    /** Version and checksum of the jar from the answer of GitHub; null when there is no usable one. */
    static Release parse(String json) {
        Matcher tag = Pattern.compile("\"tag_name\"\\s*:\\s*\"v?(" + NUMBER.pattern() + ")\"").matcher(json);
        Matcher jar = Pattern.compile("\"name\"\\s*:\\s*\"molboard\\.jar\"(?:(?!\"browser_download_url\").)*?\"digest\"\\s*:\\s*\"sha256:([0-9a-f]{64})\"", Pattern.DOTALL).matcher(json);
        return tag.find() && jar.find() ? new Release(tag.group(1), jar.group(1)) : null;
    }

    /** Looks for a newer version and downloads it. Returns the version that will start next time, or null when this one is the newest. */
    static String update() throws IOException, InterruptedException {
        if (VERSION == null) return null;
        try (HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).build()) {
            HttpResponse<String> a = c.send(request(API, 20), HttpResponse.BodyHandlers.ofString());
            if (a.statusCode() != 200) throw new IOException("GitHub answered " + a.statusCode());
            Release r = parse(a.body());
            if (r == null || compare(r.version, VERSION) <= 0) return null;
            Path jar = dir().resolve("molboard-" + r.version + ".jar");
            if (Files.exists(Path.of(jar + ".bad"))) return null;
            if (!Files.exists(jar)) download(c, r, jar);
            return r.version;
        }
    }

    private static HttpRequest request(String url, int seconds) {
        return HttpRequest.newBuilder(URI.create(url)).header("User-Agent", "MolBoard").timeout(Duration.ofSeconds(seconds)).build();
    }

    private static void download(HttpClient c, Release r, Path jar) throws IOException, InterruptedException {
        Files.createDirectories(jar.getParent());
        Path part = Files.createTempFile(jar.getParent(), "download", ".part");
        try {
            HttpResponse<InputStream> a = c.send(request(FILES + "v" + r.version + "/molboard.jar", 60), HttpResponse.BodyHandlers.ofInputStream());
            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(a.body(), sha)) {
                if (a.statusCode() != 200) throw new IOException("GitHub answered " + a.statusCode());
                Files.copy(in, part, StandardCopyOption.REPLACE_EXISTING);
            }
            if (!HexFormat.of().formatHex(sha.digest()).equals(r.sha256)) throw new IOException("The downloaded file is damaged");
            Files.move(part, jar, StandardCopyOption.ATOMIC_MOVE);
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    // ---- starting ------------------------------------------------------------------------------

    /** The newest downloaded jar that is newer than the given version, or null. Older ones are deleted. */
    static Path newest(Path dir, String than) {
        Map<Path, String> found = new HashMap<>();
        if (!Files.isDirectory(dir)) return null;
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
            for (Path p : s) {
                Matcher m = JAR.matcher(p.getFileName().toString());
                if (m.matches()) found.put(p, m.group(1));
            }
        } catch (IOException e) {
            return null;
        }
        Path best = found.keySet().stream().filter(p -> compare(found.get(p), than) > 0).max((a, b) -> compare(found.get(a), found.get(b))).orElse(null);
        for (Path p : found.keySet())
            if (!p.equals(best))
                try {
                    Files.delete(p);
                } catch (IOException e) {
                    // still in use by another window
                }
        return best;
    }

    /** Starts the downloaded version instead of this one. False when there is none or it does not work, then this one has to do. */
    static boolean handOver(String[] args) {
        if (VERSION == null || System.getProperty("molboard.base") != null) return false;
        Path jar = newest(dir(), VERSION);
        if (jar == null) return false;
        try {
            // Java for Windows would show an error window and wait.
            if (!readable(jar)) {
                Files.move(jar, Path.of(jar + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                return false;
            }
            Path mark = Files.createTempFile(dir(), "start", ".wait");
            try {
                List<String> cmd = command(jar);
                cmd.addAll(cmd.size() - 2, List.of("-Dmolboard.base=" + own(), "-Dmolboard.started=" + mark));
                cmd.addAll(List.of(args));
                Process p = new ProcessBuilder(cmd).inheritIO().start();
                // The new version deletes the mark as soon as its window is open.
                for (int i = 0; i < 6000; i++) {
                    if (!Files.exists(mark)) return true;
                    if (p.waitFor(100, TimeUnit.MILLISECONDS)) {
                        if (!Files.exists(mark)) return true;
                        Files.move(jar, Path.of(jar + ".bad"), StandardCopyOption.REPLACE_EXISTING);
                        return false;
                    }
                }
                return true;
            } finally {
                Files.deleteIfExists(mark);
            }
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            return true;
        }
    }

    /** Whether the file is a complete program. */
    static boolean readable(Path jar) {
        try (java.util.jar.JarFile f = new java.util.jar.JarFile(jar.toFile())) {
            return f.getManifest() != null && f.getEntry("molboard/Main.class") != null;
        } catch (IOException e) {
            return false;
        }
    }

    /** Tells the older version that it need not start itself. */
    static void started() {
        String mark = System.getProperty("molboard.started");
        if (mark != null)
            try {
                Files.deleteIfExists(Path.of(mark));
            } catch (IOException e) {
                // it will notice after a while
            }
    }

    /** Starts the installed program again, which then finds the new version. */
    static void restart() throws IOException {
        new ProcessBuilder(command(Path.of(System.getProperty("molboard.base", own().toString())))).inheritIO().start();
    }

    private static Path own() throws IOException {
        try {
            return Path.of(Updater.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        } catch (java.net.URISyntaxException e) {
            throw new IOException(e);
        }
    }

    /** The same Java with the same options and another jar, which is the last item. */
    private static List<String> command(Path jar) throws IOException {
        Path bin = Path.of(System.getProperty("java.home"), "bin"), java = bin.resolve(Settings.WINDOWS ? "javaw.exe" : "java");
        if (!Files.exists(java)) java = bin.resolve(Settings.WINDOWS ? "java.exe" : "java");
        if (!Files.exists(java)) throw new IOException("Java is missing in " + bin);
        List<String> l = new ArrayList<>(List.of(java.toString()));
        for (String s : ManagementFactory.getRuntimeMXBean().getInputArguments())
            if (!s.startsWith("-Dmolboard.base=") && !s.startsWith("-Dmolboard.started=") && !s.startsWith("-agentlib") && !s.startsWith("-Djpackage.")) l.add(s);
        l.addAll(List.of("-jar", jar.toString()));
        return l;
    }
}
