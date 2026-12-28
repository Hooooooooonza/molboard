# MolBoard

[Česky](README.cs.md)

A free editor of chemical structures for Windows and Linux, written in Java. The arrangement of tools and the way the mouse works will feel familiar to users of ChemSketch; the program, icons and file format are its own.

![The MolBoard window](docs/screenshot.png)

## Features

- Structures with templates, ring fusion, stereochemistry, R groups, metal complexes, charges, lone pairs (dots or lines) and abbreviations
- Pasting that hangs on the cursor and joins the molecule it is put on
- Reaction arrows, orbitals, tables, pictures, text and shapes on several pages
- Styles for every atom, bond and object, including two for articles
- Formula, masses, names, InChI, SMILES, R/S and E/Z, tautomers, stereoisomers, structure check
- Reaction calculator: balances the equation and works out amounts
- Search for a drawn structure in a folder of files
- 3D view through Avogadro 2 and systematic names through Orthonym, both optional

## Download

Packages on the **Releases** page have their own Java, so nothing else is needed:

- **Windows** – unpack `MolBoard-windows-x64.zip` and start `MolBoard.exe`. The program is not signed, so SmartScreen may warn the first time (More info → Run anyway).
- **Linux** – unpack `MolBoard-linux-x64.tar.gz` and start `MolBoard/bin/MolBoard`.

### Optional programs

| For | Program | How |
|---|---|---|
| 3D view | [Avogadro 2](https://github.com/OpenChemistry/avogadrolibs/releases/latest), on Windows version 2.1 or newer | Install it; MolBoard finds it or asks where it is |
| Names of structures | [Orthonym](https://github.com/Steinbeck-Lab/Orthonym), needs 64-bit [Python](https://www.python.org/downloads/) 3.10 to 3.14 | MolBoard offers to download it (about 320 MB) the first time you use Tools → Generate → Name for Structure |

Everything else works without them and without the internet. On Windows the 3D view shares its settings (window size, display style) with your regular Avogadro; on Linux it is kept apart.

## Basics

| | |
|---|---|
| Options of a tool | right click its button, or click the small triangle |
| Properties of an object | double click it |
| Paste | Ctrl+V, then click. Near an atom it joins; Shift does not, Ctrl+click places more, ← → turn, Tab mirrors, Esc cancels |
| Name for Structure | Ctrl+Shift+I |
| Reaction calculator | Ctrl+Shift+Q |
| 3D view | Ctrl+Shift+3 |
| Search in files | Ctrl+Shift+U |
| All shortcuts | F1 |

**Files:** opens `.mbd` (its own format), `.mol`, `.sdf`, SMILES and InChI; saves also PNG, SVG, PDF and 3D MOL. It cannot read `.sk2`, convert those to `.mol` in ChemSketch.

Automatic backups and your templates are in `%LOCALAPPDATA%\MolBoard` on Windows and in `~/.local/share/molboard` on Linux.

## Building

Needs JDK 21 or newer and Maven.

    mvn package          # builds and tests, the result is target/molboard.jar
    ./molboard.sh        # starts it on Linux (molboard.bat on Windows)
    ./add-to-menu.sh     # Linux: adds it to the application menu
    ./package.sh         # makes a package with its own Java for this system

`.github/workflows/build.yml` builds and tests on both systems. Pushing a tag such as `v1.0.0` publishes a release with the packages.

## Licence

MIT, see [LICENSE](LICENSE). The libraries used and their licences are in [THIRD-PARTY.md](THIRD-PARTY.md).

MolBoard is an independent project and is not connected with ACD/Labs, the maker of ChemSketch.
