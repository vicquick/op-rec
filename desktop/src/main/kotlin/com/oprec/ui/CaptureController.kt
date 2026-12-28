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
        scope.launch(Dispatchers.IO) { runCatching { backend.stop() }; reconcileMonitor() }
        pendingName = currentTakeId
    }

    fun confirmKeep(name: String) {
        val id = pendingName
        pendingName = null
        if (id != null) {
            if (name.isNotBlank()) scope.launch(Dispatchers.IO) { runCatching { TakesRepo.rename(settings.path, id, name) } }
            prewarm(id)
            if (settings.auto) autoMaster(id, name)
        }
        takesVersion++
    }

    private fun autoMaster(id: String, name: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val dir = "${settings.path}/$id"
                val a = MasterEngine.measure("$dir/00_raw.wav")
                MasterEngine.render("$dir/00_raw.wav", dir, MasterEngine.slug(name, id), MasterEngine.Params(settings.targetLufs, 2f, -1f, settings.format), a, settings.keep, false)
            }
        }
    }

    fun discard() {
        val id = pendingName
        pendingName = null
        if (id != null) scope.launch(Dispatchers.IO) { runCatching { TakesRepo.delete(settings.path, id) } }
        takesVersion++
    }

    /** Pre-compute + cache the waveform so the take plays back instantly. */
    private fun prewarm(id: String) {
        scope.launch(Dispatchers.IO) {
            runCatching {
                val src = File("${settings.path}/$id/00_raw.wav")
                val tmp = File.createTempFile("oprec_warm", ".wav")
                src.copyTo(tmp, overwrite = true)
                val size = tmp.length()
                WavUtil.fixHeader(tmp)
                waveDb.put(WaveDb.rawKey(id, size), WavUtil.envelope(tmp))
                tmp.delete()
            }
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
