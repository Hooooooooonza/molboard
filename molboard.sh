#!/bin/sh
# Starts MolBoard; builds it first when there is no build yet.
dir=$(dirname "$(readlink -f "$0")")
jar="$dir/target/molboard.jar"
if [ ! -f "$jar" ]; then
    echo "Building MolBoard, this takes a while…"
    (cd "$dir" && mvn -q -B package -DskipTests) || exit 1
fi
exec java --enable-native-access=ALL-UNNAMED --add-opens java.desktop/sun.awt.X11=ALL-UNNAMED -Dmolboard.home="$dir" -jar "$jar" "$@"
