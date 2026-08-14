package com.oprec.capture

import java.io.File

/** A real recorded take on disk (<dir>/<id>/00_raw.wav). */
data class TakeFile(
    val id: String,        // folder name, e.g. take_1782846868447
    val name: String,      // display name (name.txt) or "" if unnamed
    val sizeBytes: Long,
    val ms: Long,          // epoch millis parsed from id
    val durSec: Int,       // real duration from the WAV header byte_rate + size
    val mastered: Boolean, // a 05_master.* exists
)

/**
 * Desktop equivalent of the Android TakesRepo: plain filesystem scan, no root shell
 * needed (the process already owns the files under ~/Music/OP-Rec).
 */
object TakesRepo {

    fun list(dir: String): List<TakeFile> {
        val root = File(dir)
        val dirs = root.listFiles { f -> f.isDirectory && f.name.startsWith("take_") } ?: return emptyList()
        return dirs.mapNotNull { d ->
            val wav = File(d, "00_raw.wav")
            if (!wav.isFile) return@mapNotNull null
            val size = wav.length()
            val header = ByteArray(44)
            runCatching {
                wav.inputStream().use { it.read(header) }
            }
            val name = runCatching { File(d, "name.txt").readText().trim() }.getOrDefault("")
            val mastered = d.listFiles { f ->
                f.isFile && (Regex("_master\\d+\\.(mp3|flac)$").containsMatchIn(f.name) || f.name.startsWith("05_master."))
            }?.isNotEmpty() ?: false
            val id = d.name
            val ms = id.removePrefix("take_").toLongOrNull() ?: 0L
            TakeFile(id, name, size, ms, WavUtil.durationSec(header, size), mastered)
        }
    }

    /** Persist a display name. */
    fun rename(dir: String, id: String, name: String) {
        runCatching { File("$dir/$id/name.txt").writeText(name) }
    }

    fun delete(dir: String, id: String) {
        runCatching { File("$dir/$id").deleteRecursively() }
    }
}
