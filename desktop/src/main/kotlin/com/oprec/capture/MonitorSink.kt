package com.oprec.capture

import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/** Desktop live monitor: captured PCM → the default JavaSound output line. */
class MonitorSink {
    private var line: SourceDataLine? = null
    private var rate = 0
    private var bits = 0

    /** Live-hearing makeup gain in dB (0 = unity). Applied to the speaker feed ONLY. */
    @Volatile var gainDb: Float = 0f

    private fun build(rate: Int, bits: Int) {
        release()
        this.rate = rate; this.bits = bits
        val fmt = AudioFormat(rate.toFloat(), bits, 2, true, false)
        val info = DataLine.Info(SourceDataLine::class.java, fmt)
        val l = runCatching { AudioSystem.getLine(info) as SourceDataLine }.getOrNull() ?: return
        runCatching { l.open(fmt, bytes(200)) }
        line = l
    }

    private fun bytes(ms: Int): Int = rate * ms / 1000 * (bits / 8) * 2

    fun start(rate: Int, bits: Int) {
        if (line == null || this.rate != rate || this.bits != bits) build(rate, bits)
        runCatching { line?.start() }
    }

    /** Feed one capture chunk. Safe from the stdout-reader thread. */
    fun write(buf: ByteArray, len: Int) {
        val l = line ?: return
        if (gainDb != 0f) applyGain(buf, len)
        runCatching {
            // Empty means just started or ran dry: put some silence in front, so that a
            // chunk arriving a little late does not leave a gap, which is heard as a click.
            if (l.available() >= l.bufferSize - bytes(2)) l.write(ByteArray(bytes(60)), 0, bytes(60))
            // Never wait for the speakers: this thread also writes the recording.
            if (l.available() >= len) l.write(buf, 0, len)
        }
    }

    /**
     * Apply the makeup gain in place with a TRANSPARENT soft-knee limiter:
     * bit-linear below 80% of full scale (zero distortion for normal levels),
     * with a smooth tanh knee only above the threshold so pushed quiet sources
     * still round off instead of clipping. Mirrors the Android monitor sink.
     */
    private fun softKnee(x: Double): Double {
        val t = 0.8
        val a = Math.abs(x)
        if (a <= t) return x
        return Math.signum(x) * (t + (1.0 - t) * Math.tanh((a - t) / (1.0 - t)))
    }

    private fun applyGain(buf: ByteArray, len: Int) {
        val g = Math.pow(10.0, gainDb / 20.0)
        if (bits == 16) {
            var i = 0
            while (i + 1 < len) {
                val s = (buf[i].toInt() and 0xff) or (buf[i + 1].toInt() shl 8)
                val y = softKnee(g * (s / 32768.0))
                val v = (y * 32767.0).toInt().coerceIn(-32768, 32767)
                buf[i] = v.toByte(); buf[i + 1] = (v shr 8).toByte()
                i += 2
            }
        } else { // 24/32 in 32-bit containers
            var i = 0
            while (i + 3 < len) {
                val s = (buf[i].toInt() and 0xff) or ((buf[i + 1].toInt() and 0xff) shl 8) or
                    ((buf[i + 2].toInt() and 0xff) shl 16) or (buf[i + 3].toInt() shl 24)
                val y = softKnee(g * (s / 2147483648.0))
                val v = (y * 2147483647.0).toLong().coerceIn(-2147483648L, 2147483647L).toInt()
                buf[i] = v.toByte(); buf[i + 1] = (v shr 8).toByte()
                buf[i + 2] = (v shr 16).toByte(); buf[i + 3] = (v shr 24).toByte()
                i += 4
            }
        }
    }

    fun pause() {
        runCatching { line?.stop(); line?.flush() }
    }

    fun release() {
        runCatching { line?.stop(); line?.flush(); line?.close() }
        line = null
    }
}
