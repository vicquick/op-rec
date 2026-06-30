package com.oprec.ui

import android.content.Context
import android.media.MediaPlayer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.oprec.capture.TakeFile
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
    var playing by mutableStateOf(false); private set
    var positionMs by mutableIntStateOf(0); private set
    var durationMs by mutableIntStateOf(1); private set
    var envelope by mutableStateOf(FloatArray(0)); private set

    private var mp: MediaPlayer? = null
    private var tick: Job? = null

    fun toggle(take: TakeFile, dir: String) {
        when {
            current?.id == take.id && playing -> pause()
            current?.id == take.id && mp != null -> resume()
            else -> play(take, dir)
        }
    }

    private fun play(take: TakeFile, dir: String) {
        stop()
        current = take
        scope.launch(Dispatchers.IO) {
            val cache = File(context.cacheDir, "preview.wav")
            runCatching {
                ProcessBuilder("su", "-c", "cp '$dir/${take.id}/00_raw.wav' '${cache.absolutePath}' && chmod 0644 '${cache.absolutePath}'")
                    .start().waitFor()
            }
            WavUtil.fixHeader(cache)
            val env = waveDb.get(take.id) ?: WavUtil.envelope(cache).also { waveDb.put(take.id, it) }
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
