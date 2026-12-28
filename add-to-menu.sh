#!/bin/sh
# Adds MolBoard to the application menu and as the program for .mbd files (for this user only).
set -e
dir=$(dirname "$(readlink -f "$0")")
share="${XDG_DATA_HOME:-$HOME/.local/share}"
mkdir -p "$share/applications" "$share/mime/packages" "$share/icons/hicolor/scalable/apps"
cp "$dir/molboard.svg" "$share/icons/hicolor/scalable/apps/molboard.svg"
for n in 16 22 24 32 48 64 128 256; do
    mkdir -p "$share/icons/hicolor/${n}x$n/apps"
    cp "$dir/icons/molboard-$n.png" "$share/icons/hicolor/${n}x$n/apps/molboard.png"
done
touch "$share/icons/hicolor"
cat > "$share/applications/molboard.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=MolBoard
Comment=Draw chemical structures
Comment[cs]=Kreslení chemických struktur
Exec="$dir/molboard.sh" %F
Icon=molboard
Terminal=false
Categories=Science;Chemistry;Education;
MimeType=application/x-molboard;chemical/x-mdl-molfile;chemical/x-mdl-sdfile;
StartupWMClass=molboard
EOF
cat > "$share/mime/packages/molboard.xml" <<EOF
<?xml version="1.0" encoding="UTF-8"?>
<mime-info xmlns="http://www.freedesktop.org/standards/shared-mime-info">
  <mime-type type="application/x-molboard"><comment>MolBoard document</comment><comment xml:lang="cs">Dokument MolBoard</comment><glob pattern="*.mbd"/></mime-type>
</mime-info>
EOF
update-mime-database "$share/mime" 2>/dev/null || true
update-desktop-database "$share/applications" 2>/dev/null || true
# KDE remembers the menu and icons, make it read them again
if command -v kbuildsycoca6 >/dev/null; then kbuildsycoca6 --noincremental >/dev/null 2>&1 || true; fi
if command -v dbus-send >/dev/null; then
    dbus-send --session --type=signal /KIconLoader org.kde.KIconLoader.iconChanged int32:0 2>/dev/null || true
fi
echo "Done, MolBoard is in the application menu."
