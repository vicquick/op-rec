# OP-Rec

Record a **Teenage Engineering OP-XY** (or another class-compliant USB audio device) over USB-C,
then master the take to a loud, club-ready file. Every step is kept, so nothing is overwritten.

There are two versions with the same interface: **Android** and **Linux**.

![OP-Rec on Linux](desktop-ui.png)

## Features

- Live level meter in true dBFS, with peak hold
- Lossless recording: 32-bit WAV, 44.1 kHz stereo from the OP-XY
- Mastering with ffmpeg: loudness target, limiter and ceiling, to MP3 or FLAC
- Versioned masters, waveforms and loudness analysis for every take
- Device sets with their own monitor gain and loudness target

## Install

Downloads are on the [releases page](../../releases).

### Linux (x86-64)

Needs `arecord` (alsa-utils) and `ffmpeg`. Java is included.

- **Debian, Ubuntu:** install the `.deb`.
- **Other distributions:** unpack the `.tar.gz` and run `op-rec/bin/op-rec`.

Takes are saved in `~/Music/OP-Rec`, settings in `~/.config/op-rec`.

### Android (12 or newer, arm64)

**A rooted phone is required**, because Android has no public API for this kind of USB audio.
Developed on one device: a OnePlus 8 Pro with LineageOS 23.2 and KernelSU.

1. Install the APK and grant it root access. Releases do not include a signed APK yet, so build it
   yourself for now (see [Build](#build)).
2. For analysis and mastering, install ffmpeg in Termux, then run `scripts/stage-ffmpeg.sh`
   from a computer connected through adb. Recording works without this.

## Connecting the OP-XY

Turn the OP-XY **off**, plug it in, then turn it **on**. If it is already on when you plug it in,
it acts as the USB host and no audio device appears.

## Build

JDK 17 and Gradle 8.10+. The Android app also needs the Android SDK (platform 35).

```sh
gradle :desktop:run                    # run the Linux app
gradle :desktop:createDistributable    # Linux app folder
gradle :app:assembleDebug              # Android APK
```

More in [docs/BUILD.md](docs/BUILD.md).

## Licence

[MIT](LICENSE). Third-party parts keep their own licences, see [THIRD_PARTY.md](THIRD_PARTY.md).

OP-Rec is not affiliated with or endorsed by Teenage Engineering.
