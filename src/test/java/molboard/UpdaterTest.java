package molboard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.*;

class UpdaterTest {
    @Test
    void versionsAreComparedAsNumbers() {
        assertTrue(Updater.compare("1.10.0", "1.9.3") > 0);
        assertTrue(Updater.compare("1.1", "1.1.0") == 0);
        assertTrue(Updater.compare("1.1.0", "2") < 0);
    }

    @Test
    void readsTheAnswerOfGitHub() {
        String sha = "ab".repeat(32), other = "cd".repeat(32);
        String json = "{\"tag_name\": \"v1.2.0\", \"name\": \"MolBoard\", \"assets\": [{\"name\": \"a.zip\", \"digest\": \"sha256:" + other + "\", \"browser_download_url\": \"x\"},"
                + "{\"name\": \"molboard.jar\", \"size\": 5, \"digest\": \"sha256:" + sha + "\", \"browser_download_url\": \"y\"}]}";
        assertEquals(new Updater.Release("1.2.0", sha), Updater.parse(json));
        // Without its own checksum the file is not used, whatever the others have.
        assertNull(Updater.parse(json.replace("\"digest\": \"sha256:" + sha + "\", ", "")));
        assertNull(Updater.parse(json.replace("v1.2.0", "v1/../x")));
        assertNull(Updater.parse("{}"));
    }

    @Test
    void takesTheNewestAndCleansUp(@TempDir Path d) throws Exception {
        for (String s : new String[]{"molboard-1.0.0.jar", "molboard-1.9.0.jar", "molboard-1.10.0.jar", "molboard-3.0.0.jar.bad", "download1.part"}) Files.createFile(d.resolve(s));
        assertEquals(d.resolve("molboard-1.10.0.jar"), Updater.newest(d, "1.1.0"));
        assertFalse(Files.exists(d.resolve("molboard-1.9.0.jar")));
        assertNull(Updater.newest(d, "1.10.0"));
        assertNull(Updater.newest(d.resolve("none"), "1.0"));
    }

    @Test
    void damagedFilesAreNotStarted(@TempDir Path d) throws Exception {
        Path junk = Files.writeString(d.resolve("molboard-9.0.0.jar"), "junk"), good = d.resolve("molboard-8.0.0.jar");
        assertFalse(Updater.readable(junk));
        var m = new java.util.jar.Manifest();
        m.getMainAttributes().putValue("Manifest-Version", "1.0");
        try (var o = new java.util.jar.JarOutputStream(Files.newOutputStream(good), m)) {
            o.putNextEntry(new java.util.zip.ZipEntry("molboard/Main.class"));
        }
        assertTrue(Updater.readable(good));
    }
}
