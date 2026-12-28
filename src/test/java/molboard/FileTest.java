package molboard;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class FileTest {
    static Doc sample() throws Exception {
        Doc d = new Doc();
        Page p = d.page();
        p.append(Chem.fromSmiles("C[C@H](N)C(=O)O"), false);
        p.atoms.get(0).color = Color.RED;
        p.atoms.get(1).number = "α1";
        p.bonds.get(0).side = Bond.SIDE_LEFT;
        for (Fig.Kind k : Fig.Kind.values()) {
            Fig f = new Fig(k, 10, 20, 40, 35, 25, 5);
            f.head = Fig.Head.EQUILIBRIUM;
            f.above = "H2SO4 <&>";
            f.fill = Color.CYAN;
            f.text = "a\nb \"č\" ^{2+}";
            f.angle = 0.5;
            p.figs.add(f);
        }
        d.pages.add(new Page());
        d.pages.get(1).name = "Druhá";
        return d;
    }

    @Test
    void nativeRoundTrip() throws Exception {
        Doc d = sample();
        byte[] x = FileIO.toBytes(d);
        Doc e = FileIO.fromBytes(x);
        assertArrayEquals(x, FileIO.toBytes(e));
        assertEquals("Druhá", e.pages.get(1).name);
        assertEquals("a\nb \"č\" ^{2+}", e.page().figs.get(0).text);
        assertEquals(ChemTest.key(d.page()), ChemTest.key(e.page()));
    }

    @Test
    void doctypeIsRejected() {
        assertThrows(Exception.class, () -> FileIO.fromBytes("<!DOCTYPE a [<!ENTITY x SYSTEM 'file:///etc/passwd'>]><molboard/>".getBytes()));
    }

    @Test
    void safeWriteReplacesAndLeavesNoRubbish(@TempDir Path dir) throws Exception {
        Path f = dir.resolve("a.mbd");
        FileIO.write(f, new byte[]{1});
        FileIO.write(f, FileIO.toBytes(sample()));
        assertEquals(2, FileIO.open(f.toFile()).pages.size());
        try (var s = Files.list(dir)) {
            assertEquals(1, s.count());
        }
    }

    @Test
    void sk2IsRefusedWithAdvice(@TempDir Path dir) throws Exception {
        Path f = Files.write(dir.resolve("a.sk2"), new byte[]{10, 0});
        assertTrue(assertThrows(Exception.class, () -> FileIO.open(f.toFile())).getMessage().contains(".mol"));
    }

    @Test
    void exports() throws Exception {
        Doc d = sample();
        d.page().figs.removeIf(f -> f.kind == Fig.Kind.IMAGE);
        Painter t = new Painter();
        byte[] png = FileIO.png(d.page(), t, 300, true);
        assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png)));
        String svg = new String(FileIO.svg(d.page(), t), "UTF-8");
        assertTrue(svg.contains("viewBox") && svg.contains("<path"));
        try (var pdf = org.apache.pdfbox.Loader.loadPDF(FileIO.pdf(d, p -> t))) {
            assertEquals(2, pdf.getNumberOfPages());
            assertEquals(595.3, pdf.getPage(0).getMediaBox().getWidth(), 0.1);
        }
        assertThrows(java.io.IOException.class, () -> FileIO.svg(new Page(), t));
    }
}
