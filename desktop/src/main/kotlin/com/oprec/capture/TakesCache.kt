package com.oprec.capture

import com.oprec.desktop.ConfigDir
import java.io.File
import java.util.Base64

/**
 * Desktop equivalent of the Android SharedPreferences snapshot: a flat file under
 * ~/.config/op-rec/ so the library renders instantly on open instead of flashing
 * "no takes yet" while the disk scan runs.
 */
class TakesCache {
    private val file = File(ConfigDir.dir, "takes_cache.txt")

    fun load(): List<TakeFile> {
        if (!file.exists()) return emptyList()
        return runCatching { file.readText() }.getOrDefault("")
            .split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
                val p = line.split("|")
                if (p.size < 7) return@mapNotNull null
                val name = runCatching { String(Base64.getDecoder().decode(p[1])) }.getOrDefault("")
                TakeFile(
                    id = p[0],
                    name = name,
                    sizeBytes = p[2].toLongOrNull() ?: return@mapNotNull null,
                    ms = p[3].toLongOrNull() ?: 0L,
                    durSec = p[4].toIntOrNull() ?: 0,
                    mastered = p[5] == "1",
                    dir = runCatching { String(Base64.getDecoder().decode(p[6])) }.getOrNull() ?: return@mapNotNull null,
                )
            }
    }

    fun save(takes: List<TakeFile>) {
        val s = takes.joinToString("\n") { t ->
            val name = Base64.getEncoder().encodeToString(t.name.toByteArray())
            "${t.id}|$name|${t.sizeBytes}|${t.ms}|${t.durSec}|${if (t.mastered) 1 else 0}|${Base64.getEncoder().encodeToString(t.dir.toByteArray())}"
        }
        runCatching { file.writeText(s) }
    }
}
