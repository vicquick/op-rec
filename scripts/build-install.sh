#!/usr/bin/env bash
# Build the debug APK and install it on a phone connected through adb.
# Usage: scripts/build-install.sh [adb-serial]
# Needs JDK 17, Gradle 8.10+ and ANDROID_HOME.
set -euo pipefail
cd "$(dirname "$0")/.."
adb_cmd=(adb)
[[ -n ${1:-} ]] && adb_cmd+=(-s "$1")
gradle :app:assembleDebug --console=plain
"${adb_cmd[@]}" install -r -t app/build/outputs/apk/debug/app-debug.apk
"${adb_cmd[@]}" shell monkey -p com.oprec -c android.intent.category.LAUNCHER 1 >/dev/null
