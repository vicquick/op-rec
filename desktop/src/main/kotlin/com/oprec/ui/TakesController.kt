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

    /** Progress of [tidyAll], null when it is not running. */
    var tidying by mutableStateOf<String?>(null); private set
    var tidyResult by mutableStateOf<String?>(null); private set

    /** Brings all takes from before 0.3 to the current layout, one after the other. */
    fun tidyAll() {
        if (tidying != null) return
        tidying = "looking"
        tidyResult = null
        scope.launch {
            val old = withContext(Dispatchers.IO) { TakesRepo.old(TakesRepo.list(settings.path)) }
            var failed = 0
            old.forEachIndexed { i, t ->
                tidying = "${i + 1} of ${old.size}"
                val ok = withContext(Dispatchers.IO) { runCatching { TakesRepo.tidy(t, settings.flac) }.isSuccess }
                if (!ok) failed++
            }
            tidying = null
            tidyResult = when {
                old.isEmpty() -> "all tidy"
                failed > 0 -> "$failed failed, nothing lost"
                else -> "${old.size} done"
            }
            refresh()
        }
    }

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
                            ?: waveDb.rawEnvelope(t.id, t.sizeBytes, File(t.rawPath))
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
