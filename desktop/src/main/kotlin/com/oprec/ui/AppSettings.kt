package com.oprec.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.desktop.ConfigDir
import java.io.File
import java.util.Properties

/**
 * Desktop equivalent of the Android AppSettings: same persisted, Compose-observable
 * fields, backed by a properties file under ~/.config/op-rec/ instead of
 * SharedPreferences. Default takes folder is ~/Music/OP-Rec.
 */
class AppSettings {
    private val file = File(ConfigDir.dir, "settings.properties")
    private val props = Properties().apply { runCatching { file.inputStream().use { load(it) } } }

    private fun str(k: String, d: String) = props.getProperty(k, d)
    private fun int(k: String, d: Int) = props.getProperty(k)?.toIntOrNull() ?: d
    private fun flt(k: String, d: Float) = props.getProperty(k)?.toFloatOrNull() ?: d
    private fun bool(k: String, d: Boolean) = props.getProperty(k)?.toBooleanStrictOrNull() ?: d

    var rate by mutableIntStateOf(int("rate", 44100))
    var bits by mutableIntStateOf(int("bits", 32))
    var targetLufs by mutableFloatStateOf(flt("lufs", -9f))
    var format by mutableStateOf(str("fmt", "mp3"))
    var flac by mutableStateOf(bool("flac", true))
    var keep by mutableStateOf(bool("keep", true))
    var auto by mutableStateOf(bool("auto", false))
    var monitor by mutableStateOf(bool("monitor", false))
    var path by mutableStateOf(str("path", ConfigDir.defaultMusicDir.absolutePath))

    fun persist() {
        props.setProperty("rate", rate.toString())
        props.setProperty("bits", bits.toString())
        props.setProperty("lufs", targetLufs.toString())
        props.setProperty("fmt", format)
        props.setProperty("flac", flac.toString())
        props.setProperty("keep", keep.toString())
        props.setProperty("auto", auto.toString())
        props.setProperty("monitor", monitor.toString())
        props.setProperty("path", path)
        runCatching { file.outputStream().use { props.store(it, "OP-Rec settings") } }
    }

    /** "44.1K" / "48K" */
    fun rateLabel(): String = if (rate % 1000 == 0) "${rate / 1000}K" else "%.1fK".format(rate / 1000f)
    fun bitsLabel(): String = "S$bits"
}

val RATES = listOf(44100, 48000, 96000)
val DEPTHS = listOf(32, 24, 16)
val LUFS_STEPS = listOf(-16f, -14f, -12f, -9f, -7f, -6f)
