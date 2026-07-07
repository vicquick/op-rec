#!/usr/bin/env bash
# Stage Termux's ffmpeg + its shared-library closure into OP-Rec's OWN app data dir.
#
# Why: OP-Rec runs ffmpeg as root (su) for LUFS analysis + mastering. But the app's su is
# NOT mlstrustedsubject, so it cannot cross into Termux's SELinux MLS categories — running
# Termux's ffmpeg directly fails with "ffmpeg: inaccessible or not found" and analysis
# silently returns null ("couldn't analyse"). Copying ffmpeg + deps into our own
# app_data_file (matching the app's SELinux context) makes it reachable by the app's root.
#
# Run once after install (and again only if Termux's ffmpeg is upgraded). ~56 MB, 81 libs.
set -e
DEV="${1:-PHONE_ADDRESS:5555}"
adb connect "$DEV" >/dev/null 2>&1 || true

adb -s "$DEV" shell 'su -c "sh -s"' <<'REMOTE'
set -e
P=/data/data/com.termux/files/usr
DST=/data/data/com.oprec/files/ff
[ -x "$P/bin/ffmpeg" ] || { echo "ERROR: Termux ffmpeg not found at $P/bin/ffmpeg"; exit 1; }

# BFS transitive closure of ffmpeg's NEEDED libs (only those present in Termux's lib dir).
seen=/data/local/tmp/_oprec_seen; : > "$seen"
queue="$P/bin/ffmpeg"
while [ -n "$queue" ]; do
  next=""
  for f in $queue; do
    bn=$(basename "$f")
    grep -qx "$bn" "$seen" 2>/dev/null && continue
    echo "$bn" >> "$seen"
    for dep in $(readelf -d "$f" 2>/dev/null | grep NEEDED | sed -E 's/.*\[(.*)\]/\1/'); do
      [ -f "$P/lib/$dep" ] && next="$next $P/lib/$dep"
    done
  done
  queue="$next"
done

rm -rf "$DST"; mkdir -p "$DST/bin" "$DST/lib"
cp "$P/bin/ffmpeg" "$DST/bin/ffmpeg"
while read bn; do
  [ "$bn" = "ffmpeg" ] && continue
  [ -f "$P/lib/$bn" ] && cp "$P/lib/$bn" "$DST/lib/$bn"
done < "$seen"
rm -f "$seen"

chmod -R 0755 "$DST"
chown -R 10178:10178 "$DST" 2>/dev/null || chown -R $(stat -c %u /data/data/com.oprec):$(stat -c %g /data/data/com.oprec) "$DST"
restorecon -R "$DST" 2>/dev/null || true

echo "staged: $(ls "$DST/bin") + $(ls "$DST/lib" | wc -l) libs"
LD_LIBRARY_PATH="$DST/lib" "$DST/bin/ffmpeg" -hide_banner -version | head -1
REMOTE
echo "DONE — OP-Rec ffmpeg staged. Analysis + mastering will now work."
