package com.oprec.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.DeletedTake
import com.oprec.capture.TakeFile
import com.oprec.capture.TakesCache
import com.oprec.capture.TakesRepo
import com.oprec.capture.WaveDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * App-level holder for the takes list + their waveform envelopes. Lives at the
 * root (like the playback/capture controllers) so the list stays HOT across
 * navigation — leaving and reopening the library never re-scans from cold, so
 * there's no "no takes yet" flash. Seeded instantly from the persisted snapshot,
 * reconciled by a real root scan, with slow content (envelopes) lazy-loaded on top.
 */
class TakesController(
    context: Context,
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val waveDb: WaveDb,
    private val root: RootAccess,
) {
    private val cache = TakesCache(context)

    var takes by mutableStateOf(cache.load()); private set
    var envs by mutableStateOf<Map<String, FloatArray>>(emptyMap()); private set
    var loaded by mutableStateOf(false); private set

    /** Recently deleted takes, newest first. */
    var deleted by mutableStateOf<List<DeletedTake>>(emptyList()); private set

    /** Progress of [tidyAll], null when it is not running. */
    var tidying by mutableStateOf<String?>(null); private set
    var tidyResult by mutableStateOf<String?>(null); private set

    /** Brings all takes from before 0.3 to the current layout, one after the other. */
    fun tidyAll() {
        if (tidying != null) return
        tidying = "looking"
        tidyResult = null
        scope.launch {
            if (!root.check()) {
                tidying = null
                tidyResult = "no root access"
                return@launch
            }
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
            // the list on screen stays as it was, an empty answer without root means nothing
            if (!root.check()) { loaded = true; return@launch }
            val result = withContext(Dispatchers.IO) {
                var r = runCatching { TakesRepo.list(settings.path) }.getOrDefault(emptyList())
                var tries = 0
                // a root shell can come back empty under contention — retry before believing it
                while (r.isEmpty() && takes.isNotEmpty() && tries < 3) {
                    delay(400)
                    r = runCatching { TakesRepo.list(settings.path) }.getOrDefault(emptyList())
                    tries++
                }
                r
            }
            if (result.isNotEmpty() || takes.isEmpty()) {
                takes = result
                withContext(Dispatchers.IO) { runCatching { cache.save(result) } }
            }
            loaded = true
            deleted = withContext(Dispatchers.IO) {
                TakesRepo.emptyOldTrash(settings.path)
                TakesRepo.deleted(settings.path)
            }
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
                        // prefer the take's mastered waveform, fall back to the raw
                        val e = (if (t.mastered) waveDb.getMasterEnv(t.id) else null)
                            ?: waveDb.rawEnvelope(t)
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
