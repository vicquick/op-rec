package com.oprec.ui

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.MasterEngine
import com.oprec.capture.TakeFile
import com.oprec.capture.Root
import com.oprec.capture.TakesRepo
import com.oprec.capture.WavUtil
import com.oprec.capture.WaveDb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Shared playback state so the now-playing scrub bar persists across screens.
 * Plays a take by root-copying it into app cache (no storage permission), repairing
 * the WAV header (so unfinalised takes play fully), and computing a peak envelope.
 */
class PlaybackController(private val context: Context, private val scope: CoroutineScope, private val waveDb: WaveDb) {
    var current by mutableStateOf<TakeFile?>(null); private set
    var variant by mutableStateOf("raw"); private set
    var variantLabel by mutableStateOf("raw"); private set
    var playing by mutableStateOf(false); private set
    var positionMs by mutableIntStateOf(0); private set
    var durationMs by mutableIntStateOf(1); private set
    var envelope by mutableStateOf(FloatArray(0)); private set

    private var mp: MediaPlayer? = null
    private var tick: Job? = null

    /** The skip-through order — mirrors the library's current sort. */
    private var queue: List<TakeFile> = emptyList()
    private var queueDir: String = ""

    /** Last takes dir we played from — the fallback when the queue is empty. */
    private var lastDir: String = ""

    fun setQueue(takes: List<TakeFile>, dir: String) { queue = takes; queueDir = dir }

    /**
     * Play a take's *default* track: the master version the take has saved as its
     * default (the amber-highlighted chip), else the raw capture. This is what the
     * library rows and the transport use.
     */
    fun playDefault(take: TakeFile, dir: String) {
        lastDir = dir
        playResolved(take) {
            val td = take.dir
            val v = MasterEngine.defaultMaster(td)
            if (v != null) Src("master", masterLabel(v.version), v.path, "${take.id}__m${v.version}")
            else Src("raw", "raw", take.rawPath, WaveDb.rawKey(take.id, take.sizeBytes))
        }
    }

    /** v0 is the legacy pre-versioning render — shown as "orig" everywhere. */
    private fun masterLabel(version: Int) = if (version == 0) "master orig" else "master v$version"

    fun toggle(take: TakeFile, dir: String) {
        when {
            current?.id == take.id && playing -> pause()
            current?.id == take.id && mp != null -> resume()
            else -> playDefault(take, dir)
        }
    }

    /** Play a specific mastered version (for A/B + the version picker). */
    fun playMasterVersion(take: TakeFile, path: String, version: Int) =
        playResolved(take) { Src("master", masterLabel(version), path, "${take.id}__m$version") }

    /** Explicitly play the raw capture (A/B). */
    fun playRaw(take: TakeFile, dir: String) {
        lastDir = dir
        playResolved(take) { Src("raw", "raw", take.rawPath, WaveDb.rawKey(take.id, take.sizeBytes)) }
    }

    /**
     * Next/previous take, wrapping at both ends. Uses the library's queue when it has
     * one; otherwise (or if the current take isn't in it) it reloads the takes from
     * disk so the transport still works — never a dead button.
     */
    fun skipTake(delta: Int) {
        val cur = current ?: return
        scope.launch {
            var q = queue
            var dir = queueDir
            if (q.isEmpty() || q.none { it.id == cur.id }) {
                dir = dir.ifBlank { lastDir }
                q = withContext(Dispatchers.IO) {
                    runCatching { TakesRepo.list(dir).sortedByDescending { it.ms } }.getOrDefault(emptyList())
                }
                if (q.isNotEmpty()) { queue = q; queueDir = dir }
            }
            if (q.isEmpty()) return@launch
            val i = q.indexOfFirst { it.id == cur.id }.takeIf { it >= 0 } ?: 0
            val n = q.size
            playDefault(q[((i + delta) % n + n) % n], dir)
        }
    }

    private data class Src(val variant: String, val label: String, val path: String, val cacheId: String)

    /** `resolve` runs on the IO dispatcher (it may shell out to list masters). */
    private fun playResolved(take: TakeFile, resolve: () -> Src) {
        stop()
        current = take
        envelope = FloatArray(0)
        scope.launch(Dispatchers.IO) {
            val src = runCatching { resolve() }.getOrNull() ?: run {
                withContext(Dispatchers.Main) { current = null }
                return@launch
            }
            val v = src.variant
            val label = src.label
            val srcPath = src.path
            val cacheId = src.cacheId
            withContext(Dispatchers.Main) { variant = v; variantLabel = label }
            val cache = File(context.cacheDir, "preview.wav")
            runCatching {
                // originals may be 32-bit FLAC, which Android's own player cannot be relied on to open
                if (v == "raw") TakesRepo.copyAsWav(srcPath, cache.absolutePath)
                else Root.ok("cp ${Root.q(srcPath)} ${Root.q(cache.absolutePath)} && chmod 0644 ${Root.q(cache.absolutePath)}")
            }
            WavUtil.fixHeader(cache)
            // envelope: cached → decode-if-WAV → fall back to the take's raw waveform
            // (masters are MP3/FLAC, not decodable here, but share the take's shape).
            val env = waveDb.get(cacheId)
                ?: WavUtil.envelope(cache).takeIf { it.any { s -> s > 0f } }?.also { waveDb.put(cacheId, it) }
                ?: waveDb.get(WaveDb.rawKey(take.id, take.sizeBytes))
                ?: FloatArray(0)
            val player = runCatching {
                MediaPlayer().apply {
                    setDataSource(cache.absolutePath)
                    prepare()
                    setOnCompletionListener {
                        scope.launch(Dispatchers.Main) { playing = false; positionMs = durationMs }
                    }
                    start()
                }
            }.getOrNull()
            withContext(Dispatchers.Main) {
                if (player != null) {
                    mp = player
                    durationMs = player.duration.coerceAtLeast(1)
                    envelope = env
                    playing = true
                    startTick()
                } else {
                    current = null; playing = false
                }
            }
        }
    }

    private fun startTick() {
        tick?.cancel()
        tick = scope.launch {
            while (true) {
                val m = mp ?: break
                if (playing) positionMs = runCatching { m.currentPosition }.getOrDefault(positionMs)
                delay(60)
            }
        }
    }

    fun pause() { runCatching { mp?.pause() }; playing = false }
    fun resume() { runCatching { mp?.start() }; playing = true; startTick() }

    fun seekFraction(f: Float) {
        val m = mp ?: return
        val pos = (f.coerceIn(0f, 1f) * durationMs).toInt()
        runCatching { m.seekTo(pos) }
        positionMs = pos
    }

    fun close() {
        tick?.cancel()
        runCatching { mp?.release() }
        mp = null; playing = false; positionMs = 0; current = null
    }

    private fun stop() {
        tick?.cancel()
        runCatching { mp?.release() }
        mp = null; playing = false; positionMs = 0
    }
}
