package com.oprec.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.AlsaCaptureBackend
import com.oprec.capture.MasterEngine
import com.oprec.capture.TakesRepo
import com.oprec.capture.WavUtil
import com.oprec.capture.WaveDb
import com.oprec.ui.record.Intensity
import com.oprec.ui.record.MeterEngine
import com.oprec.ui.record.introEase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/**
 * Shared capture session — desktop mirror of the Android CaptureController. Same
 * public surface (RecordScreen/StatusStrip/SettingsScreen drive it identically),
 * backed by [AlsaCaptureBackend] (arecord) instead of RootTinycapBackend.
 */
class CaptureController(
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val waveDb: WaveDb,
    private val setStore: SetStore,
    private val backend: AlsaCaptureBackend = AlsaCaptureBackend(),
) {
    val engine = MeterEngine()

    var connected by mutableStateOf(false); private set
    var cardIndex by mutableStateOf<Int?>(null); private set
    var device by mutableStateOf<AlsaCaptureBackend.DeviceInfo?>(null); private set
    var activeSet by mutableStateOf<DeviceSet?>(null); private set
    var recording by mutableStateOf(false); private set
    var elapsedSec by mutableFloatStateOf(0f); private set
    var pendingName by mutableStateOf<String?>(null)
    var tick by mutableIntStateOf(0); private set
    var takesVersion by mutableIntStateOf(0); private set
    var monitor by mutableStateOf(settings.monitor); private set

    /** Shown in Settings → capture → backend. */
    val backendLabel = "ALSA · arecord"

    private var shown = 0L
    private var stopping: Job? = null
    private var recordedFrom: String? = null
    private var currentTakeId: String? = null
    private var recStartMs = 0L

    fun toggleMonitor() {
        monitor = !monitor
        settings.monitor = monitor; settings.persist()
        backend.setMonitor(monitor)
    }

    init {
        backend.isKnown = { setStore.matching(it) != null }
        backend.setMonitor(settings.monitor)
        backend.onLevel = { l, r -> engine.feed(l, r) }
        scope.launch {
            while (true) {
                val d = withContext(Dispatchers.IO) { runCatching { backend.detectDevice() }.getOrNull() }
                device = d
                connected = d != null
                cardIndex = d?.card
                engine.external = d != null
                activeSet = d?.let { setStore.matching(it.rawName) }
                backend.setMonitorGain(activeSet?.gainDb ?: 0f)
                // arecord ends by itself when its device is unplugged
                val died = elapsedSec >= 1f && backend.mode == AlsaCaptureBackend.Mode.IDLE
                if (recording && (d == null || died)) stopRecord()
                withContext(Dispatchers.IO) { reconcileMonitor() }
                delay(1500)
            }
        }
    }

    private fun reconcileMonitor() {
        val d = device
        if (recording) return
        if (d != null) {
            // also restart when another device was chosen or plugged in, or the meters keep
            // showing the old input under the new name
            if (backend.mode == AlsaCaptureBackend.Mode.IDLE || backend.source != d.card to d.dev) runCatching { backend.startMonitor(d.card, d.dev, settings.rate) }
        } else {
            runCatching { backend.stop() }
        }
    }

    /** Device chip tap: re-detect, or cycle to the next candidate when several are seen. */
    fun rescan() {
        scope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { backend.cycleDevice() }.getOrNull() }
            device = d; connected = d != null; cardIndex = d?.card; engine.external = d != null
            activeSet = d?.let { setStore.matching(it.rawName) }
            backend.setMonitorGain(activeSet?.gainDb ?: 0f)
            withContext(Dispatchers.IO) { reconcileMonitor() }
        }
    }

    fun startRecord() {
        val d = device ?: return
        val ms = System.currentTimeMillis()
        currentTakeId = "take_$ms"
        recStartMs = ms; elapsedSec = 0f; recording = true
        scope.launch(Dispatchers.IO) {
            runCatching { backend.startRecord(d.card, d.dev, "${settings.path}/$currentTakeId/00_raw.wav", settings.rate) }
        }
    }

    fun stopRecord() {
        recording = false
        recordedFrom = activeSet?.name?.replace('\n', ' ') ?: device?.name
        stopping = scope.launch(Dispatchers.IO) { runCatching { backend.stop() }; reconcileMonitor() }
        pendingName = currentTakeId
    }

    /** Names the take, then does the slow parts in the background: FLAC, waveform, auto-master. */
    fun confirmKeep(name: String) {
        val id = pendingName ?: return
        val from = recordedFrom
        pendingName = null
        scope.launch {
            val take = withContext(Dispatchers.IO) {
                stopping?.join()
                val fresh = TakesRepo.load(File(settings.path, id)) ?: return@withContext null
                runCatching { TakesRepo.rename(fresh, name, from) }.getOrDefault(fresh)
            }
            takesVersion++
            if (take == null) return@launch
            withContext(Dispatchers.IO) {
                val kept = if (settings.flac) runCatching { TakesRepo.compress(take) }.getOrDefault(take) else take
                waveDb.rawEnvelope(kept.id, kept.sizeBytes, File(kept.rawPath))
                if (settings.auto) runCatching {
                    val a = MasterEngine.measure(kept.rawPath, kept.id)
                    val stem = TakesRepo.safeName(kept.name).ifEmpty { "take" }
                    MasterEngine.render(kept.rawPath, kept.dir, stem, MasterEngine.Params(settings.targetLufs, 2f, -1f, settings.format), a, settings.keep, false)
                }
            }
            takesVersion++
        }
    }

    fun discard() {
        val id = pendingName ?: return
        pendingName = null
        scope.launch {
            withContext(Dispatchers.IO) {
                stopping?.join()
                TakesRepo.load(File(settings.path, id))?.let { TakesRepo.delete(it) }
            }
            takesVersion++
        }
    }

    /** Driven each frame by CaptureLoop (always composed at app root). */
    fun step(dt: Float, t: Float, now: Long, introUntil: Long) {
        if (now < introUntil) {
            engine.intro(introEase((1f - (introUntil - now) / 4.8e8f).coerceIn(0f, 1f)))
        } else {
            engine.step(dt, t, Intensity.Calm, connected)
            // whole seconds, as shown, so the clock redraws once a second
            if (recording) elapsedSec = ((System.currentTimeMillis() - recStartMs) / 1000).toFloat()
        }
        // redraw only when a segment or a digit changes
        val picture = engine.picture()
        if (picture != shown) { shown = picture; tick++ }
    }

    fun close() {
        runCatching { backend.close() }
    }
}
