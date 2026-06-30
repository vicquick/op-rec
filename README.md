# OP-Rec

Own Android USB-audio recorder + on-device club-mastering for the **Teenage Engineering OP-XY**.
Built for a rooted OnePlus 8 Pro / LineageOS 23.2 (Android 16). Replaces USB Audio Recorder PRO
(which crash-loops on Android 16) with something we own end to end: bit-perfect USB-C capture →
on-device master to a punchy club MP3 → every intermediate file kept.

## Status
- [x] **P0 spike — PASSED** (2026-06-30). Stock LineageOS kernel exposes the OP-XY as ALSA
      `card 1 [OPXY]`, capture node `/dev/snd/pcmC1D0c`, `S32_LE / 44100 / stereo`. No kernel
      rebuild needed.
- [ ] P1 — Termux bootstrap: `tinycap → loudnorm → alimiter → mp3` chain on-device (proof).
- [ ] P2 — Mastering engine (bundled static ffmpeg) + non-destructive file pipeline.
- [ ] P3 — Compose APK: instrument UI + live level meter, waveform, A/B.
- [ ] P4 — Native libusb UAC driver (no-root, portable) — stretch.

## Why
- `ffmpeg-kit` is archived (Jun 2025) → we bundle our own static ffmpeg.
- Android's public USB API has **no isochronous** transfer → USB audio needs either a native
  libusb driver (hard, Path B) or **root + kernel `snd-usb-audio` via tinyalsa** (Path A, shipping).
- We're rooted and build our own kernels, so Path A is the pragmatic win.

## Layout
- `docs/PLAN.md` — full architecture, DSP chain, UI design, roadmap.
- `termux/` — P1 on-device bootstrap scripts (capture + master).
- `app/` — Compose APK (P2+).

## The chain (validated on `shimmer.wav`)
Raw −19.3 LUFS → 2-pass `loudnorm` (transparent) or `volume + alimiter` (club punch) → −9 LUFS,
ceiling −1 dBTP → 320k MP3 / FLAC. Every step a toggle, every intermediate saved.
