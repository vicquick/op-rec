# How OP-Rec is built

## Tools

JDK 17, Gradle 8.10.2, Kotlin 2.0.21, Compose. Android also needs SDK platform 35 and
build-tools 35. There is no Gradle wrapper in the repository, so install Gradle yourself, for
example with [mise](https://mise.jdx.dev):

```sh
mise exec java@temurin-17 gradle@8.10.2 -- gradle :desktop:run
```

`scripts/setup-android-build.sh` sets up the Android SDK, `scripts/build-install.sh` puts a debug
build on a connected phone.

## Two apps, one design

`app/` is the Android app and `desktop/` the Linux app. They share the design and most of the
structure, but not the code: a fix in one usually has to be made in the other as well.

| Part | Linux | Android |
|---|---|---|
| Recording | `arecord` | bundled `tinycap`, run as root |
| Live sound | JavaSound | AudioTrack |
| Mastering | `ffmpeg` from the system | ffmpeg copied from Termux |

| File | Job |
|---|---|
| `capture/AlsaCaptureBackend.kt` | finds devices, reads the audio, writes the WAV (Linux) |
| `capture/RootTinycapBackend.kt` | the same on Android |
| `capture/MasterEngine.kt` | measures loudness and renders masters |
| `ui/CaptureController.kt` | picks the device, starts and stops recording |
| `ui/record/MeterEngine.kt` | turns levels into what the bars show |

The look is described in [DESIGN-SYSTEM.md](DESIGN-SYSTEM.md).

Two rules in the Linux app are easy to break:

- The audio thread writes the recording before anything else, and never waits for the speakers.
- The window is only redrawn when something on it changes. Read levels inside the drawing code of
  the part that shows them, not in the screen around it.

## Tests

`gradle :desktop:test` runs the real code against a stand-in for `arecord` and the real `ffmpeg`:
plugging in and unplugging the OP-XY, mastering to the chosen loudness, and repairing WAV files.

On every push and pull request, GitHub runs these tests, builds both apps, installs the Linux
packages on clean Ubuntu, Debian, Fedora and Arch systems, and checks that the window opens.
Recording on Android has no automatic test, because it needs a rooted phone.

## Release

1. Set the version in `app/build.gradle.kts` (also raise `versionCode`), `desktop/build.gradle.kts`
   and both `SettingsScreen.kt`.
2. Update `CHANGELOG.md` and `docs/RELEASE_NOTES.md`.
3. Push a tag such as `v0.3.0`. When all tests pass, GitHub builds the files and drafts a release.
4. Try the files, then publish the draft.

The APK is signed with a key stored in the repository secrets `OPREC_KEYSTORE_B64` and
`OPREC_KEYSTORE_PASSWORD`. Without them, for example in a fork, the release has no APK.
