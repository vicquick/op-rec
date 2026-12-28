package com.oprec.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Persisted, Compose-observable app settings. Capture params (rate/bits) feed the
 * tinycap backend; master defaults feed the (coming) ffmpeg chain. Every setter
 * persists immediately to SharedPreferences.
 */
class AppSettings(context: Context) {
    private val sp = context.getSharedPreferences("oprec", Context.MODE_PRIVATE)

    var rate by mutableIntStateOf(sp.getInt("rate", 44100))
    var bits by mutableIntStateOf(sp.getInt("bits", 32))
    var targetLufs by mutableFloatStateOf(sp.getFloat("lufs", -9f))
    var format by mutableStateOf(sp.getString("fmt", "mp3") ?: "mp3")
    var flac by mutableStateOf(sp.getBoolean("flac", true))
    var keep by mutableStateOf(sp.getBoolean("keep", true))
    var auto by mutableStateOf(sp.getBoolean("auto", false))
    var monitor by mutableStateOf(sp.getBoolean("monitor", false))
    var path by mutableStateOf(sp.getString("path", "/sdcard/OP-Rec") ?: "/sdcard/OP-Rec")

    fun persist() {
        sp.edit()
            .putInt("rate", rate).putInt("bits", bits).putFloat("lufs", targetLufs)
            .putString("fmt", format).putBoolean("flac", flac).putBoolean("keep", keep).putBoolean("auto", auto)
            .putBoolean("monitor", monitor)
            .putString("path", path)
            .apply()
    }

    /** "44.1K" / "48K" */
    fun rateLabel(): String = if (rate % 1000 == 0) "${rate / 1000}K" else "%.1fK".format(rate / 1000f)
    fun bitsLabel(): String = "S$bits"
}

val RATES = listOf(44100, 48000, 96000)
val DEPTHS = listOf(32, 24, 16)
val LUFS_STEPS = listOf(-16f, -14f, -12f, -9f, -7f, -6f)
