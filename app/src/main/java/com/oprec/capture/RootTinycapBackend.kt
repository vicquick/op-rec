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
     * A connected USB-audio capture device + its native format and profile.
     * [display] is the chip label (may contain '\n' for a 2-line name). [monitorGainDb]
     * is a live-hearing makeup gain applied to the SPEAKER monitor only (the recording
     * stays bit-perfect) — e.g. the SP-404MKII's USB out is quiet.
     */
    data class DeviceInfo(
        val card: Int,
        val name: String,
        val display: String,
        val rate: Int,
        val bits: Int,
        val monitorGainDb: Float,
    )

    /** Per-device tuning keyed by a match on the ALSA name (not per-unit USB id), so
     *  ANY OP-XY / SP-404MKII / MicroFreak / Touch 2 gets the same treatment. */
    private data class Profile(val match: (String) -> Boolean, val display: String, val gainDb: Float = 0f)

    private val profiles = listOf(
        Profile({ it.contains("OP-XY", true) || it.contains("OPXY", true) }, "OP-XY", 0f),
        Profile({ it.contains("SP-404", true) || it.contains("SP404", true) }, "SP-404MKII", 18f),
        Profile({ it.contains("MicroFreak", true) }, "MicroFreak", 6f),
        Profile(
            { it.contains("Daisy", true) || it.contains("Simple Touch", true) || it.contains("Synthux", true) || it.contains("Touch", true) },
            "synthux academy\nTouch 2", 6f,
        ),
    )

    /**
     * First USB-Audio card with a capture stream, parsed with its NATIVE capture
     * format (bit-perfect, per device) + its profile.
     */
    fun detectDevice(): DeviceInfo? {
        for (line in su("cat /proc/asound/cards")) {
            if (!line.contains("USB-Audio")) continue
            val card = Regex("^\\s*(\\d+)\\s+\\[").find(line)?.groupValues?.get(1)?.toIntOrNull() ?: continue
            val s0 = su("cat /proc/asound/card$card/stream0")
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
            val p = profiles.firstOrNull { it.match(rawName) || it.match(line) }
            val display = p?.display ?: cleanName(rawName)
            return DeviceInfo(card, cleanName(rawName), display, rate, bits, p?.gainDb ?: 0f)
        }
        return null
    }

    /** Compact model label for the chip when no profile matches: drop the vendor prefix. */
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
