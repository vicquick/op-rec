package com.oprec.capture

import java.io.File
import java.io.RandomAccessFile

/**
 * Desktop capture backend: `arecord` subprocess over ALSA instead of tinycap+root.
 * Streams raw S32_LE stereo PCM on stdout, which we peak-meter, optionally monitor
 * through the speakers, and (in RECORD mode) also persist to a WAV file.
 */
class AlsaCaptureBackend(private val arecord: String = "arecord") {

    enum class Mode { IDLE, MONITOR, RECORD }

    /** A connected ALSA capture card. [card]/[dev] address it for `arecord -D`;
     *  [rawName] is the raw ALSA product name (device-set matching), [name] a
     *  vendor-stripped fallback label. */
    data class DeviceInfo(
        val card: Int,
        val dev: Int,
        val rawName: String,
        val name: String,
        val rate: Int,
        val bits: Int,
    )

    @Volatile var onLevel: ((Float, Float) -> Unit)? = null
    @Volatile var mode: Mode = Mode.IDLE
        private set

    @Volatile private var monitorOn: Boolean = false
    private val sink = MonitorSink()
    @Volatile private var proc: Process? = null
    @Volatile private var recFile: RandomAccessFile? = null
    @Volatile private var recPath: String? = null

    /** Cycles through detected capture cards on repeated taps — a lightweight stand-in
     *  for a picker UI (the record screen's device chip calls [detectDevice] on tap). */
    private var lastCandidates: List<DeviceInfo> = emptyList()
    private var cycleIdx = 0

    /** Every capture-capable card from `arecord -l`. */
    fun listDevices(): List<DeviceInfo> {
        val lines = runCatching {
            ProcessBuilder(arecord, "-l").redirectErrorStream(true).start()
                .inputStream.bufferedReader().readLines()
        }.getOrDefault(emptyList())
        val re = Regex("^card (\\d+):.*\\[(.*?)],\\s*device (\\d+):")
        return lines.mapNotNull { line ->
            val m = re.find(line) ?: return@mapNotNull null
            val card = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val dev = m.groupValues[3].toIntOrNull() ?: 0
            val raw = m.groupValues[2].trim()
            DeviceInfo(card, dev, raw, cleanName(raw), 44100, 32)
        }
    }

    /** Says whether a device set exists for this ALSA name. */
    @Volatile var isKnown: (String) -> Boolean = { false }

    /** The OP-XY if present, else a device with a device set, else any USB device, else the first
     *  input, usually the built-in microphone. Keeps the choice until something is plugged in or out. */
    fun detectDevice(): DeviceInfo? {
        val all = listDevices()
        if (all.isEmpty()) { lastCandidates = emptyList(); return null }
        if (all.map { it.card to it.dev } != lastCandidates.map { it.card to it.dev }) {
            lastCandidates = all
            cycleIdx = listOf<(DeviceInfo) -> Boolean>(
                { it.rawName.contains("OP-XY", ignoreCase = true) },
                { isKnown(it.rawName) },
                { File("/proc/asound/card${it.card}/usbid").exists() },
            ).firstNotNullOfOrNull { rule -> all.indexOfFirst(rule).takeIf { it >= 0 } } ?: 0
            return all[cycleIdx]
        }
        return all.getOrNull(cycleIdx) ?: all.first()
    }

    /** Advance to the next detected card (device chip tap when already connected). */
    fun cycleDevice(): DeviceInfo? {
        if (lastCandidates.size <= 1) return detectDevice()
        cycleIdx = (cycleIdx + 1) % lastCandidates.size
        return lastCandidates[cycleIdx]
    }

    private fun cleanName(s: String): String {
        var n = s
        for (v in listOf("teenage engineering ", "Teenage Engineering ", "Roland ", "Arturia ")) {
            if (n.startsWith(v, ignoreCase = true)) n = n.substring(v.length)
        }
        return n.ifBlank { "usb audio" }
    }

    /** The card and device being captured right now, null when idle. */
    @Volatile var source: Pair<Int, Int>? = null
        private set

    fun startMonitor(card: Int, dev: Int, rate: Int) = launch(card, dev, null, Mode.MONITOR, rate)

    fun startRecord(card: Int, dev: Int, wavPath: String, rate: Int) = launch(card, dev, wavPath, Mode.RECORD, rate)

    /** Enable/disable the live speaker feed without restarting capture. */
    fun setMonitor(on: Boolean) {
        monitorOn = on; if (on) sink.start(currentRate, BITS) else sink.pause()
    }

    fun setMonitorGain(db: Float) { sink.gainDb = db }

    @Volatile private var currentRate = 44100
    private companion object { const val BITS = 32 }

    private fun launch(card: Int, dev: Int, wavPath: String?, m: Mode, rate: Int) {
        stop()
        mode = m
        source = card to dev
        currentRate = rate
        if (wavPath != null) {
            File(wavPath).parentFile?.mkdirs()
            val raf = RandomAccessFile(wavPath, "rw")
            raf.write(wavHeader(2, rate, BITS))
            recFile = raf
            recPath = wavPath
        }
        val cmd = listOf(arecord, "-D", "plughw:$card,$dev", "-t", "raw", "-f", "S32_LE", "-r", "$rate", "-c", "2",
            // small, regular chunks for the live sound; the large buffer protects recordings
            "--period-time=20000", "--buffer-time=500000")
        val p = runCatching {
            ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        }.getOrNull()
        proc = p
        if (p == null) { mode = Mode.IDLE; return }
        if (monitorOn) sink.start(rate, BITS)
        Thread {
            val buf = ByteArray(8 * 1024)
            try {
                val ins = p.inputStream
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    if (n >= 8) {
                        val (l, r) = peak(buf, n)
                        onLevel?.invoke(l, r)
                    }
                    // file first: the sink applies its listening gain in place
                    recFile?.let { f -> runCatching { f.write(buf, 0, n) } }
                    if (monitorOn) sink.write(buf, n)
                }
            } catch (_: Exception) {
            }
            // a newer capture may already have replaced this one
            if (proc === p) { mode = Mode.IDLE; source = null; onLevel?.invoke(0f, 0f) }
        }.also { it.isDaemon = true }.start()
    }

    /** Max |sample| per channel (0..1) over one S32_LE interleaved stereo chunk. */
    private fun peak(buf: ByteArray, len: Int): Pair<Float, Float> {
        var maxL = 0; var maxR = 0
        var i = 0
        while (i + 7 < len) {
            val l = (buf[i].toInt() and 0xff) or ((buf[i + 1].toInt() and 0xff) shl 8) or
                ((buf[i + 2].toInt() and 0xff) shl 16) or (buf[i + 3].toInt() shl 24)
            val r = (buf[i + 4].toInt() and 0xff) or ((buf[i + 5].toInt() and 0xff) shl 8) or
                ((buf[i + 6].toInt() and 0xff) shl 16) or (buf[i + 7].toInt() shl 24)
            val al = kotlin.math.abs(l); val ar = kotlin.math.abs(r)
            if (al > maxL) maxL = al
            if (ar > maxR) maxR = ar
            i += 8
        }
        return (maxL / 2147483648f) to (maxR / 2147483648f)
    }

    private fun wavHeader(channels: Int, rate: Int, bits: Int): ByteArray {
        val byteRate = rate * channels * (bits / 8)
        val blockAlign = channels * (bits / 8)
        val bb = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        bb.put("RIFF".toByteArray()); bb.putInt(36); bb.put("WAVE".toByteArray())
        bb.put("fmt ".toByteArray()); bb.putInt(16); bb.putShort(1)
        bb.putShort(channels.toShort()); bb.putInt(rate); bb.putInt(byteRate)
        bb.putShort(blockAlign.toShort()); bb.putShort(bits.toShort())
        bb.put("data".toByteArray()); bb.putInt(0)
        return bb.array()
    }

    fun stop() {
        val wasRecording = recPath != null
        try { proc?.destroy() } catch (_: Exception) {}
        proc = null
        mode = Mode.IDLE
        source = null
        onLevel?.invoke(0f, 0f)
        val f = recFile
        val path = recPath
        recFile = null; recPath = null
        if (f != null) runCatching { f.close() }
        // real byte count is only known once the stream stops — patch riff/data sizes now
        if (wasRecording && path != null) runCatching { WavUtil.fixHeader(File(path)) }
    }

    fun close() {
        stop()
        sink.release()
    }
}
