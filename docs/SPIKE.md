# P0 + P1-capture spike — PASSED (2026-06-30)

Path A (root + ALSA via tinyalsa) proven end-to-end on the OP8P
(LineageOS 23.2 / Android 16, KernelSU) with the OP-XY on USB-C.

## Kernel sees the device
```
/proc/asound/cards:
 1 [OPXY  ]: USB-Audio - OP-XY
            teenage engineering OP-XY at usb-xhci-hcd.2.auto-1, high speed
/dev/snd/pcmC1D0c            # capture node
```
`/proc/asound/card1/stream0` → Capture: iface 1, altset 1, **S32_LE, 2ch, 44100, async**.
`snd-usb-audio` is built into the stock kernel — **no custom kernel needed**.

## Capture works
- `tinycap` v1.1.1 cross-pushed from the server, compiled on-device with Termux clang
  (root + `LD_LIBRARY_PATH=$PREFIX/lib`), 30 KB binary at `/data/local/tmp/tinycap`.
- 18 s capture: `tinycap out.wav -D 1 -d 0 -c 2 -r 44100 -b 32`
  → 793,617 frames @ 44.1k = 18.00 s, `pcm_s32le`, 6.3 MB.
- `volumedetect`: mean −28.9 dB, max −14.3 dB → **real audio, not silence**.
- Test file deleted after verification.

## Build recipe (reproducible)
tinyalsa 1.1.1 sources vendored at `vendor/tinyalsa/`. Compile on-device:
```
clang -O2 -Iinclude src/pcm.c src/mixer.c src/limits.c utils/tinycap.c -o tinycap
```
Run env (root): `PATH=$PREFIX/bin:/system/bin LD_LIBRARY_PATH=$PREFIX/lib TMPDIR=/data/local/tmp`.

## Gotchas logged
- adb-over-network hangs were **wedged adb server** (stale pids + dual fork-servers on 5037/5039),
  not latency/auth. Fix: `kill -9` all `adb` pids, reconnect.
- Termux "library libz.so.1 not found" = lost lib-path env, RUNPATH not honored.
  Fix: `export LD_LIBRARY_PATH=$PREFIX/lib` (band-aid; real fix = `apt full-upgrade`).
