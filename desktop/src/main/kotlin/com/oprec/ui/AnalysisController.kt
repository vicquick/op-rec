package com.oprec.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.MasterEngine
import com.oprec.capture.TakeFile
import com.oprec.capture.WaveDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * Batch loudness analysis for the whole library. Lives in the app scope, so it keeps
 * running while you browse, play or master — the progress panel is a status readout,
 * not a modal. Results land in [WaveDb] so a take never gets measured twice.
 *
 * Runs [WORKERS] measures at once: ffmpeg loudnorm is CPU-bound and the phone has
 * cores to spare, but each one is a root shell, so the count stays low — hammering
 * `su` is what makes concurrent calls come back empty.
 */
class AnalysisController(
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val waveDb: WaveDb,
) {
    var running by mutableStateOf(false); private set
    var total by mutableIntStateOf(0); private set
    var done by mutableIntStateOf(0); private set
    var currentName by mutableStateOf(""); private set
    /** Takes skipped because they already had a valid cached analysis. */
    var cached by mutableIntStateOf(0); private set
    /** Set when a run ends; the panel shows it briefly then the user dismisses it. */
    var summary by mutableStateOf<String?>(null); private set

    private var job: Job? = null

    // fractional progress (0..1) of each still-running measure, so the overall bar
    // creeps up smoothly instead of jumping a whole take at a time.
    private val inFlight = mutableStateMapOf<String, Float>()

    val fraction: Float get() {
        if (total <= 0) return 0f
        val partial = inFlight.values.sum()
        return ((done + partial) / total).coerceIn(0f, 1f)
    }

    /** percent 0..100 for compact readouts. */
    val percent: Int get() = (fraction * 100).toInt()

    /** Analyse every take with no valid cached analysis — or all of them when [force]. */
    fun analyseAll(takes: List<TakeFile>, force: Boolean = false) {
        if (running) return
        val pending = if (force) takes else takes.filter { waveDb.getAnalysis(it.id, it.sizeBytes) == null }
        cached = takes.size - pending.size
        if (pending.isEmpty()) {
            summary = "all ${takes.size} takes already analysed"
            return
        }
        running = true
        summary = null
        done = 0
        inFlight.clear()
        total = pending.size
        currentName = pending.first().name.ifBlank { "untitled" }
        val gate = Semaphore(WORKERS)
        job = scope.launch {
            var ok = 0
            val results = pending.map { t ->
                async(Dispatchers.IO) {
                    gate.withPermit {
                        withContext(Dispatchers.Main) { inFlight[t.id] = 0f }
                        val a = runCatching {
                            MasterEngine.measure("${settings.path}/${t.id}/00_raw.wav", t.id, t.durSec) { p ->
                                inFlight[t.id] = p
                            }
                        }.getOrNull()
                        if (a != null) waveDb.putAnalysis(t.id, t.sizeBytes, a)
                        withContext(Dispatchers.Main) {
                            inFlight.remove(t.id)
                            done++
                            currentName = t.name.ifBlank { "untitled" }
                        }
                        a != null
                    }
                }
            }.awaitAll()
            ok = results.count { it }
            running = false
            val skipped = if (cached > 0) " · $cached already cached" else ""
            summary = if (ok == total) {
                "analysed $ok takes$skipped"
            } else {
                "analysed $ok of $total — ${total - ok} failed$skipped"
            }
        }
    }

    fun cancel() {
        job?.cancel()
        job = null
        running = false
        summary = if (done > 0) "stopped after $done of $total" else null
    }

    fun dismiss() { summary = null }

    fun close() { job?.cancel() }

    private companion object { const val WORKERS = 3 }
}
