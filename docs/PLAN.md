# OP-Rec — own Android USB-audio recorder + club-master app

> Working name: **OP-Rec** (rename later). Record OP-XY over USB-C at bit-perfect fidelity, master to a punchy club MP3 on-device, keep every intermediate file. Built for a rooted OP8P / LineageOS 23.2 (Android 16), with a non-root path as the long-game.

---

## 0. Why USB Audio Recorder PRO can't "just do this"

USBARP is a *capture* tool, not a *mastering* tool. It records raw PCM off the USB Audio Class device and writes a WAV. It has no loudness engine — no `loudnorm`, no limiter, no LUFS targeting. The punchy-club step we just did (measure −19.3 LUFS → lift+limit to ~−9 LUFS, ceiling −1 dBTP) is a **mastering** stage that lives downstream of capture. USBARP also crash-loops on Android 16 (unconditional `getDisplayId` ClassCast — confirmed, dev-fix-only). So we want: **our own capture + our own mastering chain + our own UI**, and never depend on a third party again.

---

## 1. The core technical problem — and the two ways past it

USB Audio Class (UAC1/UAC2) streams audio over **isochronous** USB endpoints. Android's public USB API (`UsbDeviceConnection`) only exposes **bulk** + **control** transfers and async `UsbRequest` queueing — **no isochronous**. That single gap is the whole reason a "USB audio app" is hard, and why USBARP ships a native driver.

Two real paths:

### Path A — ROOT + ALSA (recommended, ship now)
The Linux kernel already has a UAC driver: `snd-usb-audio`. When the OP-XY is plugged in, the kernel binds it and exposes a capture PCM at `/dev/snd/pcmC{N}D0c`. With **root** we read that PCM directly with **tinyalsa** (`tinycap`) — no alsa-lib, no HAL, no isochronous code of our own. The kernel does the iso heavy lifting; we get bit-perfect PCM identical to `arecord` on the laptop.
- We are rooted (KernelSU-Next). ✅
- If `snd-usb-audio` isn't built into the LineageOS kernel, **we build kernels already** (`the kernel build folder`) — add `CONFIG_SND_USB_AUDIO=y` and reflash. So even the worst case is a path we own. ✅
- Tradeoff: needs root, OP8P-specific. That's fine — it's *your* phone.

### Path B — NATIVE libusb UAC driver (no-root, the "real driver", later)
Reimplement what USBARP does: NDK + libusb, grab the raw fd from `UsbDeviceConnection.getFileDescriptor()`, `libusb_wrap_sys_device()`, claim the UAC streaming interface, select the alt-setting with the iso IN endpoint, submit iso URBs via usbfs (`USBDEVFS_SUBMITURB`), depacketize PCM, follow the async feedback endpoint for clock drift. Handle UAC1 vs UAC2, 24/32-bit, 44.1/48/96k.
- No root, portable, shippable to other people — could even go on F-Droid.
- Weeks of real systems work. This is a Phase-4 ambition, not the MVP.

**Decision:** ship Path A now (you get a working, better-than-USBARP recorder this week), build Path B later as the portable driver. The UI + mastering engine are identical for both — only the capture backend swaps behind an interface.

---

## 2. Architecture

```
┌───────────────────────────────────────────────────────────┐
│  UI  (Kotlin + Jetpack Compose, Material3, mobile-first)   │
│  Record · Library · Master · Settings                      │
└───────────────┬───────────────────────────────────────────┘
                │  CaptureBackend (interface)
        ┌───────┴────────┐
        │                │
 ┌──────▼──────┐  ┌──────▼─────────────┐
 │ Path A      │  │ Path B (later)     │
 │ root tinycap│  │ native libusb UAC  │
 │ /dev/snd    │  │ iso URBs           │
 └──────┬──────┘  └──────┬─────────────┘
        └───────┬────────┘
          raw PCM stream
                │  (live level meter taps here)
        ┌───────▼────────┐
        │  File pipeline │  per-take project folder, non-destructive
        └───────┬────────┘
                │
        ┌───────▼─────────────────────┐
        │  Mastering engine            │
        │  static ffmpeg arm64 binary  │  (ffmpeg-kit is dead → bundle our own)
        │  loudnorm · alimiter · enc   │
        └──────────────────────────────┘
```

### Tech stack
- **UI:** Kotlin + Jetpack Compose, Material3. Single-activity, nav-graph.
- **Root exec:** `libsu` (topjohnwu) — clean root shell, we're on KernelSU.
- **Capture (A):** statically-linked **tinyalsa** `tinycap` bundled in `assets/`, run as root against `/dev/snd`. Or JNI-link tinyalsa for in-process level metering.
- **Capture (B, later):** NDK + libusb in a `.so`.
- **Mastering:** **static ffmpeg arm64 binary** bundled in `assets/` (since ffmpeg-kit is archived and its Maven artifacts are being deleted). Exec it for each chain step. We already own all the recipes. (GPL note: fine for personal use; if you ever distribute, offer the ffmpeg source/build script — trivial.)
- **Waveform/meter:** read PCM peaks directly; draw on a Compose Canvas.

---

## 3. The file pipeline — save everything, non-destructive

Each recording is a **project folder** under `/sdcard/OP-Rec/<timestamp>__<name>/` with a `manifest.json` recording every param used. Nothing overwrites:

```
2026-06-30_2241__shimmer/
├── 00_raw.wav          # tinycap, S32_LE / 48k / stereo  (bit-perfect, untouched)
├── 01_trim.wav         # optional top/tail trim
├── 02_clean.wav        # optional de-pocket/de-noise (off by default for line-in)
├── 03_norm.wav         # loudnorm two-pass, transparent (linear gain, keeps dynamics)
├── 04_master.wav       # gain + alimiter — the club punch
├── 05_master.mp3       # 320k CBR, −9 LUFS
├── 05_master.flac      # optional lossless deliverable
├── thumb.png           # waveform thumbnail
└── manifest.json       # every step's params + measured LUFS/TP before & after
```

Every stage is a **toggle** in the UI. Skip what you don't want; whatever runs is kept. `manifest.json` makes any take fully reproducible.

### The actual chain (reusing our validated recipes)

**Capture (Path A):**
```bash
# N = card index of OP-XY from /proc/asound/cards
tinycap /sdcard/OP-Rec/<proj>/00_raw.wav -D 0 -d <N> -c 2 -r 48000 -b 32
```

**Normalize — two-pass loudnorm (transparent, keeps dynamics):**
```bash
# pass 1: measure
ffmpeg -i 00_raw.wav -af loudnorm=I=-9:TP=-1:LRA=11:print_format=json -f null -
# pass 2: apply measured values, linear gain
ffmpeg -i 00_raw.wav -af loudnorm=I=-9:TP=-1:LRA=11:\
measured_I=<mi>:measured_TP=<mtp>:measured_LRA=<mlra>:measured_thresh=<mt>:\
linear=true:print_format=summary -ar 48000 03_norm.wav
```

**Master — club punch (gain + brickwall limiter, no pumping):**
```bash
ffmpeg -i 03_norm.wav -af "volume=<drive>dB,alimiter=limit=-1dB:attack=5:release=50:level=false" \
  -ar 48000 04_master.wav
```

**Optional de-pocket clean (only for muffled/mic sources, NOT line-in OP-XY):**
```
highpass=f=85, afftdn=nr=10:nf=-30,
equalizer=f=250:t=q:w=1.4:g=-3,
equalizer=f=3500:t=q:w=1.2:g=4, treble=g=4:f=4500,
crystalizer=i=1.8,
acompressor=threshold=-18dB:ratio=3:attack=15:release=180:makeup=3
```

**Encode:**
```bash
ffmpeg -i 04_master.wav -c:a libmp3lame -b:a 320k 05_master.mp3
ffmpeg -i 04_master.wav -c:a flac 05_master.flac
```

UI exposes only the knobs that matter: **Target LUFS** (−16 mellow … −7 loud, default −9), **Drive** (limiter input dB), **Ceiling** (dBTP, default −1), format + bitrate. Everything else is sane defaults.

---

## 4. UI design — instrument, not app

**Aesthetic direction:** a piece of hardware, not a SaaS screen. The OP-XY is a tactile Teenage-Engineering instrument; the recorder should *feel* like its companion box. Warm charcoal panel, one bold accent (amber-on-graphite), chunky physical controls, a real segmented-LCD numeral face **for the meter only** (intentional instrument styling, not lazy monospace). No glass, no cards-in-cards, no gradient text. The live meter is the hero element — the exact thing `arecord` and crash-looping USBARP never gave you.

### Screen 1 — RECORD (the hero)
- **Connection state machine:**
  - *Disconnected:* big empty state — "Plug in OP-XY" with the USB-C glyph. Teaches, doesn't just sit blank.
  - *Connected:* device name + detected format chip (`S32 · 48k · stereo`), tappable to change.
- **The meter:** large dual-channel peak+RMS meter, segmented-LCD dB readout, hard **CLIP** indicator that latches red (solves the −3.8 dBTP "is it too hot?" question at a glance). This is the centerpiece — big, smooth, 60 fps off the live PCM tap.
- **Transport:** one chunky Record/Stop. Live elapsed + running file-size estimate.
- Optional **input gain** (digital trim) — default 0, off the critical path.

### Screen 2 — LIBRARY
- List of takes: waveform thumbnail, duration, **LUFS badge**, date. Play inline.
- Tap → Master/Detail. Long-press → rename / delete / share / duplicate.

### Screen 3 — MASTER / DETAIL
- Full waveform + transport at top.
- The chain as a vertical stack of **toggleable cards**: Trim · Clean · Normalize · Punch · Export. Each shows its key knob inline (target LUFS slider, drive knob, ceiling, format).
- **Render** runs the chain → progress sweep → outputs + saves all intermediates.
- **A/B** button: instant raw-vs-master compare (the ear test that beats any number).
- Before/after LUFS + true-peak shown numerically.

### Screen 4 — SETTINGS
- Default sample rate / bit depth (S32 · 48k default), default target LUFS, storage path, keep-intermediates toggle, capture backend (root-ALSA / native-driver when B lands).

**Motion:** the meter is the only constantly-live element; render gets one well-orchestrated progress sweep. Exponential ease-out on panel transitions. No bounce, no decorative micro-animations.

---

## 5. Roadmap

| Phase | Goal | Done when |
|------|------|-----------|
| **P0 — Spike (1 evening)** | Prove Path A on the actual phone | Plug OP-XY → confirm it shows in `/proc/asound/cards` + `/dev/snd/pcmC*D0c`; run `tinycap` over adb as root; capture 10s; verify bit-perfect WAV w/ `volumedetect`. *This single test decides Path A today.* |
| **P1 — MVP recorder** | Better-than-USBARP capture, works on A16 | Compose app, root tinycap backend, **live meter**, save `00_raw.wav` to library, playback. |
| **P2 — Mastering engine** | One-tap club master | Bundle static ffmpeg, chain UI (Normalize + Punch + Export), save all intermediates, MP3/FLAC out, manifest.json. |
| **P3 — Instrument UI** | The full aesthetic | Waveform, A/B, segmented meter, settings, polish. Optional: live monitoring (hear OP-XY through phone) — needs low-latency loopback. |
| **P4 — Native driver (ambition)** | No-root, portable, publishable | libusb UAC backend behind the same `CaptureBackend` interface; runs without root; could ship to others / F-Droid. |
| **P5 — (optional) release** | Share it | F-Droid or keep personal. GPL ffmpeg source published if distributed. |

---

## 6. Risks & mitigations
- **AudioFlinger grabs the USB card** → can't open capture PCM. Mitigate: open capture-only (system rarely holds the input), set device as non-default, or `tinymix` route. Worst case: briefly stop `audioserver` during capture (root).
- **`snd-usb-audio` not in kernel** → no `/dev/snd` node. Mitigate: we build kernels — add `CONFIG_SND_USB_AUDIO=y`, reflash. Already a workflow we own.
- **ffmpeg GPL on distribution** → only matters if you publish; ship the build script + offer source. Personal use: irrelevant.
- **Path B iso complexity/thermals** → it's a stretch goal; A ships regardless.
- **OP-XY clock/format quirks** → P0 spike surfaces actual rate/bit-depth/alt-settings early.

---

## 7. First move
Run the **P0 spike** the moment the OP-XY is plugged into the phone: confirm `/dev/snd` node + a clean `tinycap` capture. If that WAV comes back bit-perfect (it will, kernel does the work), Path A is green and P1 is just UI around a proven capture. Everything else in this plan is downstream of that 10-minute test.
```
```
