package molboard;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Group abbreviations usable as atom labels. The SMILES start with the attachment point "*". */
final class Labels {
    static final Map<String, String> SMILES = new LinkedHashMap<>();
    private static final Pattern TOKEN = Pattern.compile("[A-Z][a-z]?\\d*");
    /** Labels made of these stay readable in the written order. */
    private static final Pattern FORMULA = Pattern.compile("(?:[A-Z][a-z]?\\d*)+");

    static {
        String[] t = {
            "CH3", "*C", "Me", "*C", "Et", "*CC", "Pr", "*CCC", "i-Pr", "*C(C)C", "Bu", "*CCCC", "i-Bu", "*CC(C)C",
            "s-Bu", "*C(C)CC", "t-Bu", "*C(C)(C)C", "Ph", "*c1ccccc1", "Bn", "*Cc1ccccc1", "Cy", "*C1CCCCC1",
            "OH", "*O", "OMe", "*OC", "OCH3", "*OC", "OEt", "*OCC", "OPh", "*Oc1ccccc1", "OAc", "*OC(=O)C",
            "CHO", "*C=O", "COOH", "*C(=O)O", "CO2H", "*C(=O)O", "COOMe", "*C(=O)OC", "CO2Me", "*C(=O)OC",
            "COOEt", "*C(=O)OCC", "CO2Et", "*C(=O)OCC", "COCH3", "*C(=O)C", "Ac", "*C(=O)C", "Bz", "*C(=O)c1ccccc1",
            "COPh", "*C(=O)c1ccccc1", "COCl", "*C(=O)Cl", "CONH2", "*C(=O)N", "CN", "*C#N", "NC", "*[N+]#[C-]",
            "NH2", "*N", "NHMe", "*NC", "NMe2", "*N(C)C", "NEt2", "*N(CC)CC", "NHAc", "*NC(=O)C", "NO2", "*[N+](=O)[O-]",
            "NO", "*N=O", "N3", "*N=[N+]=[N-]", "NCO", "*N=C=O", "NCS", "*N=C=S", "SCN", "*SC#N",
            "SH", "*S", "SMe", "*SC", "SO3H", "*S(=O)(=O)O", "SO2Cl", "*S(=O)(=O)Cl", "SO2NH2", "*S(=O)(=O)N",
            "SO2Me", "*S(=O)(=O)C", "Ms", "*S(=O)(=O)C", "Ts", "*S(=O)(=O)c1ccc(C)cc1", "OTs", "*OS(=O)(=O)c1ccc(C)cc1",
            "OTf", "*OS(=O)(=O)C(F)(F)F", "CF3", "*C(F)(F)F", "CCl3", "*C(Cl)(Cl)Cl", "CH2OH", "*CO", "CH2Cl", "*CCl",
            "CH2Br", "*CBr", "PO3H2", "*P(=O)(O)O", "OPO3H2", "*OP(=O)(O)O", "PPh2", "*P(c1ccccc1)c1ccccc1",
            "Boc", "*C(=O)OC(C)(C)C", "Cbz", "*C(=O)OCc1ccccc1", "Fmoc", "*C(=O)OCC1c2ccccc2-c2ccccc12",
            "TMS", "*[Si](C)(C)C", "SiMe3", "*[Si](C)(C)C", "TBS", "*[Si](C)(C)C(C)(C)C", "B(OH)2", "*B(O)O",
            "MgBr", "*[Mg]Br", "MgCl", "*[Mg]Cl", "Li", "*[Li]"};
        for (int i = 0; i < t.length; i += 2) SMILES.put(t[i], t[i + 1]);
        SMILES.remove("Li"); // plain element
    }

    /** The label as written when its attachment point faces right: COOH becomes HOOC. */
    static String reversed(String s) {
        if (SMILES.containsKey(s) && s.length() == 2 && Character.isLowerCase(s.charAt(1))) return s;
        if (Set.of("Boc", "Cbz", "Fmoc", "TMS", "TBS").contains(s) || !FORMULA.matcher(s).matches()) return s;
        List<String> tok = new ArrayList<>();
        Matcher m = TOKEN.matcher(s);
        while (m.find()) tok.add(m.group());
        Collections.reverse(tok);
        return String.join("", tok);
    }

    private static final Pattern R_GROUP = Pattern.compile("(R|X|Y|Z|Ar)(\\d+)");

    /** Text to draw for a label: the number of an R group is a superscript, digits elsewhere are subscripts. */
    static String markup(String s) {
        Matcher m = R_GROUP.matcher(s);
        return m.matches() ? m.group(1) + "^{" + m.group(2) + "}" : s;
    }

    /** Length in characters of the token the bond attaches to. */
    static int headLength(String s) {
        Matcher m = TOKEN.matcher(s);
        if (FORMULA.matcher(s).matches() && m.find()) return m.group().replaceAll("\\d", "").length();
        return Math.min(1, s.length());
    }

    static boolean known(Atom a) {
        return SMILES.containsKey(a.sym) || Sequence.CODES.containsKey(a.sym);
    }

    /** Replaces the given label atoms by explicit structure; returns how many could be expanded. */
    static int expand(Page p, Collection<Atom> which) {
        int n = 0;
        for (Atom a : List.copyOf(which)) {
            if (a.label && Sequence.expand(p, a)) {
                n++;
                continue;
            }
            String smi = a.label ? SMILES.get(a.sym) : null;
            if (smi == null || a.bonds.size() > 1) continue;
            Template t = Template.fromSmiles(a.sym, smi);
            double dir = a.bonds.isEmpty() ? 0 : Math.atan2(a.y - a.bonds.get(0).other(a).y, a.x - a.bonds.get(0).other(a).x);
            double len = a.bonds.isEmpty() ? Look.base.bond : a.bonds.get(0).length();
            Page f = t.placed(a.x, a.y, dir, len, false);
            Atom head = f.atoms.get(t.attach);
            a.copyChemistry(head);
            Map<Atom, Atom> m = p.append(f, false);
            m.get(head).x = a.x;
            m.get(head).y = a.y;
            p.merge(m.get(head), a);
            n++;
        }
        return n;
    }
}
