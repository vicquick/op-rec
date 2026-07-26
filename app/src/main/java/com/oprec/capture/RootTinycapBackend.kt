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

    private companion object { const val BIN_VER = "3" }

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

    /** ALSA card index of the OP-XY / first USB-Audio card, or null. */
    fun detectCard(): Int? {
        for (line in su("cat /proc/asound/cards")) {
            if (line.contains("USB-Audio") || line.contains("OP-XY") || line.contains("OPXY")) {
                Regex("^\\s*(\\d+)\\s+\\[").find(line)?.let { return it.groupValues[1].toInt() }
            }
        }
        return null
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
