package com.oprec.capture

import java.io.BufferedInputStream
import java.io.File
import java.io.RandomAccessFile
import kotlin.math.abs

/** Minimal WAV (PCM S16/S24/S32 LE) helpers: real duration, header repair, peak envelope. */
object WavUtil {
    private fun le16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8)
    private fun le32u(b: ByteArray, o: Int): Long =
        (b[o].toLong() and 0xff) or ((b[o + 1].toLong() and 0xff) shl 8) or
            ((b[o + 2].toLong() and 0xff) shl 16) or ((b[o + 3].toLong() and 0xff) shl 24)

    private fun s16(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or (b[o + 1].toInt() shl 8)
    private fun s24(b: ByteArray, o: Int): Int = (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or (b[o + 2].toInt() shl 16)
    private fun s32(b: ByteArray, o: Int): Int =
        (b[o].toInt() and 0xff) or ((b[o + 1].toInt() and 0xff) shl 8) or ((b[o + 2].toInt() and 0xff) shl 16) or (b[o + 3].toInt() shl 24)

    /** Robust duration: file-size / byte_rate(header offset 28). Survives unfinalised headers. */
    fun durationSec(header: ByteArray, fileSize: Long): Int {
        if (header.size < 44) return 0
        val byteRate = le32u(header, 28)
        if (byteRate <= 0) return 0
        return ((fileSize - 44) / byteRate).toInt().coerceAtLeast(0)
    }

    /** Length of a FLAC file, from its first 44 bytes. */
    fun flacDurationSec(head: ByteArray): Int {
        if (head.size < 26 || String(head, 0, 4, Charsets.US_ASCII) != "fLaC") return 0
        fun u(i: Int) = head[i].toLong() and 0xff
        val rate = (u(18) shl 12) or (u(19) shl 4) or (u(20) shr 4)
        val samples = ((u(21) and 0x0f) shl 32) or (u(22) shl 24) or (u(23) shl 16) or (u(24) shl 8) or u(25)
        return if (rate > 0) (samples / rate).toInt() else 0
    }

    /** Rewrite data_sz/riff_sz to match real file length (so players read the whole file). */
    fun fixHeader(f: File) {
        try {
            val len = f.length()
            if (len < 44) return
            RandomAccessFile(f, "rw").use { raf ->
                // ONLY patch genuine RIFF/WAVE files. Masters are MP3/FLAC — writing
                // WAV chunk sizes into them corrupts real audio/header bytes and makes
                // playback fail (intermittently for MP3, which can resync; hard for FLAC).
                val magic = ByteArray(12)
                raf.seek(0)
                if (raf.read(magic) < 12) return
                val isRiff = magic[0].toInt() == 'R'.code && magic[1].toInt() == 'I'.code &&
                    magic[2].toInt() == 'F'.code && magic[3].toInt() == 'F'.code
                val isWave = magic[8].toInt() == 'W'.code && magic[9].toInt() == 'A'.code &&
                    magic[10].toInt() == 'V'.code && magic[11].toInt() == 'E'.code
                if (!isRiff || !isWave) return
                raf.seek(4); raf.write(intLe((len - 8).toInt()))
                raf.seek(40); raf.write(intLe((len - 44).toInt()))
            }
        } catch (_: Exception) {
        }
    }

    private fun intLe(v: Int) = byteArrayOf(
        (v and 0xff).toByte(), ((v shr 8) and 0xff).toByte(),
        ((v shr 16) and 0xff).toByte(), ((v shr 24) and 0xff).toByte(),
    )

    /** Peak envelope (bars values 0..1), first channel, from a readable WAV file. */
    fun envelope(f: File, bars: Int = 160): FloatArray {
        val out = FloatArray(bars)
        try {
            val len = f.length()
            if (len <= 44) return out
            val raf = RandomAccessFile(f, "r")
            val hdr = ByteArray(44); raf.readFully(hdr); raf.close()
            // WAV only — decoding an MP3/FLAC master as raw PCM makes noise bars.
            val isWav = hdr[0].toInt() == 'R'.code && hdr[1].toInt() == 'I'.code &&
                hdr[2].toInt() == 'F'.code && hdr[3].toInt() == 'F'.code &&
                hdr[8].toInt() == 'W'.code && hdr[9].toInt() == 'A'.code &&
                hdr[10].toInt() == 'V'.code && hdr[11].toInt() == 'E'.code
            if (!isWav) return out
            val channels = le16(hdr, 22).coerceAtLeast(1)
            val bits = le16(hdr, 34).coerceAtLeast(8)
            val bps = bits / 8
            val frameBytes = bps * channels
            if (frameBytes <= 0) return out
            val totalFrames = (len - 44) / frameBytes
            if (totalFrames <= 0) return out
            val framesPerBar = (totalFrames / bars).coerceAtLeast(1)
            val maxVal = when (bits) { 32 -> 2147483648f; 24 -> 8388608f; else -> 32768f }
            val ins = BufferedInputStream(f.inputStream(), 1 shl 16)
            var skipped = 0L
            while (skipped < 44) { val n = ins.skip(44 - skipped); if (n <= 0) break; skipped += n }
            val frame = ByteArray(frameBytes)
            var bar = 0; var inBar = 0L; var peak = 0f
            loop@ while (bar < bars) {
                var off = 0
                while (off < frameBytes) {
                    val n = ins.read(frame, off, frameBytes - off)
                    if (n < 0) break@loop
                    off += n
                }
                val s = when (bits) { 32 -> s32(frame, 0); 24 -> s24(frame, 0); else -> s16(frame, 0) }
                val a = abs(s.toFloat()) / maxVal
                if (a > peak) peak = a
                inBar++
                if (inBar >= framesPerBar) { out[bar] = peak.coerceAtMost(1f); bar++; peak = 0f; inBar = 0 }
            }
            ins.close()
        } catch (_: Exception) {
        }
        return out
    }
}
