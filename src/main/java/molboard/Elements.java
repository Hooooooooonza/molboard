package molboard;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/** The periodic table and the valence rules. */
final class Elements {
    record Info(int z, String sym, String name, double mass, int ion) {
        /** Column 1-18; lanthanides and actinides are laid out in rows 9 and 10. */
        int col() {
            if (z == 1) return 1;
            if (z == 2) return 18;
            if (z <= 10) return z <= 4 ? z - 2 : z + 8;
            if (z <= 18) return z <= 12 ? z - 10 : z;
            if (z <= 36) return z - 18;
            if (z <= 54) return z - 36;
            int base = z <= 86 ? 54 : 86, n = z - base;
            if (n <= 2) return n;
            if (n <= 17) return n;
            return n - 14;
        }

        int row() {
            if (z <= 2) return 1;
            if (z <= 10) return 2;
            if (z <= 18) return 3;
            if (z <= 36) return 4;
            if (z <= 54) return 5;
            int base = z <= 86 ? 54 : 86, n = z - base, r = z <= 86 ? 6 : 7;
            return n >= 3 && n <= 17 ? r + 3 : r;
        }

        /** "metal", "metalloid", "nonmetal", "halogen" or "noble". */
        String family() {
            if (NOBLE.contains(sym)) return "noble";
            if (HALOGEN.contains(sym)) return "halogen";
            if (Set.of("B", "Si", "Ge", "As", "Sb", "Te").contains(sym)) return "metalloid";
            if (Set.of("H", "C", "N", "O", "P", "S", "Se").contains(sym)) return "nonmetal";
            return "metal";
        }
    }

    private static final Set<String> NOBLE = Set.of("He", "Ne", "Ar", "Kr", "Xe", "Rn", "Og");
    private static final Set<String> HALOGEN = Set.of("F", "Cl", "Br", "I", "At", "Ts");

    /** symbol, name, atomic mass, charge of the common cation */
    private static final String DATA = "H Hydrogen 1.008 0|He Helium 4.0026 0|Li Lithium 6.94 1|Be Beryllium 9.0122 2|B Boron 10.81 0|C Carbon 12.011 0" + "|"
            + "N Nitrogen 14.007 0|O Oxygen 15.999 0|F Fluorine 18.998 0|Ne Neon 20.180 0|Na Sodium 22.990 1|Mg Magnesium 24.305 2" + "|"
            + "Al Aluminium 26.982 3|Si Silicon 28.085 0|P Phosphorus 30.974 0|S Sulfur 32.06 0|Cl Chlorine 35.45 0|Ar Argon 39.95 0" + "|"
            + "K Potassium 39.098 1|Ca Calcium 40.078 2|Sc Scandium 44.956 3|Ti Titanium 47.867 4|V Vanadium 50.942 5|Cr Chromium 51.996 3" + "|"
            + "Mn Manganese 54.938 2|Fe Iron 55.845 3|Co Cobalt 58.933 2|Ni Nickel 58.693 2|Cu Copper 63.546 2|Zn Zinc 65.38 2" + "|"
            + "Ga Gallium 69.723 3|Ge Germanium 72.630 0|As Arsenic 74.922 0|Se Selenium 78.971 0|Br Bromine 79.904 0|Kr Krypton 83.798 0" + "|"
            + "Rb Rubidium 85.468 1|Sr Strontium 87.62 2|Y Yttrium 88.906 3|Zr Zirconium 91.224 4|Nb Niobium 92.906 5|Mo Molybdenum 95.95 6" + "|"
            + "Tc Technetium 98 7|Ru Ruthenium 101.07 3|Rh Rhodium 102.91 3|Pd Palladium 106.42 2|Ag Silver 107.87 1|Cd Cadmium 112.41 2" + "|"
            + "In Indium 114.82 3|Sn Tin 118.71 4|Sb Antimony 121.76 3|Te Tellurium 127.60 0|I Iodine 126.90 0|Xe Xenon 131.29 0" + "|"
            + "Cs Caesium 132.91 1|Ba Barium 137.33 2|La Lanthanum 138.91 3|Ce Cerium 140.12 3|Pr Praseodymium 140.91 3|Nd Neodymium 144.24 3" + "|"
            + "Pm Promethium 145 3|Sm Samarium 150.36 3|Eu Europium 151.96 3|Gd Gadolinium 157.25 3|Tb Terbium 158.93 3|Dy Dysprosium 162.50 3" + "|"
            + "Ho Holmium 164.93 3|Er Erbium 167.26 3|Tm Thulium 168.93 3|Yb Ytterbium 173.05 3|Lu Lutetium 174.97 3|Hf Hafnium 178.49 4" + "|"
            + "Ta Tantalum 180.95 5|W Tungsten 183.84 6|Re Rhenium 186.21 7|Os Osmium 190.23 4|Ir Iridium 192.22 3|Pt Platinum 195.08 2" + "|"
            + "Au Gold 196.97 3|Hg Mercury 200.59 2|Tl Thallium 204.38 1|Pb Lead 207.2 2|Bi Bismuth 208.98 3|Po Polonium 209 4" + "|"
            + "At Astatine 210 0|Rn Radon 222 0|Fr Francium 223 1|Ra Radium 226 2|Ac Actinium 227 3|Th Thorium 232.04 4" + "|"
            + "Pa Protactinium 231.04 5|U Uranium 238.03 6|Np Neptunium 237 5|Pu Plutonium 244 4|Am Americium 243 3|Cm Curium 247 3" + "|"
            + "Bk Berkelium 247 3|Cf Californium 251 3|Es Einsteinium 252 3|Fm Fermium 257 3|Md Mendelevium 258 3|No Nobelium 259 2" + "|"
            + "Lr Lawrencium 262 3|Rf Rutherfordium 267 4|Db Dubnium 268 5|Sg Seaborgium 269 6|Bh Bohrium 270 7|Hs Hassium 277 8" + "|"
            + "Mt Meitnerium 278 0|Ds Darmstadtium 281 0|Rg Roentgenium 282 0|Cn Copernicium 285 2|Nh Nihonium 286 1|Fl Flerovium 289 2" + "|"
            + "Mc Moscovium 290 1|Lv Livermorium 293 2|Ts Tennessine 294 0|Og Oganesson 294 0";

    static final Map<String, Info> ALL = new LinkedHashMap<>();

    private static final Map<String, int[]> VALENCE = Map.ofEntries(
            Map.entry("H", new int[]{1}), Map.entry("B", new int[]{3}), Map.entry("C", new int[]{4}),
            Map.entry("Si", new int[]{4}), Map.entry("Ge", new int[]{4}), Map.entry("N", new int[]{3, 5}),
            Map.entry("P", new int[]{3, 5}), Map.entry("As", new int[]{3, 5}), Map.entry("O", new int[]{2}),
            Map.entry("S", new int[]{2, 4, 6}), Map.entry("Se", new int[]{2, 4, 6}), Map.entry("Te", new int[]{2, 4, 6}),
            Map.entry("F", new int[]{1}), Map.entry("Cl", new int[]{1, 3, 5, 7}), Map.entry("Br", new int[]{1, 3, 5, 7}),
            Map.entry("I", new int[]{1, 3, 5, 7}), Map.entry("At", new int[]{1, 3, 5, 7}),
            Map.entry("He", new int[]{0}), Map.entry("Ne", new int[]{0}), Map.entry("Ar", new int[]{0}),
            Map.entry("Kr", new int[]{0, 2}), Map.entry("Xe", new int[]{0, 2, 4, 6, 8}), Map.entry("Rn", new int[]{0, 2}));

    static {
        int z = 0;
        for (String e : DATA.split("\\|")) {
            String[] f = e.split(" ");
            ALL.put(f[0], new Info(++z, f[0], f[1], Double.parseDouble(f[2]), Integer.parseInt(f[3])));
        }
    }

    static boolean isElement(String s) {
        return ALL.containsKey(s) || s.equals("D") || s.equals("T");
    }

    static int commonIon(String s) {
        Info i = ALL.get(s);
        return i == null ? 0 : i.ion;
    }

    static int bondSum(Atom a) {
        int s = 0, deloc = 0;
        for (Bond b : a.bonds)
            if (b.style == Bond.Style.DELOC) deloc++;
            else s += b.valence();
        // One and a half bonds each: two of them take three valences, a single one is counted as double.
        return s + (deloc == 1 ? 2 : deloc * 3 / 2);
    }

    /** Charge to display: free metal ions are neutralised by the bonds they form. */
    static int charge(Atom a) {
        return a.autoIon ? Math.max(0, a.charge - bondSum(a)) : a.charge;
    }

    /** Hydrogens carried implicitly by the atom. */
    static int hydrogens(Atom a) {
        if (a.label) return 0;
        if (a.hydrogens >= 0) return a.hydrogens;
        return Math.max(0, free(a));
    }

    /** Is the number of bonds chemically impossible? Metals and labels are never judged. */
    static boolean overloaded(Atom a) {
        return !a.label && VALENCE.containsKey(key(a)) && free(a) < 0;
    }

    private static String key(Atom a) {
        return a.sym.equals("D") || a.sym.equals("T") ? "H" : a.sym;
    }

    /** Unused valence, or -1 when no allowed valence is high enough. */
    private static int free(Atom a) {
        String s = key(a);
        int[] vals = VALENCE.get(s);
        if (vals == null) return 0;
        int q = charge(a), used = bondSum(a) + (a.radical == 0 ? 0 : a.radical == 1 ? 1 : 2);
        if (a.hydrogens > 0) used += a.hydrogens;
        if (q == 0) return fit(vals, 0, used);
        if (s.equals("C") || s.equals("Si") || s.equals("Ge") || s.equals("H")) return fit(vals, -Math.abs(q), used);
        if (s.equals("B")) return fit(vals, -q, used);
        if (s.equals("N")) return fit(new int[]{3}, q, used);
        int r = fit(vals, q, used);
        // Hypervalent anions such as hexafluorophosphate.
        if (r < 0 && q < 0 && used == vals[vals.length - 1] - q && !s.equals("O") && !s.equals("F")) return 0;
        return r;
    }

    private static int fit(int[] vals, int shift, int used) {
        for (int v : vals) if (v + shift >= used && v + shift >= 0) return v + shift - used;
        return used == 0 ? 0 : -1;
    }
}
