package com.oprec.ui

import android.content.Context
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * A per-device "set": a named profile matched against the ALSA device name (not a
 * per-unit id, so any OP-XY / SP-404 registers the same). Carries the live-hearing
 * monitor gain and the master target for that instrument.
 */
data class DeviceSet(
    val id: String,
    val name: String,     // chip label (may contain '\n' for a 2-line name)
    val match: String,    // case-insensitive substring matched against the ALSA name
    val gainDb: Float,    // monitor makeup gain
    val lufs: Float,      // master target
    val format: String,   // mp3 / flac
    val builtin: Boolean,
)

/**
 * Editable device sets, persisted. Seeded from built-ins; edits (gain/lufs/format/
 * name) and custom sets survive. Built-ins can be edited but not deleted.
 */
class SetStore(context: Context) {
    private val sp = context.getSharedPreferences("oprec_sets", Context.MODE_PRIVATE)

    private val builtins = listOf(
        DeviceSet("op-xy", "OP-XY", "OP-XY", 0f, -9f, "mp3", true),
        DeviceSet("sp404", "SP-404 MK2", "SP-404", 18f, -9f, "mp3", true),
        // Touch 2 streams full-scale digital over USB — no makeup gain needed
        DeviceSet("touch2", "Touch 2", "Daisy", 0f, -9f, "mp3", true),
    )

    var sets by mutableStateOf(load()); private set

    init {
        // one-time: pre-USB-firmware Touch 2 gains (+6 default, +30 hand-cranked
        // against the old quiet path) are way too hot for the digital-level USB
        // stream — reset to unity; also shorten the old two-line name
        if (!sp.getBoolean("mig_touch2_v2", false)) {
            sp.edit().putBoolean("mig_touch2_v2", true).apply()
            if (sets.any { it.id == "touch2" }) {
                sets = sets.map {
                    if (it.id == "touch2") it.copy(gainDb = 0f, name = "Touch 2") else it
                }
                save()
            }
        }
        // MicroFreak is USB-MIDI only (no audio interface) — set removed
        if (sets.any { it.id == "microfreak" }) {
            sets = sets.filterNot { it.id == "microfreak" }
            save()
        }
    }

    val all: List<DeviceSet> get() = sets

    /** The set whose match token appears in the device's ALSA name. */
    fun matching(rawName: String): DeviceSet? =
        sets.firstOrNull { it.match.isNotBlank() && rawName.contains(it.match, ignoreCase = true) }

    fun find(id: String): DeviceSet? = sets.firstOrNull { it.id == id }

    fun update(id: String, gainDb: Float, lufs: Float, format: String) {
        sets = sets.map { if (it.id == id) it.copy(gainDb = gainDb, lufs = lufs, format = format) else it }
        save()
    }

    fun rename(id: String, name: String) {
        val clean = name.replace("|", "").trim().ifBlank { "set" }
        sets = sets.map { if (it.id == id) it.copy(name = clean) else it }
        save()
    }

    /** Snapshot a connected device (its ALSA name = the match token) as a new set. */
    fun add(name: String, match: String, gainDb: Float, lufs: Float, format: String): DeviceSet {
        val clean = name.replace("|", "").trim().ifBlank { "set" }
        val s = DeviceSet("c${System.currentTimeMillis()}", clean, match.trim(), gainDb, lufs, format, false)
        sets = sets + s
        save()
        return s
    }

    fun delete(id: String) {
        sets = sets.filterNot { it.id == id && !it.builtin }
        save()
    }

    private fun enc(s: String) = Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP)
    private fun dec(s: String) = runCatching { String(Base64.decode(s, Base64.NO_WRAP)) }.getOrDefault("")

    private fun save() {
        sp.edit().putString(
            "sets",
            sets.joinToString("\n") { "${it.id}|${enc(it.name)}|${enc(it.match)}|${it.gainDb}|${it.lufs}|${it.format}|${if (it.builtin) 1 else 0}" },
        ).apply()
    }

    private fun load(): List<DeviceSet> {
        val raw = sp.getString("sets", "") ?: ""
        if (raw.isBlank()) return builtins
        val stored = raw.split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 7) return@mapNotNull null
            DeviceSet(
                p[0], dec(p[1]), dec(p[2]),
                p[3].toFloatOrNull() ?: return@mapNotNull null,
                p[4].toFloatOrNull() ?: return@mapNotNull null,
                p[5], p[6] == "1",
            )
        }
        // ensure any newly-added built-ins appear even if the store predates them
        val missing = builtins.filter { b -> stored.none { it.id == b.id } }
        return stored + missing
    }
}
