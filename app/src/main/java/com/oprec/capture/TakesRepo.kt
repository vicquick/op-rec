package com.oprec.capture

import android.util.Base64

/** A real recorded take on disk (<dir>/<id>/00_raw.wav). */
data class TakeFile(
    val id: String,        // folder name, e.g. take_1782846868447
    val name: String,      // display name (name.txt) or "" if unnamed
    val sizeBytes: Long,
    val ms: Long,          // epoch millis parsed from id
    val durSec: Int,       // real duration from the WAV header byte_rate + size
    val mastered: Boolean, // a 05_master.* exists
)

/** Root-backed view of the real recordings under a configurable directory. */
object TakesRepo {

    private fun su(cmd: String): List<String> = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(false).start()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        out
    } catch (e: Exception) {
        emptyList()
    }

    fun list(dir: String): List<TakeFile> {
        val cmd =
            "for d in $dir/take_*; do w=\"\$d/00_raw.wav\"; [ -f \"\$w\" ] || continue; " +
                "sz=\$(stat -c %s \"\$w\" 2>/dev/null); nm=\$(cat \"\$d/name.txt\" 2>/dev/null); " +
                "hd=\$(dd if=\"\$w\" bs=44 count=1 2>/dev/null | base64); " +
                "m=0; for f in \"\$d\"/*_master*.mp3 \"\$d\"/*_master*.flac \"\$d\"/05_master.*; do [ -f \"\$f\" ] && m=1; done; " +
                "echo \"\$(basename \$d)|\$sz|\$hd|\$m|\$nm\"; done"
        return su(cmd).mapNotNull { line ->
            val parts = line.split("|")
            if (parts.size < 4) return@mapNotNull null
            val id = parts[0]
            val size = parts[1].toLongOrNull() ?: return@mapNotNull null
            val header = runCatching { Base64.decode(parts[2], Base64.DEFAULT) }.getOrNull() ?: ByteArray(0)
            val mastered = parts[3] == "1"
            val name = if (parts.size >= 5) parts.drop(4).joinToString("|") else ""
            val ms = id.removePrefix("take_").toLongOrNull() ?: 0L
            TakeFile(id, name.trim(), size, ms, WavUtil.durationSec(header, size), mastered)
        }
    }

    /** Persist a display name (base64 to dodge all shell-escaping issues). */
    fun rename(dir: String, id: String, name: String) {
        val b64 = Base64.encodeToString(name.toByteArray(), Base64.NO_WRAP)
        su("echo $b64 | base64 -d > '$dir/$id/name.txt'")
    }

    fun delete(dir: String, id: String) {
        su("rm -rf '$dir/$id'")
    }
}
