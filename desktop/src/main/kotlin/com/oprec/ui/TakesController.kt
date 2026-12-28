package com.oprec.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.TakesCache
import com.oprec.capture.TakesRepo
import com.oprec.capture.WaveDb
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-level holder for the takes list + their waveform envelopes — desktop mirror
 * of the Android TakesController (no Context needed; the cache lives under
 * ~/.config/op-rec/).
 */
class TakesController(
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val waveDb: WaveDb,
) {
    private val cache = TakesCache()

    var takes by mutableStateOf(cache.load()); private set
    var envs by mutableStateOf<Map<String, FloatArray>>(emptyMap()); private set
    var loaded by mutableStateOf(false); private set

    private var envJob: Job? = null

    fun refresh() {
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { TakesRepo.list(settings.path) }.getOrDefault(emptyList())
            }
            if (result.isNotEmpty() || takes.isEmpty()) {
                takes = result
                withContext(Dispatchers.IO) { runCatching { cache.save(result) } }
            }
            loaded = true
            loadEnvs()
        }
    }

    private fun loadEnvs() {
        envJob?.cancel()
        envJob = scope.launch {
            repeat(8) {
                val snap = takes
                val m = withContext(Dispatchers.IO) {
                    snap.mapNotNull { t ->
                        val e = (if (t.mastered) waveDb.getMasterEnv(t.id) else null)
                            ?: waveDb.rawEnvelope(t.id, t.sizeBytes, File(settings.path, "${t.id}/00_raw.wav"))
                        e?.let { t.id to it }
                    }.toMap()
                }
                envs = m
                if (m.size >= snap.size || snap.isEmpty()) return@launch
                delay(700)
            }
        }
    }
}
