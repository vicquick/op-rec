package com.oprec.capture

import android.content.Context
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader

/**
 * Path A capture backend via direct `su -c` (KernelSU). We deliberately avoid
 * libsu's long-lived cached shell — it raced the KSU grant at startup and cached
 * a NON-root shell, so detection ran unprivileged. Re-requesting su per call is
 * robust: an allowlisted app is auto-granted each time, no cached-shell race.
 *
 * - MONITOR: `tinycap --meter` streams live L/R peak (stderr "LV l r"), no file.
 * - RECORD: `tinycap <wav>` writes 00_raw.wav AND streams the same levels.
 * Stop = SIGINT via pkill (tinycap finalises the WAV).
 */
class RootTinycapBackend(private val context: Context) {

    enum class Mode { IDLE, MONITOR, RECORD }

    @Volatile var onLevel: ((Float, Float) -> Unit)? = null
    @Volatile var mode: Mode = Mode.IDLE
        private set

    /** Live speaker monitoring on/off. Toggled instantly — the PCM always streams,
     *  we just gate whether it reaches the speaker. */
    @Volatile private var monitorOn: Boolean = false
    private val sink = MonitorSink(context)
    @Volatile private var streamRate = 44100
    @Volatile private var streamBits = 32

    private val staged = File(context.filesDir, "tinycap")
    private val runBin = "/data/local/tmp/oprec_tinycap"
    // bump when the bundled binary changes so a reinstall refreshes the staged copy
    private val stagedTag = File(context.filesDir, "tinycap.tag")
    @Volatile private var proc: Process? = null

    private companion object { const val BIN_VER = "4" }

    /** Run a command as root, collect stdout lines. */
    private fun su(cmd: String): List<String> = try {
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(false).start()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        out
    } catch (e: Exception) {
        emptyList()
    }

    fun hasRoot(): Boolean = su("id").any { it.contains("uid=0") }

    /**
     * A connected USB-audio capture device + its native format. [rawName] is the ALSA
     * device name that device SETS match against; [name] is a vendor-stripped fallback
     * label used when no set matches.
     */
    data class DeviceInfo(
        val card: Int,
        val rawName: String,
        val name: String,
        val rate: Int,
        val bits: Int,
    )

    /**
     * First USB-Audio card with a capture stream, parsed with its NATIVE capture
     * format (bit-perfect, per device). Profile/gain/label come from the device sets.
     */
    fun detectDevice(): DeviceInfo? {
        for (line in su("cat /proc/asound/cards")) {
            if (!line.contains("USB-Audio")) continue
            val card = Regex("^\\s*(\\d+)\\s+\\[").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            // Any generic class-compliant interface: scan every stream file, not
            // just stream0 — some devices expose capture on stream1+ (stream0 is
            // playback-only). First stream with a capture format wins.
            val streams = su("ls -1 /proc/asound/card$card/")
                .map { it.trim() }
                .filter { it.matches(Regex("stream\\d+")) }
                .ifEmpty { listOf("stream0") }
                .sorted()
            for (stream in streams) {
                val s0 = su("cat /proc/asound/card$card/$stream")
                if (s0.isEmpty() || s0.firstOrNull()?.contains("No such file") == true) continue
                val rawName = s0.firstOrNull()?.substringBefore(" at ")?.trim().orEmpty()
                var inCapture = false
                var bits = 0
                var rate = 0
                for (raw in s0) {
                    val t = raw.trim()
                    when {
                        t.startsWith("Capture:") -> inCapture = true
                        t.startsWith("Playback:") -> inCapture = false
                    }
                    if (!inCapture) continue
                    if (t.startsWith("Format:")) {
                        val f = t.substringAfter(":").trim()
                        bits = when {
                            f.contains("S32") -> 32
                            f.contains("S24") -> 24
                            f.contains("S16") -> 16
                            else -> bits
                        }
                    }
                    if (t.startsWith("Rates:")) {
                        rate = Regex("\\d+").findAll(t).mapNotNull { it.value.toIntOrNull() }.maxOrNull() ?: rate
                    }
                }
                if (bits == 0 || rate == 0) continue
                return DeviceInfo(card, rawName.ifBlank { line }, cleanName(rawName), rate, bits)
            }
        }
        return null
    }

    /** Compact model label for the chip when no set matches: drop the vendor prefix. */
    private fun cleanName(s: String): String {
        var n = s
        for (v in listOf("teenage engineering ", "Teenage Engineering ", "Roland ", "Arturia ")) {
            if (n.startsWith(v, ignoreCase = true)) n = n.substring(v.length)
        }
        return n.ifBlank { "usb audio" }
    }

    private fun ensureBinary() {
        val fresh = stagedTag.takeIf { it.exists() }?.readText() == BIN_VER
        if (!staged.exists() || staged.length() == 0L || !fresh) {
            context.assets.open("tinycap").use { input ->
                staged.outputStream().use { input.copyTo(it) }
            }
            runCatching { stagedTag.writeText(BIN_VER) }
        }
        su("cp '${staged.absolutePath}' $runBin && chmod 0755 $runBin")
    }

    fun startMonitor(card: Int, rate: Int, bits: Int) = launch(card, "--meter", Mode.MONITOR, rate, bits)

    fun startRecord(card: Int, wavPath: String, rate: Int, bits: Int) {
        su("mkdir -p '${File(wavPath).parent}'")
        launch(card, "'$wavPath'", Mode.RECORD, rate, bits)
    }

    /** Enable/disable the live speaker feed without restarting capture. */
    fun setMonitor(on: Boolean) {
        monitorOn = on; if (on) sink.start(streamRate, streamBits) else sink.pause()
    }

    /** Per-device live-hearing makeup gain (dB) applied to the speaker monitor only. */
    fun setMonitorGain(db: Float) { sink.gainDb = db }

    private fun launch(card: Int, target: String, m: Mode, rate: Int, bits: Int) {
        stop()
        ensureBinary()
        mode = m
        streamRate = rate
        streamBits = bits
        // -S streams the captured PCM to stdout so we can monitor it on the speaker
        val cmd = "$runBin $target -D $card -d 0 -c 2 -r $rate -b $bits -p 512 -n 4 -S"
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(false).start()
        proc = p
        if (monitorOn) sink.start(rate, bits)
        // stdout → speaker (PCM). Always drains so the pipe never backs up; only
        // reaches the speaker while monitor is on.
        Thread {
            val buf = ByteArray(16 * 1024)
            try {
                val ins = p.inputStream
                while (true) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    if (monitorOn) sink.write(buf, n)
                }
            } catch (_: Exception) {
            }
        }.also { it.isDaemon = true }.start()
        // stderr → level meter (LV lines)
        Thread {
            try {
                val br = BufferedReader(InputStreamReader(p.errorStream))
                var line: String?
                while (br.readLine().also { line = it } != null) {
                    val s = line ?: continue
                    if (s.startsWith("LV ")) {
                        val parts = s.split(' ')
                        if (parts.size >= 3) {
                            val l = parts[1].toFloatOrNull()
                            val r = parts[2].toFloatOrNull()
                            if (l != null && r != null) onLevel?.invoke(l, r)
                        }
                    }
                }
            } catch (_: Exception) {
            }
            mode = Mode.IDLE
        }.start()
    }

    /** SIGINT the running tinycap (clean WAV finalise) and tear down the process. */
    fun stop() {
        su("pkill -INT -f '$runBin'")
        try { proc?.destroy() } catch (_: Exception) {}
        proc = null
        mode = Mode.IDLE
    }

    fun close() {
        stop()
        sink.release()
    }
}
