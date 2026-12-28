package molboard;

import java.awt.*;
import java.awt.datatransfer.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;

/** Clipboard contents: editable copy for MolBoard plus SVG and bitmap for other programs. */
final class Clip implements Transferable {
    static final DataFlavor NATIVE = flavor("application/x-molboard;class=java.io.InputStream");
    static final DataFlavor SVG = flavor("image/svg+xml;class=java.io.InputStream");

    private final byte[] xml, svg;
    private final BufferedImage image;

    static {
        if (SystemFlavorMap.getDefaultFlavorMap() instanceof SystemFlavorMap m) {
            m.addUnencodedNativeForFlavor(SVG, "image/svg+xml");
            m.addFlavorForUnencodedNative("image/svg+xml", SVG);
        }
    }

    private static DataFlavor flavor(String mime) {
        try {
            return new DataFlavor(mime);
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException(e);
        }
    }

    Clip(Page selection, Painter painter) throws Exception {
        selection.selectAll(false);
        xml = FileIO.toBytes(List.of(selection), 210, 297, 12.7);
        svg = FileIO.svg(selection, painter);
        image = FileIO.image(selection, painter, 300, false);
    }

    @Override
    public DataFlavor[] getTransferDataFlavors() {
        return new DataFlavor[]{NATIVE, SVG, DataFlavor.imageFlavor};
    }

    @Override
    public boolean isDataFlavorSupported(DataFlavor f) {
        return f.equals(NATIVE) || f.equals(SVG) || f.equals(DataFlavor.imageFlavor);
    }

    @Override
    public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
        if (f.equals(NATIVE)) return new ByteArrayInputStream(xml);
        if (f.equals(SVG)) return new ByteArrayInputStream(svg);
        if (f.equals(DataFlavor.imageFlavor)) return image;
        throw new UnsupportedFlavorException(f);
    }

    /** Clipboard contents as a page: our own objects, a structure in text form, or a picture. Null if unusable. */
    static Page paste(Transferable t) throws Exception {
        if (t.isDataFlavorSupported(NATIVE))
            try (var in = (java.io.InputStream) t.getTransferData(NATIVE)) {
                return FileIO.fromBytes(in.readAllBytes()).pages.get(0);
            }
        if (t.isDataFlavorSupported(DataFlavor.stringFlavor)) {
            String s = (String) t.getTransferData(DataFlavor.stringFlavor);
            try {
                return FileIO.parseText(s);
            } catch (Exception e) {
                if (s.isBlank()) return null;
                Page p = new Page();
                Fig f = new Fig(Fig.Kind.TEXT, 0, 0, 1, 1);
                f.copyStyle(Fig.base, f.styleNames());
                Rich r = TextClip.read(t, Rich.Mark.of(f), false);
                int a = 0, b = r.text.length();
                while (a < b && Character.isWhitespace(r.text.charAt(a))) a++;
                while (b > a && Character.isWhitespace(r.text.charAt(b - 1))) b--;
                r.part(a, b).into(f);
                Painter.fitText(f);
                p.figs.add(f);
                return p;
            }
        }
        if (t.isDataFlavorSupported(DataFlavor.imageFlavor)) return picture((Image) t.getTransferData(DataFlavor.imageFlavor), 96);
        return null;
    }

    static Page picture(Image im, double dpi) throws java.io.IOException {
        BufferedImage b = new BufferedImage(im.getWidth(null), im.getHeight(null), BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = b.createGraphics();
        g.drawImage(im, 0, 0, null);
        g.dispose();
        double k = 25.4 / dpi, w = b.getWidth() * k, h = b.getHeight() * k, s = Math.min(1, Math.min(170 / w, 250 / h));
        Fig f = new Fig(Fig.Kind.IMAGE, 0, 0, w * s, h * s);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(b, "png", o);
        f.image = o.toByteArray();
        Page p = new Page();
        p.figs.add(f);
        return p;
    }
}
