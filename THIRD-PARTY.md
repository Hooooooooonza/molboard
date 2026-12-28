# Third-party software

MolBoard itself is under the MIT License (see `LICENSE`). The built `molboard.jar` contains these libraries, which keep their own licences:

| Library | Licence |
|---|---|
| [Chemistry Development Kit](https://github.com/cdk/cdk) 2.14.1 | LGPL 2.1 or later |
| [JNA-InChI](https://github.com/dan2097/jna-inchi) 1.3.1, with the InChI library | LGPL 2.1 or later; InChI has its own licence |
| [OPSIN](https://github.com/dan2097/opsin) 2.10.0 | MIT |
| [FlatLaf](https://www.formdev.com/flatlaf/) 3.8 | Apache 2.0 |
| [Apache Batik](https://xmlgraphics.apache.org/batik/) 1.20, [PDFBox](https://pdfbox.apache.org/) 3.0.5, Commons, Log4j | Apache 2.0 |
| [PDFBox Graphics2D](https://github.com/rototor/pdfbox-graphics2d) 3.0.5 | Apache 2.0 |
| [JNA](https://github.com/java-native-access/jna) 5.10.0 | Apache 2.0 or LGPL 2.1 or later |
| CMLXOM, Euclid, Joda-Time, TagSoup, Woodstox | Apache 2.0 |
| FreeHEP Graphics | Apache 2.0 or LGPL 2 |
| Beam, Stax2 API | BSD 2-Clause |
| Automaton | BSD 3-Clause |
| Signatures | MIT |
| XOM, JGraphT 0.6 | LGPL 2.1 |
| vecmath | GPL 2 with the Classpath Exception |
| XML APIs | Apache 2.0, SAX and W3C licences |
| JAMA | public domain |

The exact versions are in `pom.xml` and in the output of `mvn dependency:list`. To use a changed version of an LGPL library,
change its version in `pom.xml` and build MolBoard again.

The downloadable packages also contain a Java runtime (OpenJDK, GPL 2 with the Classpath Exception); its licences are in the `legal` folder of the runtime.

These programs are not included. MolBoard only runs them when they are installed:

| Program | Used for | Licence |
|---|---|---|
| [Avogadro 2](https://two.avogadro.cc/) | 3D view | BSD 3-Clause |
| [Open Babel](https://openbabel.org/) (comes with Avogadro) | 3D geometry | GPL 2 |
| [Orthonym](https://github.com/Steinbeck-Lab/Orthonym) | names of structures | MIT |
