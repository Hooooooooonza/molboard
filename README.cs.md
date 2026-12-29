# MolBoard

[English](README.md)

Editor chemických struktur v Javě pro Windows a Linux. Rozmístění nástrojů a ovládání myší je blízké tomu, na co jsou zvyklí uživatelé ChemSketche; program, ikony i formát souborů jsou vlastní.

![Okno MolBoardu](docs/screenshot.png)

## Spuštění

Hotový balíček ze stránky **Releases** má vlastní Javu, nic dalšího nepotřebuje:

- **Windows** – rozbalte `MolBoard-windows-x64.zip` a spusťte `MolBoard.exe`. Program není podepsaný, takže SmartScreen může při prvním spuštění varovat (Další informace → Přesto spustit).
- **Linux** – rozbalte `MolBoard-linux-x64.tar.gz` a spusťte `MolBoard/bin/MolBoard`.

Ze zdrojového kódu, s JDK 21 nebo novějším a Mavenem:

    ./molboard.sh              # Linux: spustí (poprvé i sestaví)
    molboard.bat               # Windows: totéž
    ./add-to-menu.sh           # Linux: přidá do nabídky aplikací
    mvn package                # sestaví a otestuje, výsledek je target/molboard.jar

Po změně zdrojového kódu spusťte `mvn package`, spouštěcí skripty samy znovu nesestavují.

## Volby nástrojů

Tlačítka s malým trojúhelníkem mají další volby. Otevře je pravé tlačítko myši nebo klik na trojúhelník: indexy R skupin,
zaoblení a zakončení oblých šipek, tloušťka a čárkování čar, začátek číslování. Hotový objekt upravíte dvojklikem (vlastnosti).

Oblé šipky mechanismů si stranu, na kterou se prohnou, vybírají samy tak, aby nevedly přes atomy, vazby a texty. Tab při tažení
stranu otočí. V nabídce tlačítka jde místo „Choose the side automatically“ zvolit napevno vlevo nebo vpravo.

### Text nad a pod šipkou

Tlačítko se šipkou mezi dvěma nápisy na horním panelu otevře textový editor rovnou nad šipkou. Je-li šipek víc, vyberte jednu předem,
nebo pak klikněte nad či pod tu, kterou chcete. Tab přejde na druhou stranu šipky, Esc nebo klik jinam psaní ukončí.
Čísla ve vzorcích (H2SO4, K2CO3) jdou dolů hned při psaní; Ctrl+Z vrátí číslo zpět na řádek. Části textu mohou mít vlastní písmo,
velikost, barvu i indexy. Hotový text znovu otevře dvojklik na něj.

Stejně se dvojklikem upravují indexy u závorek a buňky tabulek. V tabulce Tab přejde na další buňku (za poslední přidá řádek)
a Enter o řádek níž.

### Psaní textu

Nástroj **T**: klik a piš, nebo tažením vyznač rámeček, ve kterém se budou řádky zalamovat. Hotový text se otevře dvojklikem.
Při psaní se nahoře objeví lišta s fontem, velikostí, barvou, tučným, indexy, zarovnáním a symboly; platí pro označenou část.

- **Ctrl+↓** dolní index, **Ctrl+↑** horní index, **Ctrl+B / I / U** tučné, kurzíva, podtržení, **Ctrl+mezerník** zruší formátování, **Esc** konec
- H2O, SO4^2-, Ca2+, 13C NMR, pKa nebo -> se po dopsání slova upraví samy. **Ctrl+Z** úpravu vrátí, vypnout jde ve volbách na konci lišty
- Text zkopírovaný z Wordu nebo z webu si nechá indexy, tučné a kurzívu; **Ctrl+Shift+V** vloží jen čistý text
- Tažením za levou nebo pravou stranu označeného textu se mění šířka, ve které se zalamuje

## Vlastnosti a styly

Dvojklik na objekt (nebo Alt+Shift+S) otevře Properties. Změny se ukazují hned a jdou vrátit.

- **Structure, Atom, Bond** – písmo, velikosti, tloušťky, klín, šrafování, barvy, náboj, izotop, volné páry (dvě tečky nebo čárka) a další. Platí jen pro výběr; bez výběru pro celou stránku.
- **Object, Line, Fill, Text** – přesná poloha a rozměry, natočení, čáry a hroty šipek, výplň, průhlednost, stín, zarovnání textu.
- Délky lze psát s jednotkou: `2 pt`, `0,5 mm`, `1 cm`. Výchozí jednotka je v Options → Preferences.
- Styly se dají uložit pod jménem. **Set as Default** platí pro nové kresby, hotové si vzhled nechají. Vestavěné jsou mimo jiné dva styly pro články.
- Štětec v horní liště přenese styl z jednoho objektu na další.

## Další nástroje

| | |
|---|---|
| Kovové komplexy, proměnná poloha substituentu | vybrat kruh, pak tlačítko vazby do středu kruhu |
| Delokalizační křivka | vybrat kruh nebo řetězec, pak tlačítko s přerušovaným kruhem |
| R/S a E/Z klikem, volné páry, hmotnosti fragmentů | tlačítka v lištách |
| Tautomery, stereoizomery, kontrola struktury, peptidy | nabídka Tools |
| Tabulka, bublina, symboly, orbitaly a diagramy | režim Draw, levá lišta |
| Seskupení (Ctrl+G), rozmístění, spojení čar | režim Draw, nabídka Object |

**Vkládání (Ctrl+V)**: kopie visí na kurzoru jako šedý náhled a kliknutím se položí. U cizí molekuly přiskočí atomem na atom;
zakroužkované atomy se spojí, kruhy se zfúzují. Shift spojování vypne, Ctrl+klik vloží další kopii, šipky ← → otáčejí, Tab zrcadlí, Esc ruší.
Vložení na původní místo je Ctrl+Shift+V.

**Obrázky** (PNG, JPG, GIF, BMP) jdou vložit tlačítkem v režimu Draw, přes Ctrl+V nebo přetažením souboru na stránku.
Klik je položí v původní velikosti, tažení určí velikost. Rohové úchyty drží poměr stran; přesné rozměry, natočení a průhlednost jsou v Properties.

**Hledání v souborech** (Ctrl+Shift+U) prochází složku a hledá nakreslenou strukturu v `.mbd`, `.mol`, `.sdf`, `.smi` a `.inchi`.
Dotaz může obsahovat popisky `A` (cokoli kromě H), `Q` (heteroatom), `X` (halogen), `M` (kov), `[N,O]`, `![C,H]` a dotazové vazby.

## 3D pohled

Tlačítko s kostkou nebo Ctrl+Shift+3 spočítá prostorový tvar struktury (nebo výběru) a ukáže ho v samostatném okně. Nic dalšího není potřeba instalovat.

- Tažení otáčí, kolečko přibližuje, tažení pravým tlačítkem posouvá, Shift s tažením otáčí v rovině obrazovky. Fungují i šipky, + a −.
- Klik na 2, 3 nebo 4 atomy změří vzdálenost, úhel nebo dihedrální úhel.
- Obrázek jde zkopírovat nebo uložit jako PNG, souřadnice jako `.mol` nebo `.xyz` (například pro ORCA).

![3D okno](docs/3d.png)

Tvar je rozumný odhad ze silového pole s dodrženou stereochemií, ne kvantově chemický výpočet. U ohebných molekul je to jeden z mnoha možných tvarů.

## Soubory

| | |
|---|---|
| Vlastní formát | `.mbd` |
| Otevře | `.mbd`, `.mol`, `.sdf`, SMILES, InChI |
| Uloží jako | PNG, SVG, PDF, MOL, SMILES, InChI, 3D MOL a XYZ |

Soubory `.sk2` přečíst neumí, převeďte je v ChemSketchi na `.mol`.

## Název struktury

Ctrl+Shift+I pojmenuje výběr nebo všechny struktury na stránce anglicky podle IUPAC. Potřebuje program Orthonym; při prvním použití ho MolBoard
nabídne stáhnout. K tomu je třeba 64bitový Python 3.10 až 3.14 a asi 320 MB na disku. Po instalaci pracuje bez internetu. Je určený pro organickou chemii.
Odinstaluje se smazáním složky `orthonym` ve složce s daty programu.

## Údaje z databází

Vyberte molekulu a klikněte na kulaté „i“ vedle výběru, na tlačítko s databází na horním panelu, nebo stiskněte Ctrl+Shift+D. Program najde
přesně tuto látku v databázích PubChem a ChEBI a ukáže triviální názvy a synonyma, nebezpečnost, toxicitu (například LD50), vlastnosti
a účinky. Každý údaj má uvedený zdroj. Bez výběru se hledají všechny látky na stránce. „Other Forms…“ ukáže jiné stereoizomery, izotopy a náboje.

Opačně to jde přes Ctrl+Shift+B: napište triviální nebo obchodní název či číslo CAS. Fungují i mnohé české názvy a překlepy.
Z nabídnutých látek jednu vložíte tlačítkem „Put on Page“ rovnou na stránku, nebo „Copy SMILES“ zkopíruje její SMILES.

Je potřeba internet. U nakreslené látky se posílá jen InChIKey (otisk struktury), při hledání podle názvu napsaný text. Bez stisku
tlačítka se neposílá nic. Údaje pocházejí z mnoha zdrojů a mohou se lišit; pro práci v laboratoři platí bezpečnostní list.

## Reakční kalkulačka

Nakreslete výchozí látky, šipku a produkty a stiskněte Ctrl+Shift+Q (tlačítko s vahami). Rovnice se sama vyčíslí;
po zadání hmotnosti, látkového množství nebo objemu se dopočítá zbytek. Látky nakreslené nad šipkou se do rovnice nepočítají.
Je-li na stránce víc šipek, vyberte tu, kterou chcete počítat.

Automatické zálohy a vlastní šablony jsou v `~/.local/share/molboard`, na Windows v `%LOCALAPPDATA%\MolBoard`.

## Zdrojový kód

- `Atom`, `Bond`, `Fig`, `Page`, `Doc` – dokument a historie změn
- `Elements`, `Labels`, `Chem` – valence, zkratky skupin, napojení na CDK
- `Look`, `Properties` – vzhled struktur a okno vlastností; `Search`, `Sequence`, `Shapes` – hledání, peptidy, hotové tvary
- `Ops`, `Template` – úpravy struktury, šablony a fúze kruhů
- `Rich`, `TextEditor`, `TextBar`, `Smart` – formátovaný text, jeho editor na stránce s lištou a rozpoznávání vzorců
- `Painter`, `Text` – vykreslování; `FileIO`, `Clip` – soubory a schránka
- `Canvas`, `Tool` – plátno a nástroje; `MainWindow`, `Dialogs`, `Icons` – okno
- `Geometry`, `Scene3D`, `Viewer3D` – výpočet 3D tvaru, jeho vykreslení a okno; `Namer` – napojení na Orthonym; `Updater` – aktualizace z GitHubu (stažený jar je ve složce `updates` u dat programu, instalace se nemění)

`package.sh` vytvoří balíček s vlastní Javou pro systém, na kterém běží. Na GitHubu to pro Windows i Linux dělá `.github/workflows/build.yml`;
štítek jako `v1.0.0` navíc vydá novou verzi.

## Licence

MIT, viz [LICENSE](LICENSE). Použité knihovny a jejich licence jsou v [THIRD-PARTY.md](THIRD-PARTY.md).

MolBoard je nezávislý projekt a nemá nic společného s firmou ACD/Labs. ChemSketch je její produkt.
