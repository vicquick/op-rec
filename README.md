# OP-Rec

[![tests](https://github.com/vicquick/op-rec/actions/workflows/ci.yml/badge.svg)](https://github.com/vicquick/op-rec/actions/workflows/ci.yml)
[![release](https://img.shields.io/github/v/release/vicquick/op-rec)](https://github.com/vicquick/op-rec/releases/latest)

Record your **Teenage Engineering OP-XY** over USB-C and turn the take into a finished, loud MP3 or
FLAC. One cable, no DAW.

> **Linux** PCs and **rooted** Android phones only. The Android app does not work without root.

![Recording, takes and mastering in OP-Rec](docs/images/op-rec.png)

- **Lossless recording:** 32-bit straight from the OP-XY, stored as FLAC, with a true dBFS meter
- **Mastering in one click:** three presets, or your own loudness, drive and ceiling
- **Nothing is overwritten:** the original take and every master are kept
- **Live sound:** hear the OP-XY through your computer while you record
- **More than the OP-XY:** knows the SP-404 MK2 and Synthux Simple Touch 2, and you can
  [add your own device](#devices)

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

## Where your takes are

In `Music/OP-Rec` on Linux, or in `OP-Rec` in the phone's shared storage. You can change this in **set**.
Settings on Linux are in `~/.config/op-rec`. Each take has its own folder with names you can read:

```
2026-12-28 night bus/
  night bus (original).flac
  night bus (master 1).mp3
  night bus (master 2).mp3
  take.json                    name, date, and the settings of every master
```

- **FLAC** sounds exactly the same as WAV and takes less space. OP-Rec compares the two and only
  then replaces the WAV. To keep WAV files, turn off **store originals as flac** in **set**.
  Recordings that use all 32 bits, like those from the OP-XY, need ffmpeg 6 or newer for this;
  with an older one they stay WAV.
- **Deleted takes** go to the trash on Linux. On Android they stay under *recently deleted*, below
  the list of takes, for 30 days.
- **Takes from before version 0.3** keep working. **Tidy old takes** in **set** gives them the new
  names too.

## Devices

<img src="docs/images/settings.png" alt="Settings with the device sets" width="260" align="right">

OP-Rec recognises these by name and switches to them, with the right settings, when you plug them in:

| Device | Live sound | Notes |
|---|---|---|
| Teenage Engineering OP-XY | +0 dB | stereo, 44.1 kHz |
| Roland SP-404 MK2 | +18 dB | quiet over USB, so the live sound is raised |
| Synthux Academy Simple Touch 2 | +0 dB | needs firmware that sends audio over USB |

The live sound setting changes only what you hear, not the recording. For devices that run at
48 kHz, set **sample rate** to 48K in the settings, so nothing is converted.

### Add your own

Any device that your computer sees as a USB audio input can be recorded. A **device set** makes
OP-Rec recognise it and remember its settings:

1. Plug it in. If OP-Rec shows another input, click the device name at the top until yours appears.
2. Open **set** and press **+** next to *device sets*.
3. Type a name. The *device match* field is the text OP-Rec looks for in the device's name. It is
   filled in for you with the connected device; a shorter part of the name works too.
4. Press **create**, then set the live sound level and the loudness for masters.

Not sure what your device is called? On Linux, run `arecord -l`. The name is in the first square
brackets, here `SP-404MKII`:

```
card 2: SP404MKII [SP-404MKII], device 0: USB Audio [USB Audio]
```

If your device is not in that list, it does not send audio over USB. The Arturia MicroFreak, for
example, only sends MIDI, so connect its audio output to an audio interface and record that.

Got one working that others may have? [Tell us its name](https://github.com/vicquick/op-rec/issues/new/choose)
and it can be built in.

## If something does not work

| Problem | Try this |
|---|---|
| "no device", or the OP-XY is not listed | Turn it off, plug it in, turn it on. If it was on while you plugged it in, it does not appear as an audio device. Use a cable that carries data. |
| Android: "no root access" | Allow OP-Rec in your root app, for example KernelSU or Magisk, then press **try again**. After reinstalling OP-Rec you have to allow it again. |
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
