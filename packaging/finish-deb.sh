#!/bin/bash
# Completes the .deb that jpackage makes: what it depends on, and a proper app menu entry.
# usage: finish-deb.sh <in.deb> <out.deb>
set -euo pipefail
d=$(mktemp -d); trap 'rm -rf "$d"' EXIT
dpkg-deb -R "$1" "$d/p"
c=$d/p/DEBIAN/control

# Before Ubuntu 24.04 and Debian 13 the t64 libraries had their old names.
sed -i -E '/^Depends:/ { s/\b(lib[a-z0-9.+-]+)t64\b/\1t64 | \1/g; s/$/, alsa-utils, ffmpeg/ }' "$c"
sed -i -E 's/^Maintainer:.*/Maintainer: vicquick <vicquick@users.noreply.github.com>/; s/^Section:.*/Section: sound/' "$c"
grep -q '^Homepage:' "$c" || sed -i '/^Maintainer:/a Homepage: https://github.com/vicquick/op-rec' "$c"

entry=$(find "$d/p/opt/op-rec/lib" -maxdepth 1 -name '*.desktop')
sed -i -E 's/^Name=.*/Name=OP-Rec/; s/^Comment=.*/Comment=Record the OP-XY over USB and master the take/; s/^Categories=.*/Categories=AudioVideo;Audio;Recorder;/' "$entry"
echo 'StartupWMClass=com-oprec-desktop-MainKt' >> "$entry"

# As a plain packaged file, the entry needs no install script. jpackage's own script fails on
# systems without a desktop, and then the whole installation fails.
mkdir -p "$d/p/usr/share/applications"
mv "$entry" "$d/p/usr/share/applications/op-rec.desktop"
entry=$d/p/usr/share/applications/op-rec.desktop
sed -i '/^MimeType=$/d' "$entry"
rm -f "$d"/p/DEBIAN/{preinst,postinst,prerm,postrm}

dpkg-deb --root-owner-group -b "$d/p" "$2" >/dev/null
dpkg-deb -f "$2" Package Version Depends Maintainer
cat "$entry"
