Fixes the Linux version: plugging in the OP-XY while OP-Rec is open now switches the meters to it. Before, the name changed but the bars stayed on the old input. Android is unchanged.

- **Android:** `.apk`, for a **rooted** phone with Android 12 or newer (arm64). Mastering needs ffmpeg, see the README.
- **Debian, Ubuntu:** `.deb`
- **Other Linux (x86-64):** `.tar.gz`, unpack it and run `op-rec/bin/op-rec`

The Linux version needs `arecord` (alsa-utils) and `ffmpeg`. Java is included.

If you have an APK from before v0.2.1-r1, uninstall it first: the signing key changed.
