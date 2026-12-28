package molboard;

import java.util.LinkedHashMap;
import java.util.Map;

/** Built-in structure templates by category: name, SMILES. */
final class Library {
    static final Map<String, Map<String, String>> ALL = new LinkedHashMap<>();

    private static void add(String category, String... t) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 0; i < t.length; i += 2) m.put(t[i], t[i + 1]);
        ALL.put(category, m);
    }

    static {
        add("Rings", "Cyclopropane", "C1CC1", "Cyclobutane", "C1CCC1", "Cyclopentane", "C1CCCC1", "Cyclohexane", "C1CCCCC1",
                "Cycloheptane", "C1CCCCCC1", "Cyclooctane", "C1CCCCCCC1", "Cyclopentadiene", "C1C=CC=C1", "Cyclohexene", "C1CCC=CC1",
                "Decalin", "C1CCC2CCCCC2C1", "Indane", "C1Cc2ccccc2C1", "Norbornane", "C1CC2CCC1C2", "Adamantane", "C1C2CC3CC1CC(C2)C3");
        add("Aromatics", "Benzene", "c1ccccc1", "Toluene", "Cc1ccccc1", "Phenol", "Oc1ccccc1", "Aniline", "Nc1ccccc1",
                "Naphthalene", "c1ccc2ccccc2c1", "Anthracene", "c1ccc2cc3ccccc3cc2c1", "Phenanthrene", "c1ccc2c(c1)ccc1ccccc12",
                "Pyrene", "c1cc2ccc3cccc4ccc(c1)c2c34", "Biphenyl", "c1ccc(cc1)-c1ccccc1", "Fluorene", "C1c2ccccc2-c2ccccc12",
                "Azulene", "c1ccc2cccc2cc1", "1,4-Benzoquinone", "O=C1C=CC(=O)C=C1");
        add("Heterocycles", "Pyridine", "c1ccncc1", "Pyrrole", "c1cc[nH]c1", "Furan", "c1ccoc1", "Thiophene", "c1ccsc1",
                "Imidazole", "c1c[nH]cn1", "Pyrazole", "c1cn[nH]c1", "Oxazole", "c1cocn1", "Thiazole", "c1cscn1", "Pyrimidine", "c1cncnc1",
                "Pyrazine", "c1cnccn1", "Indole", "c1ccc2[nH]ccc2c1", "Quinoline", "c1ccc2ncccc2c1", "Isoquinoline", "c1ccc2cnccc2c1",
                "Purine", "c1ncc2nc[nH]c2n1", "Piperidine", "C1CCNCC1", "Piperazine", "C1CNCCN1", "Morpholine", "C1COCCN1",
                "Pyrrolidine", "C1CCNC1", "Tetrahydrofuran", "C1CCOC1", "1,4-Dioxane", "C1COCCO1");
        add("Amino acids", "Glycine", "NCC(=O)O", "L-Alanine", "C[C@H](N)C(=O)O", "L-Valine", "CC(C)[C@H](N)C(=O)O",
                "L-Leucine", "CC(C)C[C@H](N)C(=O)O", "L-Isoleucine", "CC[C@H](C)[C@H](N)C(=O)O", "L-Serine", "OC[C@H](N)C(=O)O",
                "L-Threonine", "C[C@@H](O)[C@H](N)C(=O)O", "L-Cysteine", "SC[C@H](N)C(=O)O", "L-Methionine", "CSCC[C@H](N)C(=O)O",
                "L-Proline", "OC(=O)[C@@H]1CCCN1", "L-Phenylalanine", "N[C@@H](Cc1ccccc1)C(=O)O", "L-Tyrosine", "N[C@@H](Cc1ccc(O)cc1)C(=O)O",
                "L-Tryptophan", "N[C@@H](Cc1c[nH]c2ccccc12)C(=O)O", "L-Aspartic acid", "N[C@@H](CC(=O)O)C(=O)O",
                "L-Glutamic acid", "N[C@@H](CCC(=O)O)C(=O)O", "L-Asparagine", "N[C@@H](CC(N)=O)C(=O)O", "L-Glutamine", "N[C@@H](CCC(N)=O)C(=O)O",
                "L-Lysine", "NCCCC[C@H](N)C(=O)O", "L-Arginine", "N[C@@H](CCCNC(N)=N)C(=O)O", "L-Histidine", "N[C@@H](Cc1c[nH]cn1)C(=O)O");
        add("Sugars & nucleobases", "D-Glucopyranose", "OC[C@H]1OC(O)[C@H](O)[C@@H](O)[C@@H]1O", "D-Galactopyranose", "OC[C@H]1OC(O)[C@H](O)[C@@H](O)[C@H]1O",
                "D-Mannopyranose", "OC[C@H]1OC(O)[C@@H](O)[C@@H](O)[C@@H]1O", "D-Ribofuranose", "OC[C@H]1OC(O)[C@H](O)[C@@H]1O",
                "2-Deoxy-D-ribofuranose", "OC[C@H]1OC(O)C[C@@H]1O", "D-Fructofuranose", "OC[C@H]1OC(O)(CO)[C@@H](O)[C@@H]1O",
                "Adenine", "Nc1ncnc2[nH]cnc12", "Guanine", "Nc1nc2[nH]cnc2c(=O)[nH]1", "Cytosine", "Nc1cc[nH]c(=O)n1", "Thymine", "Cc1c[nH]c(=O)[nH]c1=O",
                "Uracil", "O=c1cc[nH]c(=O)[nH]1", "Adenosine", "Nc1ncnc2n(cnc12)[C@@H]1O[C@H](CO)[C@@H](O)[C@H]1O");
        add("Natural & drugs", "Caffeine", "Cn1cnc2c1c(=O)n(C)c(=O)n2C", "Nicotine", "CN1CCC[C@H]1c1cccnc1", "Aspirin", "CC(=O)Oc1ccccc1C(=O)O",
                "Paracetamol", "CC(=O)Nc1ccc(O)cc1", "Ibuprofen", "CC(C)Cc1ccc(cc1)C(C)C(=O)O", "Citric acid", "OC(=O)CC(O)(CC(=O)O)C(=O)O",
                "Ascorbic acid", "OC[C@H](O)[C@H]1OC(=O)C(O)=C1O", "Dopamine", "NCCc1ccc(O)c(O)c1", "Serotonin", "NCCc1c[nH]c2ccc(O)cc12",
                "Cholesterol", "CC(C)CCC[C@@H](C)[C@H]1CC[C@H]2[C@@H]3CC=C4C[C@@H](O)CC[C@]4(C)[C@H]3CC[C@]12C",
                "Testosterone", "C[C@]12CC[C@H]3[C@@H](CCC4=CC(=O)CC[C@]34C)[C@@H]1CC[C@@H]2O", "Menthol", "CC(C)[C@@H]1CC[C@@H](C)C[C@H]1O",
                "Camphor", "CC1(C)C2CCC1(C)C(=O)C2", "Vanillin", "COc1cc(C=O)ccc1O", "Limonene", "CC(=C)C1CCC(C)=CC1");
        add("Reagents & solvents", "Methanol", "CO", "Ethanol", "CCO", "Acetone", "CC(C)=O", "Acetic acid", "CC(=O)O", "Acetic anhydride", "CC(=O)OC(C)=O",
                "Ethyl acetate", "CCOC(C)=O", "Diethyl ether", "CCOCC", "DMF", "CN(C)C=O", "DMSO", "CS(C)=O", "Acetonitrile", "CC#N",
                "Dichloromethane", "ClCCl", "Chloroform", "ClC(Cl)Cl", "Triethylamine", "CCN(CC)CC", "DBU", "C1CCC2=NCCCN2CC1",
                "DMAP", "CN(C)c1ccncc1", "DCC", "C1CCCCC1N=C=NC1CCCCC1", "Triphenylphosphine", "c1ccc(cc1)P(c1ccccc1)c1ccccc1",
                "Sulfuric acid", "OS(=O)(=O)O", "Phosphoric acid", "OP(=O)(O)O", "Thionyl chloride", "ClS(Cl)=O", "18-Crown-6", "C1COCCOCCOCCOCCOCCO1");
    }
}
