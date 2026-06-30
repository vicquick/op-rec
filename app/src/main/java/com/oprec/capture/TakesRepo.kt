package com.oprec.capture

import android.util.Base64

/** A real recorded take on disk (/sdcard/OP-Rec/<id>/00_raw.wav). */
data class TakeFile(
    val id: String,        // folder name, e.g. take_1782846868447
    val name: String,      // display name (name.txt) or "" if unnamed
    val sizeBytes: Long,
    val ms: Long,          // epoch millis parsed from id
    val durSec: Int,       // derived from WAV size (S32/44.1k/stereo)
)

/**
 * Root-backed view of the real recordings. All access via `su` so it works
 * regardless of /sdcard scoped-storage / file ownership.
 */
object TakesRepo {
    private const val ROOT = "/sdcard/OP-Rec"
    private const val BYTES_PER_SEC = 44100L * 2 * 4 // S32_LE stereo

    private fun su(cmd: String): List<String> = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(false).start()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        out
    } catch (e: Exception) {
        emptyList()
    }

    fun list(): List<TakeFile> {
        val cmd =
            "for d in $ROOT/take_*; do w=\"\$d/00_raw.wav\"; [ -f \"\$w\" ] || continue; " +
                "sz=\$(stat -c %s \"\$w\" 2>/dev/null); nm=\$(cat \"\$d/name.txt\" 2>/dev/null); " +
                "echo \"\$(basename \$d)|\$sz|\$nm\"; done"
        return su(cmd).mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size < 2) return@mapNotNull null
            val id = parts[0]
            val size = parts[1].toLongOrNull() ?: return@mapNotNull null
            val name = if (parts.size >= 3) parts.drop(2).joinToString("|") else ""
            val ms = id.removePrefix("take_").toLongOrNull() ?: 0L
            TakeFile(id, name.trim(), size, ms, ((size - 44) / BYTES_PER_SEC).toInt().coerceAtLeast(0))
        }.sortedByDescending { it.ms }
    }

    /** Persist a display name (base64 to dodge all shell-escaping issues). */
    fun rename(id: String, name: String) {
        val b64 = Base64.encodeToString(name.toByteArray(), Base64.NO_WRAP)
        su("echo $b64 | base64 -d > '$ROOT/$id/name.txt'")
    }

    fun delete(id: String) {
        su("rm -rf '$ROOT/$id'")
    }
}
