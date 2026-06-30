# OP-Rec Design System — "TE Industrial"

> The brief: a recording app that looks and feels like a piece of Teenage Engineering hardware —
> the austere, pro side (OP-XY / OP-Z black anodized aluminium), not the toy-colour OP-1 side.
> Lineage: **Dieter Rams → Braun → Swiss/Bauhaus → Teenage Engineering.** Every decision below
> traces to a Rams principle. This file is the law `frontend-design` builds against.

---

## 0. The ten principles, applied (our north star)
1. **Innovative** — the live meter + one-tap club-master is the new thing; everything else gets out of its way.
2. **Useful** — record fast, master fast, find takes fast. Nothing decorative survives if it doesn't serve that.
3. **Aesthetic** — restrained, precise, expensive-feeling. Beauty from proportion and material, not ornament.
4. **Understandable** — the interface is self-explanatory. The meter *is* the instruction. No tutorials.
5. **Unobtrusive** — the app is a tool, not a personality. Content (level, waveform, takes) is the hero.
6. **Honest** — no fake skeuomorphism, no glassmorphism, no gradients pretending to be light. Flat, matte, real.
7. **Long-lasting** — no trend cues (no neon, no 2024-AI-purple). It should look right in ten years.
8. **Thorough to the last detail** — every label tracked, every edge aligned to the grid, every state designed.
9. **Environmentally friendly** — performance is a virtue: 60fps meter, no wasted layers, dark UI saves OLED.
10. **As little design as possible** — *Weniger, aber besser.* When unsure, remove.

---

## 1. Material & colour

No pure black, no pure white — everything tinted warm-neutral (anodized aluminium under tungsten light).
Surfaces are matte graphite; **one** signal accent (amber-orange); function colours used only where they mean something.

```
/* surfaces — warm graphite, OLED-friendly */
--bg-0:    #121213;  /* deepest — app background */
--bg-1:    #1A1A1C;  /* panel / sheet */
--bg-2:    #232327;  /* raised control, list row */
--bg-3:    #2D2D32;  /* pressed / hover */
--line:    #38383F;  /* hairline divider (1px, never heavier) */

/* ink — warm off-white → muted */
--ink-hi:  #ECEAE4;  /* primary text, readouts */
--ink-mid: #9C9A91;  /* secondary, labels */
--ink-low: #66645D;  /* tertiary, disabled, grid ticks */

/* signal — the ONE accent. record, active, focus. use sparingly = it stays loud */
--accent:      #FF7A1A;  /* signal amber-orange */
--accent-press:#E06410;
--accent-dim:  #5A3216;  /* accent at rest on dark (track, ring background) */

/* function — only where semantic */
--ok:    #43C06B;  /* meter safe zone, success */
--warn:  #F5B73D;  /* meter hot zone */
--clip:  #FF3340;  /* meter clip, latching peak, destructive */
```

Rules:
- Accent appears on **≤ ~10%** of any screen. If two things are amber, one is wrong.
- Text on the accent button is `--bg-0` (dark on amber), never white.
- Dividers are 1px `--line`. Never use shadow to separate — use space or a hairline.
- **Forbidden:** glassmorphism, blur cards, drop-shadow elevation, gradient text/fills, neon, purple-blue AI palette, rounded-corner icon-tiles above headings.

---

## 2. Typography

Two families, strict roles. Never use them outside role.

- **UI / Grotesk:** `Hanken Grotesk` (or `Geist Sans`). Swiss-grotesk descendant, close to TE's Akzidenz/Helvetica.
  Used for everything readable. **Banned:** Inter, Roboto, Open Sans, system default, Montserrat.
- **Readout / Segmented:** `DSEG14` (14-segment) for the big dB + timer numerals ONLY — the intentional
  instrument-LCD face. `DSEG7` for small counters. Nowhere else. (This is the *one* sanctioned "mono"-ish
  face; it's a real display font, not lazy monospace.)

Micro-labels (the TE signature): **uppercase, 11sp, +0.14em tracking, `--ink-mid`.**
`VOLUME` · `INPUT` · `TAKE 014` · `S32 / 44.1K`. Controls are *named* like hardware silk-screen.

Scale (fluid, 8pt-ish rhythm):
```
display  44 / 48   DSEG14   — the dB readout, the timer
title    22 / 28   Grotesk 600
body     15 / 22   Grotesk 450
label    13 / 18   Grotesk 500
micro    11 / 14   Grotesk 600  UPPERCASE +0.14em
```

---

## 3. Grid, space, shape

- **8pt base grid.** Gutters 16. Screen margin 20. Everything snaps. TE is relentlessly aligned.
- Generous negative space — let the meter breathe. Density only in the file register and mastering modules.
- **Corner radius: small and consistent.** Panels/buttons `6px`. Pills `999`. The record button is a true circle.
  No big iOS-blobby 24px radii — TE corners are tight, machined.
- **Borders over shadows.** A raised control = `--bg-2` fill + 1px `--line`, not a shadow.
- Asymmetry where it earns attention; the record screen is centred (instrument faceplate) — that's the one
  sanctioned symmetry, because a faceplate *is* symmetric.

---

## 4. The hero — level meter (spec it exactly)

This is the soul of the app. Build it to this, pixel by pixel.

- **Segmented, not smooth.** Discrete LED-style segments (like a hardware peak meter), ~40 per channel,
  3px gap. Lit segments full opacity, unlit at `--bg-2`.
- **Two channels (L / R)** stacked, each a horizontal ladder. Micro-label `L` / `R` at the left in `--ink-mid`.
- **Zones by segment position:** 0…-12dB top → `--clip` (last ~3 segs), -12…-6 → `--warn`, the bulk → `--ok`,
  the floor → `--accent`-tinted? No — floor is `--ink-low`. Lit colour comes from the *level reached*, TE-style:
  green body, amber shoulder, red ceiling.
- **Peak-hold dot:** a single bright segment that holds the max for ~1.2s then decays. (USBARP didn't have this.)
- **Latching CLIP flag:** top-right, dark until a sample hits 0dBFS, then latches solid `--clip` until tapped to reset.
- **60fps**, driven off the live PCM RMS+peak tap. Motion is *instant* attack, ~300ms release (ballistics like
  a real PPM). No spring, no bounce — physical meters don't bounce.
- The big **dB number** (DSEG14, `--ink-hi`) sits under the ladders, updating with peak.

---

## 5. Controls & components

- **Record button:** large circle, `--bg-2` fill + 2px `--line` ring at rest; on record the ring fills `--accent`
  and a soft amber pulse breathes at 1Hz (the only "alive" idle animation in the app). Centre square = stop.
  Haptic tick on press (mechanical feel). Diameter ≥ 96dp — it's the primary action, make it confident.
- **Bottom sheet:** solid `--bg-1` panel, 6px top corners, a 36×4 `--ink-low` grab handle. Drags freely; **never
  locks the map/meter behind it** (carry-over from the maps work — gestures pass through where the sheet isn't).
- **File register (library):** a technical list, not cards. Each row: `TAKE 014` (DSEG7) · waveform sprite ·
  `0:18` · `-9.0 LUFS` badge · date. Hairline between rows. Monospaced metadata, left-aligned, ledger-like.
- **Mastering modules:** each chain step (NORMALIZE / PUNCH / EXPORT) is a labeled module with a hardware-style
  control — a horizontal slider with a machined thumb, or a rotary knob for DRIVE. Value in DSEG7. Toggle = a
  physical-looking switch, not a Material checkbox. Modules stack; off-modules collapse to a single labeled bar.
- **Buttons hierarchy:** primary = amber fill; secondary = `--bg-2` + line; tertiary = text only `--ink-mid`.
  Never make everything primary.
- **Icons:** geometric, 1.5dp stroke, square caps. Custom minimal set. No filled bubbly icons, no icon-tiles.

---

## 6. Motion

- Mechanical, fast, decisive. Durations 120–220ms. Easing = ease-out-quart (real things decelerate).
- **One orchestrated moment:** app open → faceplate elements stagger in 40ms apart (meter ladders fill L→R).
- The meter is the only continuously-live element. Render/master = one honest progress sweep in `--accent`.
- **No bounce, no elastic, no parallax, no decorative micro-interactions.** Restraint is the aesthetic.
- Respect `prefers-reduced-motion`: kill the record pulse + stagger, keep the meter.

---

## 7. Voice (UX writing)

Technical, terse, lowercase-friendly, never chatty. Hardware silk-screen, not marketing.
`no device` not "Please connect your device 🙂". `clip` not "Warning: audio clipping detected".
`take 014` not "Recording #14". Every word earns its place (Rams 8 & 10).

---

## 8. The AI-slop test (must pass)
If someone could say "an AI made this" — it failed. No glass, no purple gradient, no identical card grid,
no hero-metric template, no centered-everything, no icon-above-heading tiles. It should read as *engineered*.

---

## 9. How this plugs in
`frontend-design` (and any build agent) MUST read this file + `.impeccable.md` before touching UI.
This is the design context the skill asks for — audience, use cases, tone, and the concrete system above.
When a choice isn't covered here: pick the more **restrained, more aligned, more honest** option. Less, but better.
