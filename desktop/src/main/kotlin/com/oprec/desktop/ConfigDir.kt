package com.oprec.desktop

import java.io.File

/** ~/.config/op-rec — settings, presets, device sets, the takes cache + waveform db. */
object ConfigDir {
    val dir: File = File(System.getProperty("user.home"), ".config/op-rec").apply { mkdirs() }

    /** ~/Music/OP-Rec — the default takes folder (mirrors Android's /sdcard/OP-Rec default). */
    val defaultMusicDir: File = File(System.getProperty("user.home"), "Music/OP-Rec").apply { mkdirs() }
}
