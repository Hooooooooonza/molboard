package molboard;

import org.openscience.cdk.CDKConstants;
import org.openscience.cdk.aromaticity.Aromaticity;
import org.openscience.cdk.aromaticity.ElectronDonation;
import org.openscience.cdk.exception.CDKException;
import org.openscience.cdk.geometry.cip.CIPTool;
import org.openscience.cdk.graph.Cycles;
import org.openscience.cdk.inchi.InChIGenerator;
import org.openscience.cdk.inchi.InChIGeneratorFactory;
import org.openscience.cdk.inchi.InChIToStructure;
import org.openscience.cdk.interfaces.*;
import org.openscience.cdk.io.*;
import org.openscience.cdk.io.iterator.IteratingSDFReader;
import org.openscience.cdk.layout.StructureDiagramGenerator;
import org.openscience.cdk.silent.SilentChemObjectBuilder;
import org.openscience.cdk.smiles.SmiFlavor;
import org.openscience.cdk.smiles.SmilesGenerator;
import org.openscience.cdk.smiles.SmilesParser;
import org.openscience.cdk.stereo.StereoElementFactory;
import org.openscience.cdk.tools.manipulator.AtomContainerManipulator;
import org.openscience.cdk.tools.manipulator.MolecularFormulaManipulator;

import javax.vecmath.Point2d;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.*;

/** Bridge between the drawing and the CDK chemistry toolkit. */
final class Chem {
    private static final IChemObjectBuilder BUILDER = SilentChemObjectBuilder.getInstance();
    /** CDK lays structures out with this bond length. */
    private static final double CDK_BOND = 1.5;

    /** Is this anchor the middle of a ligand held by a metal, not a variable position? */
    static boolean haptic(Atom anchor) {
        for (Bond b : anchor.bonds) {
            Elements.Info i = Elements.ALL.get(b.other(anchor).sym);
            if (i != null && i.family().equals("metal")) return true;
        }
        return false;
    }

    /** Copies the given atoms into a page of their own and spells abbreviations out. */
    static Page isolate(Page p, Collection<Atom> atoms) throws CDKException {
        Page q = isolate(p, atoms, false);
        for (Atom a : q.atoms) if (a.label) throw new CDKException("The label \"" + a.sym + "\" has no known structure");
        return q;
    }

    /** As above, but unknown labels stay; with anyPosition a variable substituent is put on the first possible atom. */
    static Page isolate(Page p, Collection<Atom> atoms, boolean anyPosition) throws CDKException {
        Set<Atom> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(atoms);
        for (Atom a : p.anchors) if (set.containsAll(a.group)) set.add(a);
            else set.remove(a);
        Page q = new Page();
        Map<Atom, Atom> m = new IdentityHashMap<>();
        for (Atom a : p.atoms) if (set.contains(a)) m.put(a, q.addAtom(a.copy()));
        // Hydrogen and partial bonds are not part of the structure.
        for (Bond b : p.bonds)
            if (m.containsKey(b.a) && m.containsKey(b.b) && b.style != Bond.Style.HBOND && b.style != Bond.Style.DASHED) q.bonds.add(b.copy(m.get(b.a), m.get(b.b)));
        q.reindex();
        for (Atom a : p.anchors) {
            Atom c = m.get(a);
            if (c == null) continue;
            if (!haptic(a) && !anyPosition && !c.bonds.isEmpty())
                throw new CDKException("The substituent has a variable position. Draw it on one atom to get a single structure.");
            if (!haptic(a))
                for (Bond b : List.copyOf(c.bonds)) {
                    Atom o = b.other(c);
                    a.group.stream().map(m::get).filter(x -> Elements.hydrogens(x) > 0 && q.bondBetween(x, o) == null).findFirst().ifPresent(x -> q.addBond(x, o, b.order));
                }
            q.remove(c);
        }
        Labels.expand(q, q.atoms);
        return q;
    }

    private static Set<Atom> chosen(Page p) throws CDKException {
        List<Atom> s = p.selectedAtoms();
        Set<Atom> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(s.isEmpty() ? p.atoms : s);
        if (set.isEmpty()) throw new CDKException("There is no structure on the page");
        return set;
    }

    /** Structure of the selected atoms, or of the whole page when nothing is selected. */
    static IAtomContainer selection(Page p) throws CDKException {
        return toCdk(isolate(p, chosen(p)));
    }

    /** The same for formats that can express unknown substituents. */
    static IAtomContainer generic(Page p) throws CDKException {
        return toCdk(isolate(p, chosen(p), false));
    }

    /** Formula of what is known, and the labels without a known structure. */
    record Sum(IMolecularFormula formula, List<String> rest) {
        String text() {
            StringBuilder b = new StringBuilder(formulaText(formula));
            Map<String, Integer> n = new TreeMap<>();
            rest.forEach(s -> n.merge(s, 1, Integer::sum));
            n.forEach((s, k) -> b.append(b.isEmpty() ? "" : " + ").append(k > 1 ? k + " " : "").append(s));
            return b.toString();
        }

        /** " without R1" when the mass is incomplete. */
        String note() {
            return rest.isEmpty() ? "" : " without " + String.join(", ", new TreeSet<>(rest));
        }
    }

    static Sum sum(Page p) throws CDKException {
        return sum(p, chosen(p));
    }

    static Sum sum(Page p, Collection<Atom> atoms) throws CDKException {
        Page q = isolate(p, atoms, true);
        // Hydrogens are counted with the unknown substituents still attached.
        for (Atom a : q.atoms) if (!a.label) a.hydrogens = Elements.hydrogens(a);
        List<String> rest = new ArrayList<>();
        for (Atom a : List.copyOf(q.atoms))
            if (a.label) {
                rest.add(a.sym);
                q.remove(a);
            }
        return new Sum(formula(toCdk(q)), rest);
    }

    /** Fragment cut out of a molecule as it is, without filling the broken bonds with hydrogens. */
    static Sum fragment(Page p, Set<Atom> atoms) throws CDKException {
        Page q = p.copy();
        for (int i = 0; i < p.atoms.size(); i++) {
            Atom a = q.atoms.get(i);
            a.sel = atoms.contains(p.atoms.get(i));
            if (!a.label) {
                a.charge = Elements.charge(a);
                a.autoIon = false;
                a.hydrogens = Elements.hydrogens(a);
            }
        }
        q.bonds.removeIf(b -> b.a.sel != b.b.sel);
        q.reindex();
        return sum(q, q.selectedAtoms());
    }

    /** Atom and bond indices of the result match those of the page. */
    static IAtomContainer toCdk(Page p) {
        IAtomContainer m = BUILDER.newAtomContainer();
        Map<Atom, IAtom> map = new IdentityHashMap<>();
        double k = CDK_BOND / Look.base.bond;
        for (Atom a : p.atoms) {
            IAtom c;
            Elements.Info info = Elements.ALL.get(a.sym.equals("D") || a.sym.equals("T") ? "H" : a.sym);
            if (a.label || info == null) {
                c = BUILDER.newInstance(IPseudoAtom.class, a.sym);
            } else {
                c = BUILDER.newAtom();
                c.setSymbol(info.sym());
                c.setAtomicNumber(info.z());
            }
            if (a.sym.equals("D")) c.setMassNumber(2);
            else if (a.sym.equals("T")) c.setMassNumber(3);
            else if (a.isotope > 0) c.setMassNumber(a.isotope);
            c.setFormalCharge(Elements.charge(a));
            c.setImplicitHydrogenCount(Elements.hydrogens(a));
            c.setPoint2d(new Point2d(a.x * k, -a.y * k));
            if (a.map > 0) c.setProperty(CDKConstants.ATOM_ATOM_MAPPING, a.map);
            m.addAtom(c);
            map.put(a, m.getAtom(m.getAtomCount() - 1));
        }
        for (Bond b : p.bonds) {
            IBond c = BUILDER.newBond();
            c.setAtoms(new IAtom[]{map.get(b.a), map.get(b.b)});
            c.setOrder(b.style == Bond.Style.HBOND || b.style == Bond.Style.COORD ? IBond.Order.SINGLE
                    : b.order == 3 ? IBond.Order.TRIPLE : b.order == 2 ? IBond.Order.DOUBLE : IBond.Order.SINGLE);
            c.setDisplay(switch (b.style) {
                case UP -> IBond.Display.WedgeBegin;
                case DOWN -> IBond.Display.WedgedHashBegin;
                case WAVY -> IBond.Display.Wavy;
                default -> IBond.Display.Solid;
            });
            m.addBond(c);
        }
        delocalised(p, m);
        for (int i = 0; i < p.atoms.size(); i++)
            for (int r = p.atoms.get(i).radical == 0 ? 0 : p.atoms.get(i).radical == 1 ? 1 : 2; r > 0; r--) m.addSingleElectron(i);
        try {
            m.setStereoElements(StereoElementFactory.using2DCoordinates(m).createAll());
        } catch (RuntimeException e) {
            m.setStereoElements(List.of()); // stereo of a half-drawn structure may be undefined
        }
        return m;
    }

    /** Gives one-and-a-half bonds definite orders, as many double ones as the valences allow. */
    private static void delocalised(Page p, IAtomContainer m) {
        Map<Atom, List<Integer>> of = new LinkedHashMap<>();
        for (int i = 0; i < p.bonds.size(); i++) {
            Bond b = p.bonds.get(i);
            if (b.style != Bond.Style.DELOC || !accepts(b.a) || !accepts(b.b)) continue;
            of.computeIfAbsent(b.a, k -> new ArrayList<>()).add(i);
            of.computeIfAbsent(b.b, k -> new ArrayList<>()).add(i);
        }
        if (of.isEmpty()) return;
        List<Atom> order = new ArrayList<>(of.keySet());
        Set<Integer> best = new HashSet<>();
        match(p, order, of, 0, Collections.newSetFromMap(new IdentityHashMap<>()), new ArrayDeque<>(), best, new int[]{50_000});
        for (int i : best) m.getBond(i).setOrder(IBond.Order.DOUBLE);
    }

    private static boolean accepts(Atom a) {
        if (a.label) return false;
        int used = 1 + Elements.hydrogens(a), q = Elements.charge(a);
        for (Bond b : a.bonds) used += b.style == Bond.Style.DELOC ? 1 : b.valence();
        return used <= switch (a.sym) {
            case "C", "Si" -> 4 - Math.abs(q);
            case "N", "P" -> 3 + q;
            case "O", "S", "Se" -> 2 + q;
            case "B" -> 3 - q;
            default -> 0;
        };
    }

    private static boolean match(Page p, List<Atom> order, Map<Atom, List<Integer>> of, int from, Set<Atom> used, Deque<Integer> now, Set<Integer> best, int[] budget) {
        if (now.size() > best.size()) {
            best.clear();
            best.addAll(now);
        }
        while (from < order.size() && used.contains(order.get(from))) from++;
        if (from == order.size()) return used.size() == order.size();
        if (--budget[0] < 0) return true;
        Atom a = order.get(from);
        for (int i : of.get(a)) {
            Atom o = p.bonds.get(i).other(a);
            if (used.contains(o)) continue;
            used.add(a);
            used.add(o);
            now.push(i);
            if (match(p, order, of, from + 1, used, now, best, budget)) return true;
            now.pop();
            used.remove(a);
            used.remove(o);
        }
        return match(p, order, of, from + 1, used, now, best, budget);
    }

    /** Converts a CDK structure with 2D coordinates to a page centred on the origin. */
    static Page fromCdk(IAtomContainer m) {
        Page p = new Page();
        double len = 0;
        int n = 0;
        for (IBond b : m.bonds()) {
            len += b.getBegin().getPoint2d().distance(b.getEnd().getPoint2d());
            n++;
        }
        double k = n == 0 || len == 0 ? Look.base.bond / CDK_BOND : Look.base.bond * n / len;
        Map<IAtom, Atom> map = new HashMap<>();
        for (IAtom c : m.atoms()) {
            Point2d q = c.getPoint2d();
            String s = c instanceof IPseudoAtom ps ? ps.getLabel() : c.getSymbol();
            Atom a = new Atom(s, q.x * k, -q.y * k);
            a.label = !Elements.isElement(s);
            a.charge = c.getFormalCharge() == null ? 0 : c.getFormalCharge();
            if (c.getMassNumber() != null && !a.label) {
                if (s.equals("H") && c.getMassNumber() == 2) a.sym = "D";
                else if (s.equals("H") && c.getMassNumber() == 3) a.sym = "T";
                else a.isotope = c.getMassNumber();
            }
            int e = m.getConnectedSingleElectronsCount(c);
            a.radical = Math.min(e, 2);
            Object am = c.getProperty(CDKConstants.ATOM_ATOM_MAPPING);
            if (am instanceof Integer i) a.map = i;
            p.addAtom(a);
            map.put(c, a);
        }
        for (IBond b : m.bonds()) {
            Atom x = map.get(b.getBegin()), y = map.get(b.getEnd());
            Bond d = p.addBond(x, y, b.getOrder() == IBond.Order.TRIPLE ? 3 : b.getOrder() == IBond.Order.DOUBLE ? 2 : 1);
            applyDisplay(d, b);
        }
        int i = 0;
        for (IAtom c : m.atoms()) {
            Atom a = p.atoms.get(i++);
            Integer h = c.getImplicitHydrogenCount();
            if (h != null && !a.label && h != Elements.hydrogens(a)) a.hydrogens = h;
        }
        var r = p.bounds(false);
        if (r != null)
            p.transform(java.awt.geom.AffineTransform.getTranslateInstance(-r.getCenterX(), -r.getCenterY()), false);
        return p;
    }

    private static void applyDisplay(Bond d, IBond b) {
        if (b.getOrder() != IBond.Order.SINGLE) return;
        switch (b.getDisplay()) {
            case WedgeBegin, Bold -> d.style = Bond.Style.UP;
            case WedgedHashBegin, Hash -> d.style = Bond.Style.DOWN;
            case WedgeEnd -> {
                d.style = Bond.Style.UP;
                d.swap();
            }
            case WedgedHashEnd -> {
                d.style = Bond.Style.DOWN;
                d.swap();
            }
            case Wavy -> d.style = Bond.Style.WAVY;
            default -> { }
        }
    }

    private static Page laidOut(IAtomContainer m) throws CDKException {
        new StructureDiagramGenerator().generateCoordinates(m);
        return fromCdk(m);
    }

    static Page fromSmiles(String s) throws CDKException {
        return laidOut(new SmilesParser(BUILDER).parseSmiles(s.trim()));
    }

    static Page fromInchi(String s) throws CDKException {
        InChIToStructure r = InChIGeneratorFactory.getInstance().getInChIToStructure(s.trim(), BUILDER, "LargeMolecules");
        IAtomContainer m = r.getAtomContainer();
        if (m == null || m.isEmpty()) throw new CDKException("This InChI could not be read: " + r.getMessage());
        return laidOut(m);
    }

    /** Structure from an English chemical name. */
    static Page fromName(String name) throws CDKException {
        uk.ac.cam.ch.wwmm.opsin.OpsinResult r = uk.ac.cam.ch.wwmm.opsin.NameToStructure.getInstance().parseChemicalName(name.trim());
        if (r.getSmiles() == null) throw new CDKException("The name was not understood: " + r.getMessage());
        return fromSmiles(r.getSmiles());
    }

    static String smiles(IAtomContainer m) throws CDKException {
        AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(m);
        new Aromaticity(ElectronDonation.daylight(), Cycles.or(Cycles.all(), Cycles.relevant())).apply(m);
        return new SmilesGenerator(SmiFlavor.Unique | SmiFlavor.Stereo | SmiFlavor.AtomicMass | SmiFlavor.UseAromaticSymbols).create(m);
    }

    static InChIGenerator inchi(IAtomContainer m) throws CDKException {
        InChIGenerator g = m.getAtomCount() > 1000
                ? InChIGeneratorFactory.getInstance().getInChIGenerator(m, "LargeMolecules")
                : InChIGeneratorFactory.getInstance().getInChIGenerator(m);
        if (g.getInchi() == null) throw new CDKException("InChI could not be generated: " + g.getMessage());
        return g;
    }

    static String molfile(IAtomContainer m) throws Exception {
        StringWriter w = new StringWriter();
        // The classic format has three digits for the number of atoms.
        if (m.getAtomCount() > 999 || m.getBondCount() > 999) {
            try (MDLV3000Writer out = new MDLV3000Writer(w)) {
                out.write(m);
            }
            return w.toString();
        }
        try (MDLV2000Writer out = new MDLV2000Writer(w)) {
            out.write(m);
        }
        return w.toString();
    }

    /** Reads MOL (V2000 and V3000) and SDF data; several structures are placed next to each other. */
    static Page fromMolfile(String text) throws Exception {
        List<Page> parts = new ArrayList<>();
        try (IteratingSDFReader r = new IteratingSDFReader(new StringReader(text), BUILDER)) {
            while (r.hasNext()) {
                IAtomContainer m = r.next();
                boolean flat = true;
                for (IAtom a : m.atoms()) {
                    if (a.getPoint2d() == null && a.getPoint3d() != null) a.setPoint2d(new Point2d(a.getPoint3d().x, a.getPoint3d().y));
                    if (a.getPoint2d() == null) flat = false;
                }
                if (!flat || overlapping(m)) new StructureDiagramGenerator().generateCoordinates(m);
                org.openscience.cdk.aromaticity.Kekulization.kekulize(m);
                parts.add(fromCdk(m));
            }
        }
        if (parts.isEmpty()) throw new CDKException("No structure found in the file");
        Page out = new Page();
        double x = 0, y = 0, rowH = 0;
        for (Page q : parts) {
            var b = q.bounds(false);
            if (b == null) continue;
            if (x > 0 && x + b.getWidth() > 170) {
                x = 0;
                y += rowH + 12;
                rowH = 0;
            }
            q.transform(java.awt.geom.AffineTransform.getTranslateInstance(x - b.getX(), y - b.getY()), false);
            out.append(q, false);
            x += b.getWidth() + 14;
            rowH = Math.max(rowH, b.getHeight());
        }
        return out;
    }

    private static boolean overlapping(IAtomContainer m) {
        return m.getAtomCount() > 1 && m.getAtom(0).getPoint2d().distance(m.getAtom(1).getPoint2d()) < 1e-3;
    }

    /** Standardises lengths and angles of whole molecules while keeping their position and orientation. */
    static void clean(Page p, Collection<Atom> which) throws CDKException {
        for (List<Atom> comp : p.components(which)) {
            if (comp.size() < 2 || comp.stream().anyMatch(a -> a.group != null)) continue;
            Page q = new Page();
            Map<Atom, Atom> m = new IdentityHashMap<>();
            List<Bond> bonds = new ArrayList<>();
            for (Atom a : comp) m.put(a, q.addAtom(a.copy()));
            for (Bond b : p.bonds)
                if (m.containsKey(b.a)) {
                    q.bonds.add(b.copy(m.get(b.a), m.get(b.b)));
                    bonds.add(b);
                }
            q.reindex();
            IAtomContainer c = toCdk(q);
            new StructureDiagramGenerator().generateCoordinates(c);
            int n = comp.size();
            double len = 0;
            for (IBond b : c.bonds()) len += b.getBegin().getPoint2d().distance(b.getEnd().getPoint2d());
            double k = Look.of(comp.get(0)).bond * c.getBondCount() / len;
            double[] nx = new double[n], ny = new double[n];
            double ox = 0, oy = 0, cx = 0, cy = 0;
            for (int i = 0; i < n; i++) {
                nx[i] = c.getAtom(i).getPoint2d().x * k;
                ny[i] = -c.getAtom(i).getPoint2d().y * k;
                ox += comp.get(i).x / n;
                oy += comp.get(i).y / n;
                cx += nx[i] / n;
                cy += ny[i] / n;
            }
            // Best rotation onto the old drawing, both for the layout and for its mirror image.
            double[] dot = new double[2], cross = new double[2];
            for (int i = 0; i < n; i++) {
                double ax = comp.get(i).x - ox, ay = comp.get(i).y - oy, by = ny[i] - cy;
                for (int f = 0; f < 2; f++) {
                    double bx = (nx[i] - cx) * (f == 0 ? 1 : -1);
                    dot[f] += bx * ax + by * ay;
                    cross[f] += bx * ay - by * ax;
                }
            }
            int f = Math.hypot(dot[1], cross[1]) > Math.hypot(dot[0], cross[0]) + 1e-6 ? 1 : 0;
            double t = Math.toRadians(Math.round(Math.toDegrees(Math.atan2(cross[f], dot[f])) / 15) * 15.0);
            double cos = Math.cos(t), sin = Math.sin(t);
            for (int i = 0; i < n; i++) {
                double bx = (nx[i] - cx) * (f == 0 ? 1 : -1), by = ny[i] - cy;
                Atom a = comp.get(i);
                a.x = ox + bx * cos - by * sin;
                a.y = oy + bx * sin + by * cos;
                a.z = 0;
            }
            boolean stereo = c.stereoElements().iterator().hasNext();
            for (int i = 0; i < bonds.size(); i++) {
                Bond b = bonds.get(i);
                b.side = Bond.SIDE_AUTO;
                if (!stereo || (b.style != Bond.Style.UP && b.style != Bond.Style.DOWN && b.style != Bond.Style.PLAIN) || b.order != 1) continue;
                b.style = Bond.Style.PLAIN;
                IBond cb = c.getBond(i);
                applyDisplay(b, cb);
                // applyDisplay assumes the direction of the CDK bond.
                if (b.style == Bond.Style.PLAIN) continue;
                boolean fromEnd = cb.getDisplay() == IBond.Display.WedgeEnd || cb.getDisplay() == IBond.Display.WedgedHashEnd;
                Atom start = comp.get(c.indexOf(fromEnd ? cb.getEnd() : cb.getBegin()));
                if (b.a != start) b.swap();
                if (f == 1) b.style = b.style == Bond.Style.UP ? Bond.Style.DOWN : Bond.Style.UP;
            }
        }
    }

    /** R/S and E/Z descriptors, keyed by atom and by bond. */
    static Map<Object, String> descriptors(Page p) {
        Map<Object, String> out = new IdentityHashMap<>();
        try {
            IAtomContainer m = toCdk(p);
            CIPTool.label(m);
            for (int i = 0; i < p.atoms.size(); i++) put(out, p.atoms.get(i), m.getAtom(i).getProperty(CDKConstants.CIP_DESCRIPTOR));
            for (int i = 0; i < p.bonds.size(); i++) put(out, p.bonds.get(i), m.getBond(i).getProperty(CDKConstants.CIP_DESCRIPTOR));
        } catch (RuntimeException e) {
            return out; // nothing to show for structures CDK cannot analyse
        }
        return out;
    }

    private static void put(Map<Object, String> m, Object k, Object v) {
        if (v != null && !"NONE".equals(v.toString()) && !v.toString().isEmpty()) m.put(k, v.toString());
    }

    record Props(String formula, double mass, double mono, String composition, double unsaturation, Double logP, Double tpsa) {}

    static IMolecularFormula formula(IAtomContainer m) {
        return MolecularFormulaManipulator.getMolecularFormula(m);
    }

    static String formulaText(IMolecularFormula f) {
        String s = MolecularFormulaManipulator.getString(f);
        Integer q = f.getCharge();
        s = s.replaceAll("[\\[\\]].*$", "").isEmpty() ? s.replaceAll("^\\[(.*)\\].*$", "$1") : s;
        if (q == null || q == 0) return s;
        return s + " (" + Math.abs(q) + (q > 0 ? "+" : "\u2212") + ")";
    }

    static double mass(IMolecularFormula f) {
        return MolecularFormulaManipulator.getMass(f, MolecularFormulaManipulator.MolWeight);
    }

    static Props properties(IAtomContainer m) throws CDKException {
        IMolecularFormula f = formula(m);
        double mw = mass(f);
        StringBuilder comp = new StringBuilder();
        double unsat = 1;
        List<IElement> elements = new ArrayList<>(MolecularFormulaManipulator.elements(f));
        elements.sort(Comparator.comparing((IElement e) -> e.getSymbol().equals("C") ? "" : e.getSymbol().equals("H") ? " " : e.getSymbol()));
        for (IElement e : elements) {
            int n = MolecularFormulaManipulator.getElementCount(f, e.getSymbol());
            Elements.Info info = Elements.ALL.get(e.getSymbol());
            if (info != null)
                comp.append(comp.isEmpty() ? "" : ", ").append(String.format(Locale.ROOT, "%s %.2f %%", e.getSymbol(), 100 * info.mass() * n / mw));
            unsat += n * switch (e.getSymbol()) {
                case "C", "Si", "Ge" -> 1.0;
                case "N", "P", "B", "As" -> 0.5;
                case "H", "F", "Cl", "Br", "I" -> -0.5;
                default -> 0;
            };
        }
        if (f.getCharge() != null) unsat += f.getCharge() * 0.5;
        Double logP = null, tpsa = null;
        try {
            IAtomContainer c = m.clone();
            AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(c);
            Aromaticity.cdkLegacy().apply(c);
            tpsa = Double.valueOf(new org.openscience.cdk.qsar.descriptors.molecular.TPSADescriptor().calculate(c).getValue().toString());
            IAtomContainer h = c.clone();
            AtomContainerManipulator.convertImplicitToExplicitHydrogens(h);
            logP = Double.valueOf(new org.openscience.cdk.qsar.descriptors.molecular.XLogPDescriptor().calculate(h).getValue().toString());
        } catch (Exception e) {
            // Estimates are optional: the models do not cover every structure.
        }
        return new Props(formulaText(f), mw, MolecularFormulaManipulator.getMass(f, MolecularFormulaManipulator.MonoIsotopic),
                comp.toString(), unsat, logP == null || logP.isNaN() ? null : logP, tpsa == null || tpsa.isNaN() ? null : tpsa);
    }

    // ---- isomers and checks --------------------------------------------------------------------

    private static final String PLACE = "molboard.place";

    /** Tautomers of one molecule, the drawn form left out; laid out like the original where possible. */
    static List<Page> tautomers(IAtomContainer m) throws Exception {
        if (m.isEmpty()) return List.of();
        IAtomContainer c = m.clone();
        AtomContainerManipulator.percieveAtomTypesAndConfigureAtoms(c);
        for (int i = 0; i < c.getAtomCount(); i++) c.getAtom(i).setProperty(PLACE, i);
        // The generator moves double bonds but not the configurations on them, so it gets none and they are put back afterwards.
        c.setStereoElements(List.of());
        String self = smiles(c.clone());
        Map<String, IAtomContainer> found = new LinkedHashMap<>();
        for (int mode : new int[]{0, org.openscience.cdk.tautomers.InChITautomerGenerator.KETO_ENOL}) {
            if (tooMany(c, mode != 0)) continue;
            for (IAtomContainer t : new org.openscience.cdk.tautomers.InChITautomerGenerator(mode).getTautomers(c.clone())) {
                configure(t, m);
                found.putIfAbsent(smiles(t.clone()), t);
            }
        }
        shifts(c, m, found); // the generator knows only some of the keto and enol forms
        List<Page> out = new ArrayList<>();
        for (Map.Entry<String, IAtomContainer> e : found.entrySet()) {
            e.getValue().setStereoElements(List.of());
            if (smiles(e.getValue()).equals(self)) continue; // the drawn one
            out.add(fromSmiles(e.getKey()));
            if (out.size() == 200) break;
        }
        return out;
    }

    /** The generator tries every placement of the mobile hydrogens, which would take it hours for sugars or longer peptides. */
    private static boolean tooMany(IAtomContainer c, boolean ketoEnol) throws Exception {
        var options = new io.github.dan2097.jnainchi.InchiOptions.InchiOptionsBuilder();
        if (ketoEnol) options.withFlag(io.github.dan2097.jnainchi.InchiFlag.KET, io.github.dan2097.jnainchi.InchiFlag.OneFiveT);
        String inchi = InChIGeneratorFactory.getInstance().getInChIGenerator(c.clone(), options.build()).getInchi();
        if (inchi == null) return true;
        int hydrogens = 0, places = 0;
        // groups like (H2,4,6): two hydrogens shared by the atoms 4 and 6
        var g = java.util.regex.Pattern.compile("\\(H(\\d*)-?((?:,\\d+)+)\\)").matcher(inchi);
        while (g.find()) {
            hydrogens += g.group(1).isEmpty() ? 1 : Integer.parseInt(g.group(1));
            places += (int) g.group(2).chars().filter(x -> x == ',').count();
        }
        double[] ways = new double[hydrogens + 1]; // of placing so many hydrogens, two on an atom at most
        ways[0] = 1;
        for (int i = 0; i < places; i++)
            for (int h = hydrogens; h > 0; h--) ways[h] += ways[h - 1] + (h > 1 ? ways[h - 2] : 0);
        return Arrays.stream(ways).sum() > 7000;
    }

    /**
     * Tautomers found by moving one hydrogen at a time, H–X–Y=Z to X=Y–Z–H or, along conjugated bonds, H–X–Y=V–W=Z to X=Y–V=W–Z–H.
     * At least one end is not carbon.
     */
    private static void shifts(IAtomContainer start, IAtomContainer original, Map<String, IAtomContainer> found) throws Exception {
        Deque<IAtomContainer> open = new ArrayDeque<>(List.of(start));
        Set<String> seen = new HashSet<>(Set.of(smiles(start.clone())));
        while (!open.isEmpty() && found.size() <= 200) {
            IAtomContainer c = open.poll(), flags = c.clone();
            new Aromaticity(ElectronDonation.daylight(), Cycles.or(Cycles.all(6), Cycles.relevant())).apply(flags);
            for (List<IBond> way : ways(c, flags)) {
                IAtomContainer t = c.clone();
                for (IBond b : way) t.getBond(b.getIndex()).setOrder(b.getOrder() == IBond.Order.DOUBLE ? IBond.Order.SINGLE : IBond.Order.DOUBLE);
                IAtom from = t.getAtom(end(way.get(0), way.get(1)).getIndex()), to = t.getAtom(end(way.getLast(), way.get(way.size() - 2)).getIndex());
                from.setImplicitHydrogenCount(from.getImplicitHydrogenCount() - 1);
                to.setImplicitHydrogenCount(to.getImplicitHydrogenCount() + 1);
                if (!seen.add(smiles(t.clone()))) continue;
                open.add(t);
                IAtomContainer done = t.clone();
                configure(done, original);
                found.putIfAbsent(smiles(done.clone()), done);
            }
        }
    }

    /** The atom of a bond which the neighbouring bond of a chain does not share. */
    private static IAtom end(IBond b, IBond next) {
        return next.contains(b.getBegin()) ? b.getEnd() : b.getBegin();
    }

    /** Chains of bonds along which a hydrogen can move, from the atom that has it to the one that gets it. */
    private static List<List<IBond>> ways(IAtomContainer c, IAtomContainer flags) {
        List<List<IBond>> l = new ArrayList<>();
        for (IAtom x : c.atoms()) {
            if (!movable(x) || x.getImplicitHydrogenCount() == 0) continue;
            boolean saturated = true, carbon = x.getAtomicNumber() == IElement.C;
            for (IBond b : x.bonds()) saturated &= b.getOrder() == IBond.Order.SINGLE;
            if (!saturated) continue;
            for (IBond e : x.bonds()) {
                IAtom y = e.getOther(x);
                if (y.getAtomicNumber() != IElement.C) continue;
                for (IBond d : y.bonds()) {
                    if (d.getOrder() != IBond.Order.DOUBLE) continue;
                    IAtom v = d.getOther(y);
                    if (!movable(v)) continue;
                    boolean ring = flags.getBond(d.getIndex()).isAromatic(), toCarbon = v.getAtomicNumber() == IElement.C;
                    if (!(carbon && (toCarbon || acid(y, v))) && !(toCarbon && ring)) l.add(List.of(e, d));
                    for (IBond f : v.bonds()) {
                        IAtom w = f.getOther(v);
                        if (f == d || f.getOrder() != IBond.Order.SINGLE || w == x || w.getAtomicNumber() != IElement.C) continue;
                        for (IBond g : w.bonds()) {
                            IAtom z = g.getOther(w);
                            if (g.getOrder() != IBond.Order.DOUBLE || z == x || z == y || !movable(z)) continue;
                            boolean ring2 = flags.getBond(g.getIndex()).isAromatic(), toCarbon2 = z.getAtomicNumber() == IElement.C;
                            if (carbon && (toCarbon2 || acid(w, z))) continue;
                            if ((ring || ring2) && !(ring && ring2 && !toCarbon2)) continue; // keeps aromatic rings
                            l.add(List.of(e, d, f, g));
                        }
                    }
                }
            }
        }
        return l;
    }

    /** Is this the carbon of an acid, ester or amide? These hardly form enols. */
    private static boolean acid(IAtom y, IAtom z) {
        for (IBond b : y.bonds()) if (b.getOther(y) != z && b.getOther(y).getAtomicNumber() != IElement.C && b.getOther(y).getAtomicNumber() != IElement.H) return true;
        return false;
    }

    private static boolean movable(IAtom a) {
        return a.getFormalCharge() == 0 && switch (a.getAtomicNumber()) {
            case IElement.C, IElement.N, IElement.O, IElement.S -> true;
            default -> false;
        };
    }

    /** Gives a tautomer the configurations of the drawn molecule which the moved hydrogens and bonds left alone. */
    private static void configure(IAtomContainer t, IAtomContainer original) {
        IAtom[] at = new IAtom[original.getAtomCount()];
        for (IAtom a : t.atoms()) if (a.getProperty(PLACE) instanceof Integer i) at[i] = a;
        Map<IAtom, IAtom> am = new HashMap<>();
        Map<IBond, IBond> bm = new HashMap<>();
        for (IAtom a : original.atoms()) if (at[a.getIndex()] != null) am.put(a, at[a.getIndex()]);
        for (IBond b : original.bonds()) {
            IAtom x = am.get(b.getBegin()), y = am.get(b.getEnd());
            IBond n = x == null || y == null ? null : t.getBond(x, y);
            if (n != null) bm.put(b, n);
        }
        List<IStereoElement> kept = new ArrayList<>();
        for (IStereoElement<?, ?> e : original.stereoElements()) {
            List<IAtom> ends = e.getFocus() instanceof IBond b ? List.of(b.getBegin(), b.getEnd()) : e.getFocus() instanceof IAtom a ? List.of(a) : List.of();
            boolean same = !ends.isEmpty();
            for (IAtom a : ends) {
                same &= am.containsKey(a) && Objects.equals(a.getImplicitHydrogenCount(), am.get(a).getImplicitHydrogenCount());
                for (IBond b : a.bonds()) same &= bm.containsKey(b) && b.getOrder() == bm.get(b).getOrder();
            }
            if (same) kept.add(e.map(am, bm));
        }
        t.setStereoElements(kept);
    }

    private record Center(int index, boolean bond) {}

    /** Stereocentres and double bonds whose configuration is not drawn. */
    private static List<Center> undefined(IAtomContainer m) {
        Set<IChemObject> known = new HashSet<>();
        for (IStereoElement<?, ?> e : m.stereoElements()) known.add(e.getFocus());
        var s = org.openscience.cdk.stereo.Stereocenters.of(m);
        List<Center> l = new ArrayList<>();
        for (int i = 0; i < m.getAtomCount(); i++)
            if (s.isStereocenter(i) && s.elementType(i) == org.openscience.cdk.stereo.Stereocenters.Type.Tetracoordinate && !known.contains(m.getAtom(i))) l.add(new Center(i, false));
        Cycles.markRingAtomsAndBonds(m);
        for (int i = 0; i < m.getBondCount(); i++) {
            IBond b = m.getBond(i);
            if (b.getOrder() == IBond.Order.DOUBLE && !b.isInRing() && !known.contains(b) && s.isStereocenter(b.getBegin().getIndex()) && s.isStereocenter(b.getEnd().getIndex())
                    && b.getBegin().getBondCount() > 1 && b.getEnd().getBondCount() > 1) l.add(new Center(i, true));
        }
        return l;
    }

    /** All configurations of the centres that are not defined in the drawing. */
    static List<Page> stereoisomers(IAtomContainer m) throws Exception {
        List<Center> open = undefined(m);
        if (open.isEmpty()) return List.of();
        if (open.size() > 7) throw new CDKException("There are " + open.size() + " undefined stereocentres; define some of them first.");
        Set<String> found = new LinkedHashSet<>();
        for (int k = 0; k < 1 << open.size(); k++) {
            List<IStereoElement> l = new ArrayList<>();
            m.stereoElements().forEach(l::add);
            for (int i = 0; i < open.size(); i++) {
                Center c = open.get(i);
                boolean first = (k >> i & 1) == 0;
                if (c.bond) {
                    IBond b = m.getBond(c.index);
                    l.add(new org.openscience.cdk.stereo.DoubleBondStereochemistry(b, new IBond[]{side(b, b.getBegin()), side(b, b.getEnd())},
                            first ? IDoubleBondStereochemistry.Conformation.OPPOSITE : IDoubleBondStereochemistry.Conformation.TOGETHER));
                } else {
                    IAtom a = m.getAtom(c.index);
                    List<IAtom> n = new ArrayList<>();
                    for (IBond b : a.bonds()) n.add(b.getOther(a));
                    if (n.size() == 3) n.add(a);
                    if (n.size() != 4) continue;
                    l.add(new org.openscience.cdk.stereo.TetrahedralChirality(a, n.toArray(new IAtom[0]),
                            first ? ITetrahedralChirality.Stereo.CLOCKWISE : ITetrahedralChirality.Stereo.ANTI_CLOCKWISE));
                }
            }
            IAtomContainer x = m.clone();
            Map<IAtom, IAtom> am = new HashMap<>();
            Map<IBond, IBond> bm = new HashMap<>();
            for (int i = 0; i < m.getAtomCount(); i++) am.put(m.getAtom(i), x.getAtom(i));
            for (int i = 0; i < m.getBondCount(); i++) bm.put(m.getBond(i), x.getBond(i));
            List<IStereoElement> y = new ArrayList<>();
            for (IStereoElement<?, ?> e : l) y.add(e.map(am, bm));
            x.setStereoElements(y);
            found.add(smiles(x));
        }
        List<Page> out = new ArrayList<>();
        for (String s : found) out.add(fromSmiles(s));
        return out;
    }

    private static IBond side(IBond b, IAtom end) {
        for (IBond o : end.bonds()) if (o != b && !o.equals(b)) return o;
        throw new IllegalStateException();
    }

    /** Problems found in the drawing, in words. The atoms concerned are added to where. */
    static List<String> check(Page p, Collection<Atom> which, Collection<Atom> where) {
        List<String> out = new ArrayList<>();
        for (Atom a : which) {
            if (a.group != null) continue;
            String at = a.sym + (a.number.isEmpty() ? "" : " " + a.number);
            if (Elements.overloaded(a)) out.add(at + ": too many bonds");
            else if (a.label && !Labels.known(a) && !Search.isQuery(a.sym)) out.add("\"" + a.sym + "\": label without a known structure");
            else continue;
            where.add(a);
        }
        for (int i = 0; i < p.atoms.size(); i++)
            for (int k = i + 1; k < p.atoms.size() && p.atoms.size() < 3000; k++) {
                Atom a = p.atoms.get(i), b = p.atoms.get(k);
                if (a.group != null || b.group != null || a.dist(b.x, b.y) > Look.of(a).bond * 0.15) continue;
                out.add(a.sym + " and " + b.sym + ": two atoms on top of each other");
                where.add(a);
                where.add(b);
            }
        for (List<Atom> c : p.components(which)) {
            int q = c.stream().mapToInt(Elements::charge).sum();
            if (q != 0 && p.components(which).size() == 1) out.add("Total charge is " + (q > 0 ? "+" : "\u2212") + Math.abs(q));
            try {
                Page x = isolate(p, c);
                if (x.atoms.size() != c.size()) continue;
                IAtomContainer m = toCdk(x);
                List<Center> open = undefined(m);
                if (open.isEmpty()) continue;
                out.add(open.size() + (open.size() == 1 ? " stereocentre without" : " stereocentres without") + " a drawn configuration");
                for (Center o : open) {
                    if (!o.bond) where.add(c.get(o.index));
                    else where.addAll(List.of(c.get(m.getBond(o.index).getBegin().getIndex()), c.get(m.getBond(o.index).getEnd().getIndex())));
                }
            } catch (CDKException | RuntimeException e) {
                // labels were reported above
            }
        }
        return out;
    }
}
