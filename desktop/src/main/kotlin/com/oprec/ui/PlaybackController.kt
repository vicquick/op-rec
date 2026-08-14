package com.oprec.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.TakeFile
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
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

/**
 * Desktop equivalent of the Android PlaybackController: same public surface (the
 * now-playing bar, the faceplate player and the master screen A/B all drive it
 * identically), backed by javax.sound.sampled instead of MediaPlayer. Masters
 * (mp3/flac) are transcoded to a scratch WAV via ffmpeg first — javax.sound only
 * speaks PCM containers natively.
 */
class PlaybackController(private val scope: CoroutineScope, private val waveDb: WaveDb) {
    var current by mutableStateOf<TakeFile?>(null); private set
    var variant by mutableStateOf("raw"); private set
    var variantLabel by mutableStateOf("raw"); private set
    var playing by mutableStateOf(false); private set
    var positionMs by mutableIntStateOf(0); private set
    var durationMs by mutableIntStateOf(1); private set
    var envelope by mutableStateOf(FloatArray(0)); private set

    private var clip: Clip? = null
    private var tick: Job? = null

    private var queue: List<TakeFile> = emptyList()
    private var queueDir: String = ""
    private var lastDir: String = ""

    fun setQueue(takes: List<TakeFile>, dir: String) { queue = takes; queueDir = dir }

    fun playDefault(take: TakeFile, dir: String) {
        lastDir = dir
        playResolved(take) {
            val td = "$dir/${take.id}"
            val v = com.oprec.capture.MasterEngine.defaultMaster(td)
            if (v != null) Src("master", masterLabel(v.version), v.path, "${take.id}__m${v.version}")
            else Src("raw", "raw", "$td/00_raw.wav", WaveDb.rawKey(take.id, take.sizeBytes))
        }
    }

    private fun masterLabel(version: Int) = if (version == 0) "master orig" else "master v$version"

    fun toggle(take: TakeFile, dir: String) {
        when {
            current?.id == take.id && playing -> pause()
            current?.id == take.id && clip != null -> resume()
            else -> playDefault(take, dir)
        }
    }

    fun playMasterVersion(take: TakeFile, path: String, version: Int) =
        playResolved(take) { Src("master", masterLabel(version), path, "${take.id}__m$version") }

    fun playRaw(take: TakeFile, dir: String) {
        lastDir = dir
        playResolved(take) { Src("raw", "raw", "$dir/${take.id}/00_raw.wav", WaveDb.rawKey(take.id, take.sizeBytes)) }
    }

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

    private fun playResolved(take: TakeFile, resolve: () -> Src) {
        stop()
        current = take
        envelope = FloatArray(0)
        scope.launch(Dispatchers.IO) {
            val src = runCatching { resolve() }.getOrNull() ?: run {
                withContext(Dispatchers.Main) { current = null }
                return@launch
            }
            withContext(Dispatchers.Main) { variant = src.variant; variantLabel = src.label }
            val scratch = File.createTempFile("oprec_preview", ".wav")
            val ok = runCatching {
                if (src.path.endsWith(".wav")) {
                    File(src.path).copyTo(scratch, overwrite = true)
                    WavUtil.fixHeader(scratch)
                } else {
                    val p = ProcessBuilder("ffmpeg", "-y", "-i", src.path, "-f", "wav", scratch.absolutePath)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                    p.waitFor()
                }
                true
            }.getOrDefault(false)
            if (!ok || scratch.length() < 44) {
                withContext(Dispatchers.Main) { current = null }
                return@launch
            }
            val env = waveDb.get(src.cacheId)
                ?: WavUtil.envelope(scratch).takeIf { it.any { s -> s > 0f } }?.also { waveDb.put(src.cacheId, it) }
                ?: waveDb.get(WaveDb.rawKey(take.id, take.sizeBytes))
                ?: FloatArray(0)
            val opened = runCatching {
                var ais = AudioSystem.getAudioInputStream(scratch)
                // Clip playback is only reliably supported for 16-bit PCM across mixers —
                // captures/masters can be 24/32-bit, so convert down before opening.
                val src = ais.format
                if (src.sampleSizeInBits != 16) {
                    val target = AudioFormat(src.sampleRate, 16, src.channels, true, false)
                    ais = AudioSystem.getAudioInputStream(target, ais)
                }
                val c = AudioSystem.getClip()
                c.open(ais)
                c.start()
                c
            }.getOrNull()
            scratch.delete()
            withContext(Dispatchers.Main) {
                if (opened != null) {
                    clip = opened
                    durationMs = (opened.microsecondLength / 1000).toInt().coerceAtLeast(1)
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
                val c = clip ?: break
                if (playing) {
                    positionMs = (c.microsecondPosition / 1000).toInt()
                    if (positionMs >= durationMs - 40) {
                        positionMs = durationMs
                        playing = false
                    }
                }
                delay(60)
            }
        }
    }

    fun pause() { runCatching { clip?.stop() }; playing = false }
    fun resume() { runCatching { clip?.start() }; playing = true; startTick() }

    fun seekFraction(f: Float) {
        val c = clip ?: return
        val frame = (f.coerceIn(0f, 1f) * c.frameLength).toInt()
        runCatching { c.framePosition = frame }
        positionMs = (f.coerceIn(0f, 1f) * durationMs).toInt()
    }

    fun close() {
        tick?.cancel()
        runCatching { clip?.close() }
        clip = null; playing = false; positionMs = 0; current = null
    }

    private fun stop() {
        tick?.cancel()
        runCatching { clip?.close() }
        clip = null; playing = false; positionMs = 0
    }
}
