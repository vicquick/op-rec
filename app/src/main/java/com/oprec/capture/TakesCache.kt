package com.oprec.capture

import android.content.Context
import android.util.Base64

/**
 * A snapshot of the last-seen takes list, persisted in SharedPreferences so the
 * library renders INSTANTLY on open instead of flashing "no takes yet" while the
 * root shell scans the disk (~hundreds of ms). The fresh scan then reconciles it,
 * and slow content (waveform envelopes) lazy-loads on top as before.
 */
class TakesCache(context: Context) {
    private val sp = context.getSharedPreferences("oprec_takes", Context.MODE_PRIVATE)

    fun load(): List<TakeFile> =
        (sp.getString("list", "") ?: "").split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 7) return@mapNotNull null
            val name = runCatching { String(Base64.decode(p[1], Base64.NO_WRAP)) }.getOrDefault("")
            TakeFile(
                id = p[0],
                name = name,
                sizeBytes = p[2].toLongOrNull() ?: return@mapNotNull null,
                ms = p[3].toLongOrNull() ?: 0L,
                durSec = p[4].toIntOrNull() ?: 0,
                mastered = p[5] == "1",
                dir = runCatching { String(Base64.decode(p[6], Base64.NO_WRAP)) }.getOrNull() ?: return@mapNotNull null,
            )
        }

    fun save(takes: List<TakeFile>) {
        val s = takes.joinToString("\n") { t ->
            val name = Base64.encodeToString(t.name.toByteArray(), Base64.NO_WRAP)
            "${t.id}|$name|${t.sizeBytes}|${t.ms}|${t.durSec}|${if (t.mastered) 1 else 0}|${Base64.encodeToString(t.dir.toByteArray(), Base64.NO_WRAP)}"
        }
        sp.edit().putString("list", s).apply()
    }
}
