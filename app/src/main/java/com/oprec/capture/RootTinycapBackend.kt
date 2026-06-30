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

    private val staged = File(context.filesDir, "tinycap")
    private val runBin = "/data/local/tmp/oprec_tinycap"
    @Volatile private var proc: Process? = null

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
        if (!staged.exists() || staged.length() == 0L) {
            context.assets.open("tinycap").use { input ->
                staged.outputStream().use { input.copyTo(it) }
            }
        }
        su("cp '${staged.absolutePath}' $runBin && chmod 0755 $runBin")
    }

    fun startMonitor(card: Int, rate: Int, bits: Int) = launch(card, "--meter", Mode.MONITOR, rate, bits)

    fun startRecord(card: Int, wavPath: String, rate: Int, bits: Int) {
        su("mkdir -p '${File(wavPath).parent}'")
        launch(card, "'$wavPath'", Mode.RECORD, rate, bits)
    }

    private fun launch(card: Int, target: String, m: Mode, rate: Int, bits: Int) {
        stop()
        ensureBinary()
        mode = m
        val cmd = "$runBin $target -D $card -d 0 -c 2 -r $rate -b $bits -p 512 -n 4"
        val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(false).start()
        proc = p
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
}
