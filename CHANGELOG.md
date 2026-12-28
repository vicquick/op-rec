# Changelog

Versioning: `versionName` is user-facing (semver-ish), `versionCode` is the
monotonic Android build number. One capture path (root ALSA via tinycap),
on-device mastering via ffmpeg.

## 0.3.0 — readable files, FLAC originals and a trash  (versionCode 5)

- Each take is a folder with its date and name, and its files carry the name too.
- `take.json` keeps the name, the date and the settings of every master.
- Originals are stored as FLAC once the sound is confirmed to be identical, also for recordings
  that use all 32 bits (needs ffmpeg 6). It can be turned off in the settings.
- Deleted takes go to the trash on Linux, and to "recently deleted" for 30 days on Android.
- "Tidy old takes" in the settings moves older takes to the new layout.
- Android: without root access, OP-Rec now says so and lets you try again. Before, it showed
  "no takes yet".
- Android: names with apostrophes and other special characters work.

## 0.2.2 — live input switching on Linux  (versionCode 4)

- Plugging in the OP-XY while the app is open now switches the meters to it. Before, the name
  changed but the meters stayed on the old input.
- Choosing another input with the device chip switches the meters too.
- The meters drop to zero when an input disappears, instead of freezing.
- Unplugging during a recording ends the take and keeps it as a valid file.
- No more clicks in the live sound, and less delay.
- Far less CPU use: the window is only redrawn when something on it changes.
- Clearer waveforms, also for takes that were copied into the folder.
- One-line installer for every distribution. The `.deb` installs `ffmpeg` and `alsa-utils` too, and
  now works from Ubuntu 22.04 and Debian 12 on.
- Automatic tests, and a trial install on five Linux systems before each release.
- Every device with a set, such as the SP-404 MK2, is now chosen before the built-in microphone,
  not only the OP-XY.
- The window fits on small laptop screens.
- The listening gain of a device set no longer ends up in the recording.
- Android: no changes besides the version number.

## 0.2.1 — USB-audio devices & set UX  (versionCode 3)
The Synthux Simple Touch 2 (Daisy) gained USB-audio-capture firmware (built
separately in `daisy-uac2`), so this release is the app-side support + polish
for arbitrary USB capture devices.

- **Monitor limiter rewrite** — transparent soft-knee (bit-linear below 80% FS,
  smooth tanh knee only above). The old full-range tanh fuzzed hot digital
  sources; big makeup gain on quiet sources (SP-404 +18 dB) still protected.
- **Device sets**
  - Touch 2 set: renamed from "synthux academy / Touch 2", default gain 0 dB
    (Daisy streams at digital level over USB — no makeup needed).
  - Removed MicroFreak set (it's USB-MIDI only, no audio interface).
  - Chips laid out 3-per-row; a trailing partial row centers under the row above.
  - New set via a `+` button (top-right of the section) → modal with name +
    ALSA-match field, prefilled + tap-to-pick from what ALSA sees now.
  - Long-press any chip to rename (built-ins) or rename/delete (custom).
  - Compact TE-style text fields across all modals.
- **Generic capture detection** — scans every `stream*` file on a USB-Audio card
  for a capture block (not just `stream0`), so any class-compliant interface is
  detected; MIDI-only devices (MicroFreak) and playback-only dongles are skipped.
- Footer trimmed to `OP-Rec 0.2.1 · tinycap + ffmpeg`.

## 0.2.0 — player, versioned masters, multi-device  (versionCode 2)
- Fullscreen player opening from the now-playing bar, with take queue / skip.
- Versioned master tracks (`<slug>_master<N>`); rename/delete masters & presets
  via one edit modal.
- Cached + batch loudness/waveform analysis with smooth incremental progress
  (7-seg ghost %, lockstep bar, dot loader); master waveform cached.
- True dBFS input meter (was linear); dB-scaled ladder.
- Multi-device USB-audio detection with device-native format (bit-perfect).
- Editable device sets — per-instrument monitor gain + master LUFS, auto-switch
  by ALSA name (OP-XY, SP-404 MK2, …).
- Hot takes list — instant across navigation, no "no takes yet" flash.

## 0.1.0 — first capture  (versionCode 1)
- Scaffold + P0 spike: OP-XY as ALSA card, S32_LE / 44.1k, root tinycap capture.
- Real takes (list / play / rename / delete), functional settings, wired capture
  params. Vendored tinyalsa 1.1.1. TE Industrial design system.
