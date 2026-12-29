package molboard;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.awt.*;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;

/** Reading and writing documents and pictures. */
final class FileIO {
    static final String EXT = "mbd";

    // ---- native format -------------------------------------------------------------------------

    static byte[] toBytes(Doc d) throws Exception {
        return toBytes(d.pages, d.width, d.height, d.margin, d.aromatic, d.stereoLabels);
    }

    static byte[] toBytes(List<Page> pages, double w, double h, double margin) throws Exception {
        return toBytes(pages, w, h, margin, false, false);
    }

    private static byte[] toBytes(List<Page> pages, double w, double h, double margin, boolean aromatic, boolean stereo) throws Exception {
        Document x = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = x.createElement("molboard");
        root.setAttribute("version", "1");
        set(root, "width", w, -1);
        set(root, "height", h, -1);
        set(root, "margin", margin, -1);
        if (aromatic) root.setAttribute("aromatic", "true");
        if (stereo) root.setAttribute("stereo", "true");
        x.appendChild(root);
        root.setAttribute("look", Look.base.encode());
        Map<Look, String> looks = new HashMap<>();
        for (Page p : pages) {
            for (Atom a : p.atoms) if (a.look != null) look(root, looks, a.look);
            for (Bond b : p.bonds) if (b.look != null) look(root, looks, b.look);
        }
        for (Page p : pages) {
            Element e = child(root, "page");
            set(e, "name", p.name);
            Map<Atom, Integer> id = new IdentityHashMap<>();
            Map<Element, List<Atom>> groups = new LinkedHashMap<>();
            for (Atom a : p.atoms) {
                id.put(a, id.size());
                Element n = child(e, "atom");
                n.setAttribute("sym", a.sym);
                set(n, "x", a.x, Double.NaN);
                set(n, "y", a.y, Double.NaN);
                set(n, "z", a.z, 0);
                if (a.label) n.setAttribute("label", "true");
                if (a.autoIon) n.setAttribute("ion", "true");
                set(n, "charge", a.charge, 0);
                set(n, "radical", a.radical, 0);
                set(n, "isotope", a.isotope, 0);
                set(n, "h", a.hydrogens, -1);
                set(n, "hpos", a.hpos, 0);
                set(n, "map", a.map, 0);
                set(n, "number", a.number);
                set(n, "color", a.color);
                set(n, "look", a.look == null ? null : looks.get(a.look));
                set(n, "show", a.show, 0);
                set(n, "numx", a.numberX, 0);
                set(n, "numy", a.numberY, 0);
                if (a.chargeAtSymbol) n.setAttribute("chargeat", "symbol");
                if (a.showValence) n.setAttribute("valence", "true");
                set(n, "pairs", a.lonePairs, 0);
                set(n, "gid", a.gid, 0);
                if (a.group != null) groups.put(n, a.group);
            }
            groups.forEach((n, l) -> n.setAttribute("group", ids(l, id)));
            for (Bond b : p.bonds) {
                Element n = child(e, "bond");
                n.setAttribute("a", id.get(b.a).toString());
                n.setAttribute("b", id.get(b.b).toString());
                set(n, "order", b.order, 1);
                if (b.style != Bond.Style.PLAIN) n.setAttribute("style", b.style.name());
                set(n, "side", b.side, 0);
                set(n, "color", b.color);
                set(n, "look", b.look == null ? null : looks.get(b.look));
                set(n, "query", b.query);
            }
            for (Fig f : p.figs) {
                Element n = child(e, "figure");
                n.setAttribute("kind", f.kind.name());
                StringBuilder s = new StringBuilder();
                for (var q : f.pts) s.append(num(q.x)).append(',').append(num(q.y)).append(' ');
                n.setAttribute("points", s.toString().trim());
                if (f.head != Fig.Head.NONE) n.setAttribute("head", f.head.name());
                if (f.kind == Fig.Kind.BRACKETS) n.setAttribute("bracket", f.bracket.name());
                set(n, "angle", f.angle, 0);
                set(n, "stroke", f.stroke);
                set(n, "fill", f.fill);
                set(n, "width", f.width, 0.25);
                set(n, "font", f.fontSize, 4.2);
                for (String[] kv : new String[][]{{"dashed", f.dashed + ""}, {"bold", f.bold + ""}, {"italic", f.italic + ""}, {"formula", f.formula + ""}})
                    if (kv[1].equals("true")) n.setAttribute(kv[0], "true");
                set(n, "above", f.above);
                set(n, "below", f.below);
                set(n, "pattern", f.pattern, 0);
                if (!f.family.equals(Font.SANS_SERIF)) set(n, "family", f.family);
                set(n, "align", f.align, 0);
                set(n, "spacing", f.spacing, 1.2);
                set(n, "opacity", f.opacity, 1);
                set(n, "fill2", f.fill2);
                set(n, "hatch", f.hatch, 0);
                set(n, "corner", f.corner, 0.2);
                set(n, "headlength", f.headLength, 1);
                set(n, "headwidth", f.headWidth, 1);
                set(n, "gid", f.gid, 0);
                if (f.underline) n.setAttribute("underline", "true");
                if (f.strike) n.setAttribute("strike", "true");
                if (f.shadow) n.setAttribute("shadow", "true");
                if (f.framed) n.setAttribute("framed", "true");
                if (!f.header) n.setAttribute("noheader", "true");
                if (f.on != null) n.setAttribute("on", ids(f.on, id));
                set(n, "wrap", f.wrap, 0);
                if (!f.text.isEmpty()) child(n, "text").setTextContent(f.text);
                spans(n, "span", f.spans);
                spans(n, "abovespan", f.aboveSpans);
                spans(n, "belowspan", f.belowSpans);
                set(n, "notealign", f.noteAlign, 1);
                set(n, "notespacing", f.noteSpacing, 1.2);
                if (f.image != null) child(n, "image").setTextContent(Base64.getEncoder().encodeToString(f.image));
            }
        }
        var t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        t.transform(new DOMSource(x), new StreamResult(o));
        return o.toByteArray();
    }

    private static void look(Element root, Map<Look, String> looks, Look l) {
        if (looks.containsKey(l)) return;
        looks.put(l, String.valueOf(looks.size()));
        child(root, "look").setTextContent(l.encode());
    }

    private static String ids(List<Atom> l, Map<Atom, Integer> id) {
        StringBuilder b = new StringBuilder();
        for (Atom a : l) b.append(b.isEmpty() ? "" : " ").append(id.get(a));
        return b.toString();
    }

    private static List<Atom> atoms(Page p, String s) {
        List<Atom> l = new ArrayList<>();
        for (String x : s.trim().split("\\s+")) l.add(p.atoms.get(Integer.parseInt(x)));
        return l;
    }

    static Doc fromBytes(byte[] data) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        f.setXIncludeAware(false);
        f.setExpandEntityReferences(false);
        var b = f.newDocumentBuilder();
        b.setErrorHandler(null);
        Element root = b.parse(new ByteArrayInputStream(data)).getDocumentElement();
        if (!root.getTagName().equals("molboard")) throw new IOException("This is not a MolBoard document");
        Doc d = new Doc();
        d.width = dbl(root, "width", 210);
        d.height = dbl(root, "height", 297);
        d.margin = dbl(root, "margin", 12.7);
        d.aromatic = root.hasAttribute("aromatic");
        d.stereoLabels = root.hasAttribute("stereo");
        d.pages.clear();
        List<Look> looks = new ArrayList<>();
        for (Element e : children(root, "look")) looks.add(Look.decode(e.getTextContent()));
        // Drawn under other default settings: keep the look it was saved with.
        Look own = root.hasAttribute("look") ? Look.decode(root.getAttribute("look")) : null;
        if (own != null && own.equals(Look.base)) own = null;
        for (Element e : children(root, "page")) {
            Page p = new Page();
            p.name = e.getAttribute("name");
            for (Element n : children(e, "atom")) {
                Atom a = new Atom(n.getAttribute("sym"), dbl(n, "x", 0), dbl(n, "y", 0));
                a.z = dbl(n, "z", 0);
                a.label = n.hasAttribute("label");
                a.autoIon = n.hasAttribute("ion");
                a.charge = integer(n, "charge", 0);
                a.radical = integer(n, "radical", 0);
                a.isotope = integer(n, "isotope", 0);
                a.hydrogens = integer(n, "h", -1);
                a.hpos = integer(n, "hpos", 0);
                a.map = integer(n, "map", 0);
                a.number = n.getAttribute("number");
                a.color = color(n, "color");
                a.look = n.hasAttribute("look") ? looks.get(integer(n, "look", 0)) : own;
                a.show = integer(n, "show", 0);
                a.numberX = dbl(n, "numx", 0);
                a.numberY = dbl(n, "numy", 0);
                a.chargeAtSymbol = n.hasAttribute("chargeat");
                a.showValence = n.hasAttribute("valence");
                a.lonePairs = integer(n, "pairs", 0);
                a.gid = integer(n, "gid", 0);
                p.addAtom(a);
            }
            int at = 0;
            for (Element n : children(e, "atom")) {
                if (n.hasAttribute("group")) p.atoms.get(at).group = atoms(p, n.getAttribute("group"));
                at++;
            }
            for (Element n : children(e, "bond")) {
                Bond q = p.addBond(p.atoms.get(integer(n, "a", -1)), p.atoms.get(integer(n, "b", -1)), integer(n, "order", 1));
                if (q == null) continue;
                if (n.hasAttribute("style")) q.style = Bond.Style.valueOf(n.getAttribute("style"));
                q.side = integer(n, "side", 0);
                q.color = color(n, "color");
                q.look = n.hasAttribute("look") ? looks.get(integer(n, "look", 0)) : own;
                q.query = n.getAttribute("query");
            }
            for (Element n : children(e, "figure")) {
                Fig g = new Fig(Fig.Kind.valueOf(n.getAttribute("kind")));
                for (String s : n.getAttribute("points").split(" ")) {
                    if (s.isEmpty()) continue;
                    String[] c = s.split(",");
                    g.pts.add(new Point2D.Double(Double.parseDouble(c[0]), Double.parseDouble(c[1])));
                }
                if (n.hasAttribute("head")) g.head = Fig.Head.valueOf(n.getAttribute("head"));
                if (n.hasAttribute("bracket")) g.bracket = Fig.Bracket.valueOf(n.getAttribute("bracket"));
                g.angle = dbl(n, "angle", 0);
                g.stroke = color(n, "stroke");
                g.fill = color(n, "fill");
                g.width = dbl(n, "width", 0.25);
                g.fontSize = dbl(n, "font", 4.2);
                g.dashed = n.hasAttribute("dashed");
                g.bold = n.hasAttribute("bold");
                g.italic = n.hasAttribute("italic");
                g.formula = n.hasAttribute("formula");
                g.above = n.getAttribute("above");
                g.below = n.getAttribute("below");
                g.pattern = integer(n, "pattern", 0);
                if (n.hasAttribute("family")) g.family = n.getAttribute("family");
                g.align = integer(n, "align", 0);
                g.spacing = dbl(n, "spacing", 1.2);
                g.opacity = dbl(n, "opacity", 1);
                g.fill2 = color(n, "fill2");
                g.hatch = integer(n, "hatch", 0);
                g.corner = dbl(n, "corner", 0.2);
                g.headLength = dbl(n, "headlength", 1);
                g.headWidth = dbl(n, "headwidth", 1);
                g.gid = integer(n, "gid", 0);
                g.underline = n.hasAttribute("underline");
                g.strike = n.hasAttribute("strike");
                g.shadow = n.hasAttribute("shadow");
                g.framed = n.hasAttribute("framed");
                g.header = !n.hasAttribute("noheader");
                if (n.hasAttribute("on")) g.on = atoms(p, n.getAttribute("on"));
                g.wrap = dbl(n, "wrap", 0);
                for (Element t : children(n, "text")) g.text = t.getTextContent();
                g.spans = spans(n, "span", g.fontSize);
                g.aboveSpans = spans(n, "abovespan", g.fontSize);
                g.belowSpans = spans(n, "belowspan", g.fontSize);
                g.noteAlign = integer(n, "notealign", 1);
                g.noteSpacing = dbl(n, "notespacing", 1.2);
                for (Element t : children(n, "image")) g.image = Base64.getDecoder().decode(t.getTextContent());
                p.figs.add(g);
            }
            p.reindex();
            d.pages.add(p);
        }
        if (d.pages.isEmpty()) d.pages.add(new Page());
        return d;
    }

    private static void spans(Element e, String name, List<Rich.Span> l) {
        for (Rich.Span q : l) {
            Element m = child(e, name);
            Rich.Mark k = q.mark();
            m.setAttribute("length", String.valueOf(q.length()));
            m.setAttribute("family", k.family());
            m.setAttribute("font", String.valueOf(k.size()));
            set(m, "script", k.script(), 0);
            set(m, "stroke", k.color());
            if (k.bold()) m.setAttribute("bold", "true");
            if (k.italic()) m.setAttribute("italic", "true");
            if (k.underline()) m.setAttribute("underline", "true");
            if (k.strike()) m.setAttribute("strike", "true");
        }
    }

    /** Damaged parts are left out all together, the text then looks the same everywhere. */
    private static List<Rich.Span> spans(Element e, String name, double size) {
        List<Rich.Span> l = new ArrayList<>();
        for (Element t : children(e, name))
            l.add(new Rich.Span(integer(t, "length", 0), new Rich.Mark(t.getAttribute("family"), dbl(t, "font", size), t.hasAttribute("bold"),
                    t.hasAttribute("italic"), t.hasAttribute("underline"), t.hasAttribute("strike"), color(t, "stroke"), integer(t, "script", 0))));
        return l.stream().allMatch(q -> q.length() > 0 && q.mark().size() > 0) ? List.copyOf(l) : List.of();
    }

    private static Element child(Element e, String name) {
        Element c = e.getOwnerDocument().createElement(name);
        e.appendChild(c);
        return c;
    }

    private static List<Element> children(Element e, String name) {
        List<Element> l = new ArrayList<>();
        NodeList n = e.getChildNodes();
        for (int i = 0; i < n.getLength(); i++) if (n.item(i) instanceof Element c && c.getTagName().equals(name)) l.add(c);
        return l;
    }

    private static String num(double v) {
        String s = String.format(Locale.ROOT, "%.4f", v);
        return s.replaceAll("\\.?0+$", "");
    }

    private static void set(Element e, String k, double v, double dflt) {
        if (v != dflt) e.setAttribute(k, num(v));
    }

    private static void set(Element e, String k, String v) {
        if (v != null && !v.isEmpty()) e.setAttribute(k, v);
    }

    private static void set(Element e, String k, Color c) {
        if (c != null) e.setAttribute(k, String.format("#%06x", c.getRGB() & 0xFFFFFF));
    }

    private static double dbl(Element e, String k, double dflt) {
        return e.hasAttribute(k) ? Double.parseDouble(e.getAttribute(k)) : dflt;
    }

    private static int integer(Element e, String k, int dflt) {
        return e.hasAttribute(k) ? (int) Double.parseDouble(e.getAttribute(k)) : dflt;
    }

    private static Color color(Element e, String k) {
        return e.hasAttribute(k) ? Color.decode(e.getAttribute(k)) : null;
    }

    /** Writes to a temporary file first, so a crash never leaves a half-written document. */
    static void write(Path file, byte[] data) throws IOException {
        Path real = Files.exists(file) ? file.toRealPath() : file.toAbsolutePath();
        Path tmp = Files.createTempFile(real.getParent(), ".molboard", ".tmp");
        try {
            Files.write(tmp, data);
            if (Files.exists(real)) {
                try {
                    Files.setPosixFilePermissions(tmp, Files.getPosixFilePermissions(real));
                } catch (UnsupportedOperationException e) {
                    // file systems without POSIX permissions
                }
            } else {
                try {
                    Files.setPosixFilePermissions(tmp, java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--"));
                } catch (UnsupportedOperationException e) {
                    // file systems without POSIX permissions
                }
            }
            Files.move(tmp, real, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    // ---- opening and importing -----------------------------------------------------------------

    static String extension(File f) {
        int i = f.getName().lastIndexOf('.');
        return i < 0 ? "" : f.getName().substring(i + 1).toLowerCase(Locale.ROOT);
    }

    static Doc open(File f) throws Exception {
        String ext = extension(f);
        if (ext.equals("sk2") || ext.equals("skc"))
            throw new IOException("." + ext + " files use a closed format. Export the structure as MDL Molfile (.mol) and open that.");
        byte[] data = Files.readAllBytes(f.toPath());
        if (ext.equals(EXT)) {
            Doc d = fromBytes(data);
            d.file = f;
            return d;
        }
        Page p = parseText(new String(data, java.nio.charset.StandardCharsets.UTF_8));
        Doc d = new Doc();
        d.title = f.getName().replaceFirst("\\.[^.]*$", "");
        var b = p.bounds(false);
        if (b != null)
            p.transform(java.awt.geom.AffineTransform.getTranslateInstance(
                    Math.max(d.margin + 8, d.width / 2 - b.getWidth() / 2) - b.getX(), d.margin + 15 - b.getY()), false);
        d.page().append(p, false);
        return d;
    }

    /** Recognises MOL/SDF, InChI and SMILES. */
    static Page parseText(String s) throws Exception {
        if (s.contains("M  END") || s.contains("V2000") || s.contains("V3000")) return Chem.fromMolfile(s);
        s = s.trim();
        if (s.startsWith("InChI=")) return Chem.fromInchi(s.split("\\s")[0]);
        if (s.isEmpty() || s.length() > 1_000_000) throw new IOException("No structure recognised");
        return Chem.fromSmiles(s.split("\\s")[0]);
    }

    // ---- pictures ------------------------------------------------------------------------------

    static Painter exportPainter(Page p, boolean aromatic, boolean stereo) {
        Painter t = new Painter();
        t.aromaticCircles = aromatic;
        if (stereo) t.descriptors = Chem.descriptors(p);
        return t;
    }

    static BufferedImage image(Page p, Painter t, double dpi, boolean transparent) throws IOException {
        Rectangle2D r = Painter.inkBounds(p);
        if (r == null) throw new IOException("The page is empty");
        double k = dpi / 25.4;
        int w = (int) Math.ceil(r.getWidth() * k), h = (int) Math.ceil(r.getHeight() * k);
        BufferedImage im = new BufferedImage(w, h, transparent ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = im.createGraphics();
        if (!transparent) {
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, w, h);
        }
        g.scale(k, k);
        g.translate(-r.getX(), -r.getY());
        t.paint(g, p);
        g.dispose();
        return im;
    }

    static byte[] png(Page p, Painter t, double dpi, boolean transparent) throws IOException {
        BufferedImage im = image(p, t, dpi, transparent);
        var writer = ImageIO.getImageWritersByFormatName("png").next();
        var param = writer.getDefaultWriteParam();
        var meta = writer.getDefaultImageMetadata(new javax.imageio.ImageTypeSpecifier(im), param);
        // Record the resolution so that word processors insert the picture at its true size.
        var root = new javax.imageio.metadata.IIOMetadataNode("javax_imageio_1.0");
        var dim = new javax.imageio.metadata.IIOMetadataNode("Dimension");
        for (String n : new String[]{"HorizontalPixelSize", "VerticalPixelSize"}) {
            var e = new javax.imageio.metadata.IIOMetadataNode(n);
            e.setAttribute("value", Double.toString(25.4 / dpi));
            dim.appendChild(e);
        }
        root.appendChild(dim);
        meta.mergeTree("javax_imageio_1.0", root);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        try (var ios = ImageIO.createImageOutputStream(o)) {
            writer.setOutput(ios);
            writer.write(null, new javax.imageio.IIOImage(im, null, meta), param);
        }
        writer.dispose();
        return o.toByteArray();
    }

    static byte[] svg(Page p, Painter t) throws IOException {
        Rectangle2D r = Painter.inkBounds(p);
        if (r == null) throw new IOException("The page is empty");
        Document d = org.apache.batik.dom.GenericDOMImplementation.getDOMImplementation().createDocument("http://www.w3.org/2000/svg", "svg", null);
        var ctx = org.apache.batik.svggen.SVGGeneratorContext.createDefault(d);
        ctx.setPrecision(5);
        ctx.setComment("Created with MolBoard");
        var g = new org.apache.batik.svggen.SVGGraphics2D(ctx, true);
        g.translate(-r.getX(), -r.getY());
        t.paint(g, p);
        Element root = g.getRoot();
        root.setAttributeNS(null, "width", num(r.getWidth()) + "mm");
        root.setAttributeNS(null, "height", num(r.getHeight()) + "mm");
        root.setAttributeNS(null, "viewBox", "0 0 " + num(r.getWidth()) + " " + num(r.getHeight()));
        StringWriter w = new StringWriter();
        g.stream(root, w, true, false);
        return w.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /** All pages as a vector PDF in real size. */
    static byte[] pdf(Doc d, java.util.function.Function<Page, Painter> painter) throws IOException {
        float k = 72f / 25.4f, w = (float) d.width * k, h = (float) d.height * k;
        try (var pdf = new org.apache.pdfbox.pdmodel.PDDocument()) {
            for (Page p : d.pages) {
                var page = new org.apache.pdfbox.pdmodel.PDPage(new org.apache.pdfbox.pdmodel.common.PDRectangle(w, h));
                pdf.addPage(page);
                var g = new de.rototor.pdfbox.graphics2d.PdfBoxGraphics2D(pdf, w, h);
                g.scale(k, k);
                painter.apply(p).paint(g, p);
                g.dispose();
                try (var c = new org.apache.pdfbox.pdmodel.PDPageContentStream(pdf, page)) {
                    c.drawForm(g.getXFormObject());
                }
            }
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            pdf.save(o);
            return o.toByteArray();
        }
    }
}
