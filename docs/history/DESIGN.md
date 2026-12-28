# OP-Rec — visual direction

**Chosen: TE Industrial** (2026-06-30).

Companion to the OP-XY's own hardware look:
- Warm charcoal / graphite panel (no pure black — tinted neutral).
- Single **amber** accent (record, active states).
- **Segmented-LCD numerals** for the meter/timer ONLY (intentional instrument styling).
- Chunky, tactile controls; physical instrument-panel feel. No glass, no gradients, no cards-in-cards.

## Record screen (hero = live meter)
```
┌──────────────────────────────┐
│  OP-XY · S32 · 44.1k    ● conn│
│                               │
│  L ▮▮▮▮▮▮▮▮▮▮▯▯▯▯▯   −6.2 dB   │
│  R ▮▮▮▮▮▮▮▮▮▮▮▯▯▯▯   −4.8 dB   │
│           ▒▒ CLIP ▒▒           │   ← latches red on peak (USBARP's didn't)
│        ┌─────────────┐        │
│        │    ● REC    │ ◀ amber│
│        └─────────────┘        │
│          00:00 · 0 MB         │
└──────────────────────────────┘
```
Meter: dual-channel peak+RMS, 60 fps off the live PCM tap, latching CLIP.
This is the feature USBARP had and Android-16 broke — we make it the centerpiece.
