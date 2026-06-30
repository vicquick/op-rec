# OP-Rec — build & architecture

## Toolchain (pinned, CI-verified)
| Piece | Version |
|------|---------|
| Gradle | 8.10.2 (CI provides via `gradle/actions/setup-gradle`) |
| Android Gradle Plugin | 8.6.1 |
| Kotlin | 2.0.21 (+ `org.jetbrains.kotlin.plugin.compose`) |
| Compose BOM | 2024.09.03 |
| JDK | 17 (temurin) |
| compileSdk / targetSdk | 35 · minSdk 31 |

No Gradle wrapper jar is committed (the server has no Gradle). CI installs Gradle via the
setup-gradle action and runs `gradle :app:assembleDebug`. To build locally with Android
Studio, let it generate the wrapper, or run with a system Gradle 8.10+.

## Module layout (`app/`)
```
com.oprec
├── MainActivity.kt              edge-to-edge, OpRecTheme { OpRecApp() }
├── ui/
│   ├── OpRecApp.kt              screen state + bottom nav (rec/takes/set)
│   ├── Ui.kt                    MicroLabel, fmtTime/fmtDb/uNum helpers
│   ├── theme/                   Color(Tok) · Type(Grotesk/Dseg14/Dseg7) · Theme
│   ├── record/
│   │   ├── RecordScreen.kt      hero: 60fps frame loop, chip, meter, dB, record btn
│   │   ├── LevelMeter.kt        MeterLadder Canvas (40 seg, zones, peak-hold)
│   │   └── MeterEngine.kt       signal sim → level/peak/clip/dB (swap for real PCM)
│   ├── library/LibraryScreen.kt take register + seeded WaveSprite
│   └── settings/SettingsScreen.kt
└── model/Take.kt                data + sampleTakes
res/font/                        hankengrotesk.ttf (variable) · dseg14/7_classic.ttf
```

## The seam for real capture (Path A)
`MeterEngine` is the single surface the meter reads (`levelL/R`, `peakL/R`, `clipped`,
`dbHold`). Slice 1 synthesises a signal. To go live:
1. Add a `CaptureBackend` interface; implement `RootTinycapBackend` using **libsu**
   (`com.github.topjohnwu.libsu:core`) to run the bundled `tinycap` against
   `/dev/snd/pcmC<N>D0c` (card index parsed from `/proc/asound/cards`).
2. Read S32_LE frames (in-process via JNI tinyalsa, or tail the capture), compute
   per-channel peak/RMS, push into `MeterEngine` instead of `signal()`.
3. Foreground service for the recording session; write `00_raw.wav` to the project folder.

## The seam for mastering
Bundle a static **ffmpeg arm64** in `assets/` (ffmpeg-kit is archived). Run the chain
per docs/PLAN.md §3 (2-pass loudnorm → `volume`+`alimiter` → mp3/flac), saving every
intermediate + `manifest.json`. The Master screen (chain modules, sliders, drive knob,
render sweep) is fully designed in `mockups/Record.dc.html` — port it next.

## CI
`.github/workflows/android.yml` → builds `app-debug.apk`, uploads as artifact `op-rec-debug`
on every push to master (docs/mockups path-ignored). Download from the run's Artifacts.
