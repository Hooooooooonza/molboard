# MolBoard

[Česky](README.cs.md)

A free editor of chemical structures for Windows and Linux, written in Java. The arrangement of tools and the way the mouse works will feel familiar to users of ChemSketch; the program, icons and file format are its own.

![The MolBoard window](docs/screenshot.png)

## Features

- Structures with templates, ring fusion, stereochemistry, R groups, metal complexes, charges, lone pairs (dots or lines) and abbreviations
- Pasting that hangs on the cursor and joins the molecule it is put on
- Reaction arrows, orbitals, tables, pictures, text and shapes on several pages
- Text editor right on the page: fonts, sizes, colours and indices for any part of the text; H2O, SO4^2- or 13C NMR get their indices while typing
- Text above and below reaction arrows, in tables and at brackets with the same text editor
- Curved mechanism arrows that choose the side with free space, or bend where you say
- Styles for every atom, bond and object, including two for articles
- Formula, masses, names, InChI, SMILES, R/S and E/Z, tautomers, stereoisomers, structure check
- Reaction calculator: balances the equation and works out amounts
- Search for a drawn structure in a folder of files
- Data about the drawn compound from PubChem and ChEBI: common names and synonyms, hazards, toxicity, properties, medical use. Only its InChIKey is sent, and only when you ask
- Compounds by common name, trade name or CAS number, even misspelt or in another language, straight to the page or as SMILES
- Built-in 3D view with measuring, and export of 3D coordinates as MOL or XYZ
- Systematic names through the optional program Orthonym

![The 3D window](docs/3d.png)

## Download

Packages on the **Releases** page have their own Java, so nothing else is needed:

- **Windows** – unpack `MolBoard-windows-x64.zip` and start `MolBoard.exe`. The program is not signed, so SmartScreen may warn the first time (More info → Run anyway).
- **Linux** – unpack `MolBoard-linux-x64.tar.gz` and start `MolBoard/bin/MolBoard`.

### Updates

MolBoard looks for a new release when it starts, downloads it in the background and uses it from the next start on (or at once with the button in the menu bar). Only the public release page on GitHub is contacted. Turn it off in Help → Update Automatically. Version 1.1.0 and older cannot do this yet and have to be replaced by hand once.

### Names of structures

This is the only function that needs another program, [Orthonym](https://github.com/Steinbeck-Lab/Orthonym). MolBoard offers to download it (about 320 MB) the first time you use Tools → Generate → Name for Structure. It needs 64-bit [Python](https://www.python.org/downloads/) 3.10 to 3.14.

Everything else works without it and without the internet.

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
| In the 3D window | drag turns, wheel zooms, right drag moves, clicking 2 to 4 atoms measures |
| All shortcuts | F1 |

**Files:** opens `.mbd` (its own format), `.mol`, `.sdf`, SMILES and InChI; saves also PNG, SVG, PDF, and 3D coordinates as MOL or XYZ. It cannot read `.sk2`, convert those to `.mol` in ChemSketch.

The 3D shape is a sensible estimate from a force field that keeps the stereochemistry, not a quantum chemical calculation. Flexible molecules have many possible shapes, it shows one of them.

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
