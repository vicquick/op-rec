#!/bin/sh
# Installs OP-Rec for the current user, without root. Run it again to update.
#
#   curl -fsSL https://raw.githubusercontent.com/vicquick/op-rec/master/install.sh | sh
#   curl -fsSL https://raw.githubusercontent.com/vicquick/op-rec/master/install.sh | sh -s -- --uninstall
#
# OPREC_VERSION=v0.2.2 installs that version instead of the latest one.
# OPREC_FILES=/some/folder installs from downloaded release files.
set -eu

repo=https://github.com/vicquick/op-rec
data=${XDG_DATA_HOME:-$HOME/.local/share}
app=$data/op-rec
bin=$HOME/.local/bin
desktop=$data/applications/op-rec.desktop
icon=$data/icons/hicolor/512x512/apps/op-rec.png

fail() { echo "OP-Rec: $*" >&2; exit 1; }

uninstall() {
    rm -rf "$app"
    rm -f "$desktop" "$icon"
    [ ! -L "$bin/op-rec" ] || rm -f "$bin/op-rec"
    echo "OP-Rec is removed. Your takes in ~/Music/OP-Rec and settings in ~/.config/op-rec are still there."
}

package_hint() {
    if command -v apt >/dev/null; then echo "sudo apt install $1"
    elif command -v dnf >/dev/null; then echo "sudo dnf install $1"
    elif command -v pacman >/dev/null; then echo "sudo pacman -S $1"
    elif command -v zypper >/dev/null; then echo "sudo zypper install $1"
    else echo "install $1 with your package manager"; fi
}

install_app() {
    [ "$(uname -s)" = Linux ] || fail "this installer is for Linux"
    [ "$(uname -m)" = x86_64 ] || fail "there is only a build for x86-64, this is $(uname -m)"

    # next to the final place, so that the last step is a plain rename
    mkdir -p "$data"
    tmp=$(mktemp -d "$data/.op-rec-install.XXXXXX")
    trap 'rm -rf "$tmp"' EXIT
    trap 'exit 1' INT TERM

    version=${OPREC_VERSION:-}
    if [ -n "${OPREC_FILES:-}" ]; then
        cp "$OPREC_FILES"/op-rec-*-linux-x86_64.tar.gz "$OPREC_FILES/SHA256SUMS" "$tmp/"
        file=$(cd "$tmp" && ls op-rec-*-linux-x86_64.tar.gz)
    else
        command -v curl >/dev/null || fail "curl is needed: $(package_hint curl)"
        if [ -z "$version" ]; then
            version=$(curl -fsSLI -o /dev/null -w '%{url_effective}' "$repo/releases/latest") || fail "GitHub cannot be reached"
            version=${version##*/}
        fi
        file=op-rec-$version-linux-x86_64.tar.gz
        echo "Downloading OP-Rec $version ..."
        curl -fL --progress-bar -o "$tmp/$file" "$repo/releases/download/$version/$file" || fail "download failed"
        curl -fsSL -o "$tmp/SHA256SUMS" "$repo/releases/download/$version/SHA256SUMS" || fail "download failed"
    fi

    (cd "$tmp" && grep " [ *]*$file\$" SHA256SUMS | sha256sum -c - >/dev/null 2>&1) || fail "the download is damaged, please try again"
    tar -C "$tmp" -xzf "$tmp/$file"
    [ -x "$tmp/op-rec/bin/op-rec" ] || fail "the download has no app in it"

    [ ! -e "$app" ] || mv "$app" "$tmp/previous"
    mv "$tmp/op-rec" "$app"

    mkdir -p "$bin" "$(dirname "$desktop")" "$(dirname "$icon")"
    ln -sf "$app/bin/op-rec" "$bin/op-rec"
    cp "$app/lib/op-rec.png" "$icon"
    cat > "$desktop" <<EOF
[Desktop Entry]
Type=Application
Name=OP-Rec
GenericName=USB Audio Recorder
Comment=Record the OP-XY over USB and master the take
Exec="$app/bin/op-rec"
Icon=op-rec
Terminal=false
Categories=AudioVideo;Audio;Recorder;
Keywords=op-xy;record;recorder;teenage engineering;usb;master;
StartupWMClass=com-oprec-desktop-MainKt
EOF
    ! command -v update-desktop-database >/dev/null || update-desktop-database "$data/applications" 2>/dev/null || true

    echo "OP-Rec is installed. Open it from your app menu, or run: $bin/op-rec"
    command -v arecord >/dev/null || echo "Still needed for recording: $(package_hint alsa-utils)"
    command -v ffmpeg >/dev/null || echo "Still needed for mastering: $(package_hint ffmpeg)"
}

# Everything is in functions, so an interrupted download of this script runs nothing.
case "${1:-}" in
    "") install_app ;;
    --uninstall) uninstall ;;
    *) fail "unknown option $1 (there is only --uninstall)" ;;
esac
