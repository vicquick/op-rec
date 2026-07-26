package com.oprec.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

data class Preset(
    val id: String,
    val name: String,
    val lufs: Float,
    val drive: Float,
    val ceil: Float,
    val builtin: Boolean,
)

/** Built-in + user presets for the master chain, persisted in SharedPreferences. */
class PresetStore(context: Context) {
    private val sp = context.getSharedPreferences("oprec_presets", Context.MODE_PRIVATE)

    private val builtins = listOf(
        Preset("mellow", "mellow", -16f, 0f, -1f, true),
        Preset("club", "club", -9f, 3f, -1f, true),
        Preset("loud", "loud", -7f, 5f, -0.5f, true),
    )

    var customs by mutableStateOf(load()); private set

    val all: List<Preset> get() = builtins + customs

    fun find(id: String): Preset? = all.firstOrNull { it.id == id }

    fun add(name: String, lufs: Float, drive: Float, ceil: Float): Preset {
        val clean = name.replace("|", "").replace("\n", " ").trim().ifBlank { "custom" }
        val p = Preset("c${System.currentTimeMillis()}", clean, lufs, drive, ceil, false)
        customs = customs + p
        save()
        return p
    }

    fun rename(id: String, name: String) {
        val clean = name.replace("|", "").replace("\n", " ").trim().ifBlank { "custom" }
        customs = customs.map { if (it.id == id) it.copy(name = clean) else it }
        save()
    }

    fun delete(id: String) {
        customs = customs.filterNot { it.id == id }
        save()
    }

    private fun save() {
        sp.edit().putString("list", customs.joinToString("\n") { "${it.id}|${it.name}|${it.lufs}|${it.drive}|${it.ceil}" }).apply()
    }

    private fun load(): List<Preset> =
        (sp.getString("list", "") ?: "").split("\n").filter { it.isNotBlank() }.mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 5) return@mapNotNull null
            Preset(p[0], p[1], p[2].toFloatOrNull() ?: return@mapNotNull null, p[3].toFloatOrNull() ?: return@mapNotNull null, p[4].toFloatOrNull() ?: return@mapNotNull null, false)
        }
}
