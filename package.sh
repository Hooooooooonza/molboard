#!/bin/sh
# Makes a program folder with its own Java in target/dist, for the system this runs on.
# Needs a finished build (mvn package) and jpackage from the JDK. Works in Git Bash on Windows too.
set -e
cd "$(dirname "$0")"
version=$(sed -n 's:.*<artifactId>molboard</artifactId>.*::; s:^  <version>\(.*\)</version>:\1:p' pom.xml | head -1)
rm -rf target/dist target/jar
mkdir -p target/jar
cp target/molboard.jar LICENSE THIRD-PARTY.md target/jar/
case "$(uname -s)" in
    Linux) icon=icons/molboard-256.png; set -- --java-options "--add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED" ;;
    *) icon=icons/molboard.ico; set -- ;;
esac
# java itself stays in the package (no --strip-native-commands), Orthonym uses it.
jpackage --type app-image --name MolBoard --app-version "$version" --description "Editor of chemical structures" \
    --input target/jar --main-jar molboard.jar --main-class molboard.Main --icon "$icon" --dest target/dist \
    --add-modules java.se,jdk.unsupported,jdk.crypto.ec,jdk.localedata,jdk.zipfs \
    --jlink-options "--strip-debug --no-header-files --no-man-pages" \
    --java-options "--enable-native-access=ALL-UNNAMED" "$@"
echo "Done: target/dist/MolBoard"
