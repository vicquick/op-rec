package com.oprec.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.MasterEngine
import com.oprec.capture.RootTinycapBackend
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
 * Shared capture session — held at the app root so recording (and the live meter)
 * survive screen navigation. RecordScreen and the StatusStrip are both views onto it.
 */
class CaptureController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val settings: AppSettings,
    private val waveDb: WaveDb,
    private val setStore: SetStore,
) {
    val engine = MeterEngine()
    private val backend = RootTinycapBackend(context)

    var connected by mutableStateOf(false); private set
    var cardIndex by mutableStateOf<Int?>(null); private set
    /** The connected device + its native capture format (name/rate/bits for the chip). */
    var device by mutableStateOf<RootTinycapBackend.DeviceInfo?>(null); private set
    /** The device set matching the connected device — drives chip label, monitor gain, master LUFS. */
    var activeSet by mutableStateOf<DeviceSet?>(null); private set
    var recording by mutableStateOf(false); private set
    var elapsedSec by mutableFloatStateOf(0f); private set
    var pendingName by mutableStateOf<String?>(null)
    var tick by mutableIntStateOf(0); private set
    var takesVersion by mutableIntStateOf(0); private set
    var monitor by mutableStateOf(settings.monitor); private set

    private var currentTakeId: String? = null
    private var recStartMs = 0L

    /** Toggle live speaker monitoring (persists). */
    fun toggleMonitor() {
        monitor = !monitor
        settings.monitor = monitor; settings.persist()
        backend.setMonitor(monitor)
    }

    init {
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
                // device yanked mid-record → stop cleanly so the partial take gets keep/discard
                if (recording && d == null) stopRecord()
                withContext(Dispatchers.IO) { reconcileMonitor() }
                delay(1500)
            }
        }
    }

    /** Keep a monitor running when connected + idle (idempotent; auto-recovers after USB flaps). */
    private fun reconcileMonitor() {
        val d = device
        if (recording) return
        if (d != null) {
            if (backend.mode == RootTinycapBackend.Mode.IDLE) runCatching { backend.startMonitor(d.card, d.rate, d.bits) }
        } else {
            runCatching { backend.stop() }
        }
    }

    fun rescan() {
        scope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { backend.detectDevice() }.getOrNull() }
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
            // capture at the device's native format — bit-perfect, per device
            runCatching { backend.startRecord(d.card, "${settings.path}/$currentTakeId/00_raw.wav", d.rate, d.bits) }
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

    /** auto-master on stop: master to the Settings target/format (club-ish drive). */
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
                val tmp = File(context.cacheDir, "warm.wav")
                ProcessBuilder("su", "-c", "cp '${settings.path}/$id/00_raw.wav' '${tmp.absolutePath}' && chmod 0644 '${tmp.absolutePath}'").start().waitFor()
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
            if (recording) elapsedSec = (System.currentTimeMillis() - recStartMs) / 1000f
        }
        tick++
    }

    fun close() {
        runCatching { backend.close() }
    }
}
