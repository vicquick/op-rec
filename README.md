# OP-Rec

[![tests](https://github.com/vicquick/op-rec/actions/workflows/ci.yml/badge.svg)](https://github.com/vicquick/op-rec/actions/workflows/ci.yml)
[![release](https://img.shields.io/github/v/release/vicquick/op-rec)](https://github.com/vicquick/op-rec/releases/latest)

Record your **Teenage Engineering OP-XY** over USB-C and turn the take into a finished, loud MP3 or
FLAC. One cable, no DAW. For **Linux** and **rooted Android** phones.

![Recording, takes and mastering in OP-Rec](docs/images/op-rec.png)

- **Lossless recording:** 32-bit WAV straight from the OP-XY, with a true dBFS meter
- **Mastering in one click:** three presets, or your own loudness, drive and ceiling
- **Nothing is overwritten:** the original take and every master are kept
- **Live sound:** hear the OP-XY through your computer while you record
- **Other devices too:** SP-404 MK2 and other class-compliant USB audio devices

## Install on Linux

For 64-bit PCs (x86-64). Java is included.

**Ubuntu 22.04+, Debian 12+, Mint 21+:** download the `.deb` from the
[latest release](https://github.com/vicquick/op-rec/releases/latest) and open it, or run:

```sh
sudo apt install ./op-rec-*-linux-amd64.deb
```

**Fedora, Arch and others:** this installs it for your user, without root. Run it again to update.

```sh
curl -fsSL https://raw.githubusercontent.com/vicquick/op-rec/master/install.sh | sh
```

You also need `arecord` (package `alsa-utils`) and `ffmpeg`. The `.deb` brings them along; the
script tells you if one is missing.

<details>
<summary>Uninstall, or install by hand</summary>

- `.deb`: `sudo apt remove op-rec`
- Script: `curl -fsSL https://raw.githubusercontent.com/vicquick/op-rec/master/install.sh | sh -s -- --uninstall`
- By hand: unpack the `.tar.gz` from the release and run `op-rec/bin/op-rec`

Your takes and settings stay where they are. `SHA256SUMS` in each release has the checksums.

</details>

## Install on Android

**This needs a rooted phone**, because Android gives apps no access to this kind of recording.
Android 12 or newer, arm64. It is developed and tested on one phone, a OnePlus 8 Pro with
LineageOS and KernelSU, so others may need some work.

1. Install the `.apk` from the [latest release](https://github.com/vicquick/op-rec/releases/latest).
   For automatic updates, add this repository to [Obtainium](https://github.com/ImranR98/Obtainium).
2. Open OP-Rec and grant it root access. Recording works now.
3. For mastering, install ffmpeg in Termux (`pkg install ffmpeg`). Then, on a computer connected
   with adb, download this repository and run `scripts/stage-ffmpeg.sh`.

## Your first recording

1. Turn the OP-XY **off**, plug it in, then turn it **on**. The order matters.
2. Open OP-Rec. The top shows **OP-XY** and the bars move when you play.
3. Press the round button to record, and again to stop. Give the take a name.
4. Open **takes**, click the name of the take, choose a preset and press **render master**.

To hear the OP-XY through your computer, press the speaker button at the top right. It is off at first.

| Preset | Loudness | Good for |
|---|---|---|
| mellow | −16 LUFS | quiet music that keeps its dynamics |
| club | −9 LUFS | loud, the usual choice |
| loud | −7 LUFS | as loud as it gets, with more squash |

A quiet recording is fine: mastering raises the level.

| What | Where (Linux) |
|---|---|
| Takes and masters | `~/Music/OP-Rec`, one folder per take |
| Settings | `~/.config/op-rec` |

## If something does not work

| Problem | Try this |
|---|---|
| "no device", or the OP-XY is not listed | Turn it off, plug it in, turn it on. If it was on while you plugged it in, it does not appear as an audio device. Use a cable that carries data. |
| The bars move but there is no sound | Press the speaker button at the top right, and check your computer's volume. |
| Howling or echo | With no OP-XY connected, OP-Rec listens to the computer's microphone. Turn the speaker button off. |
| Analysis or mastering fails | Install `ffmpeg`. On Android, do step 3 above. |
| "Device busy", or no level | Another program, such as a DAW, is using the OP-XY. Close it. |
| The OP-XY is set to 8 channels | OP-Rec records stereo. Set `com` → `system` → `usb` to stereo. |

Still stuck? [Open an issue](https://github.com/vicquick/op-rec/issues/new/choose).

## Build it yourself

You need JDK 17 and Gradle 8.10, and for Android also the Android SDK.

```sh
gradle :desktop:run             # run the Linux app
gradle :desktop:test            # tests, need ffmpeg
gradle :app:assembleDebug       # Android APK
```

How it is put together, tested and released: [docs/BUILD.md](docs/BUILD.md).
What changed: [CHANGELOG.md](CHANGELOG.md).

## Licence

[MIT](LICENSE). Third-party parts keep their own licences, see [THIRD_PARTY.md](THIRD_PARTY.md).

OP-Rec is not affiliated with or endorsed by Teenage Engineering.
