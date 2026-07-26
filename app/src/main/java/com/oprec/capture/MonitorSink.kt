package com.oprec.capture

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack

/**
 * Live monitor output. Plays the captured PCM through an AudioTrack whose latency
 * profile adapts to the current route:
 *
 *  - **speaker / wired**: LOW_LATENCY mode + a small buffer → ~30-40ms, the lowest
 *    the platform allows. Clean because tinycap now streams one 11.6ms period at a
 *    time (no big bursts to underflow a small buffer).
 *  - **Bluetooth**: a generous buffer + NONE mode. BT's own encode/transmit latency
 *    (~150-250ms) dominates anyway, so we spend the buffer on glitch-free playback.
 *
 * We never follow the system default: while the OP-XY is plugged in it IS the
 * default output, and "follow system" would loop the monitor back into the
 * interface. BT-if-present-else-speaker, explicitly.
 */
class MonitorSink(private val context: Context) {
    private var track: AudioTrack? = null
    private var rate = 0
    private var bits = 0
    private var deviceType = -1

    /** Live-hearing makeup gain in dB (0 = unity). Applied to the speaker feed ONLY. */
    @Volatile var gainDb: Float = 0f

    private fun am() = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    /** Best listening device: a connected Bluetooth output, else the speaker. */
    private fun pickDevice(): AudioDeviceInfo? {
        val outs = am().getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        return outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP }
            ?: outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_HEADSET }
            ?: outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER }
            ?: outs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    }

    private fun isBluetooth(type: Int) = type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
        type == AudioDeviceInfo.TYPE_BLE_HEADSET || type == AudioDeviceInfo.TYPE_BLE_SPEAKER

    /** (re)build the track for the current format + route. */
    private fun build(rate: Int, bits: Int, dev: AudioDeviceInfo?) {
        release()
        this.rate = rate
        this.bits = bits
        this.deviceType = dev?.type ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        val encoding = if (bits == 16) AudioFormat.ENCODING_PCM_16BIT else AudioFormat.ENCODING_PCM_32BIT
        val fmt = AudioFormat.Builder()
            .setSampleRate(rate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .setEncoding(encoding)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, encoding)
        val bt = isBluetooth(this.deviceType)
        // BT: ~150ms of headroom for jitter. Speaker/wired: just above minimum for lowest latency.
        val bytesPerSec = rate * (bits / 8) * 2
        val buf = if (bt) maxOf(minBuf, bytesPerSec * 150 / 1000) else maxOf(minBuf, bytesPerSec * 40 / 1000)
        val perf = if (bt) AudioTrack.PERFORMANCE_MODE_NONE else AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val t = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(attrs)
                .setAudioFormat(fmt)
                .setBufferSizeInBytes(buf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(perf)
                .build()
        }.getOrNull() ?: return
        runCatching { t.setPreferredDevice(dev) }
        track = t
    }

    fun start(rate: Int, bits: Int) {
        val dev = runCatching { pickDevice() }.getOrNull()
        val devType = dev?.type ?: AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
        // rebuild if format changed OR the route crossed the BT/local boundary
        if (track == null || this.rate != rate || this.bits != bits ||
            isBluetooth(devType) != isBluetooth(this.deviceType)
        ) {
            build(rate, bits, dev)
        } else {
            runCatching { track?.setPreferredDevice(dev) }
        }
        runCatching { track?.play() }
    }

    /** Feed one capture chunk. Safe from the stdout-reader thread. */
    fun write(buf: ByteArray, len: Int) {
        val t = track ?: return
        if (gainDb != 0f) applyGain(buf, len)
        runCatching { t.write(buf, 0, len, AudioTrack.WRITE_BLOCKING) }
    }

    /** Scale samples in place for the monitor makeup gain, hard-clamped to full scale. */
    private fun applyGain(buf: ByteArray, len: Int) {
        val f = Math.pow(10.0, gainDb / 20.0)
        if (bits == 16) {
            var i = 0
            while (i + 1 < len) {
                val s = (buf[i].toInt() and 0xff) or (buf[i + 1].toInt() shl 8)
                var v = (s * f).toInt()
                if (v > 32767) v = 32767 else if (v < -32768) v = -32768
                buf[i] = v.toByte(); buf[i + 1] = (v shr 8).toByte()
                i += 2
            }
        } else { // 24/32 in 32-bit containers
            var i = 0
            while (i + 3 < len) {
                val s = (buf[i].toInt() and 0xff) or ((buf[i + 1].toInt() and 0xff) shl 8) or
                    ((buf[i + 2].toInt() and 0xff) shl 16) or (buf[i + 3].toInt() shl 24)
                var v = (s * f).toLong()
                if (v > Int.MAX_VALUE) v = Int.MAX_VALUE.toLong() else if (v < Int.MIN_VALUE) v = Int.MIN_VALUE.toLong()
                val iv = v.toInt()
                buf[i] = iv.toByte(); buf[i + 1] = (iv shr 8).toByte()
                buf[i + 2] = (iv shr 16).toByte(); buf[i + 3] = (iv shr 24).toByte()
                i += 4
            }
        }
    }

    fun pause() {
        runCatching { track?.pause(); track?.flush() }
    }

    fun release() {
        runCatching { track?.pause(); track?.flush(); track?.release() }
        track = null
        deviceType = -1
    }
}
