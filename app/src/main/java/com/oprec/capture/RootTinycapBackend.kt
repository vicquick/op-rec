package com.oprec.capture

import android.content.Context
import com.topjohnwu.superuser.CallbackList
import com.topjohnwu.superuser.Shell
import java.io.File

/**
 * Path A capture backend: runs the bundled (patched) `tinycap` as root against the
 * OP-XY's ALSA capture node (/dev/snd/pcmC<card>D0c).
 *
 * - MONITOR: `tinycap --meter` — streams live L/R peak levels (stderr "LV l r"),
 *   writes no file. Drives the meter when the device is connected but not recording.
 * - RECORD: `tinycap <wav>` — writes 00_raw.wav AND streams the same LV levels.
 * Stop = SIGINT (tinycap finalises the WAV). The streaming job runs on a dedicated
 * libsu shell so the main shell stays free for control commands (detect/stop).
 */
class RootTinycapBackend(private val context: Context) {

    enum class Mode { IDLE, MONITOR, RECORD }

    @Volatile var onLevel: ((Float, Float) -> Unit)? = null
    @Volatile var mode: Mode = Mode.IDLE
        private set

    // staged: app-private extract target (app can write). runBin: exec path under
    // /data/local/tmp (shell_data_file label — root may exec it; app_data_file is denied).
    private val staged = File(context.filesDir, "tinycap")
    private val runBin = "/data/local/tmp/oprec_tinycap"
    private var capShell: Shell? = null

    init {
        Shell.enableVerboseLogging = false
        Shell.setDefaultBuilder(Shell.Builder.create().setTimeout(10))
    }

    fun ensureBinary() {
        if (!staged.exists() || staged.length() == 0L) {
            context.assets.open("tinycap").use { input ->
                staged.outputStream().use { input.copyTo(it) }
            }
        }
        Shell.cmd("cp '${staged.absolutePath}' $runBin", "chmod 0755 $runBin").exec()
    }

    /** ALSA card index of the OP-XY / first USB-Audio card, or null if absent. */
    fun detectCard(): Int? {
        val res = Shell.cmd("cat /proc/asound/cards").exec()
        if (!res.isSuccess) return null
        for (line in res.out) {
            if (line.contains("USB-Audio") || line.contains("OP-XY") || line.contains("OPXY")) {
                Regex("^\\s*(\\d+)\\s+\\[").find(line)?.let { return it.groupValues[1].toInt() }
            }
        }
        return null
    }

    fun startMonitor(card: Int) = launch(card, "--meter", Mode.MONITOR)

    fun startRecord(card: Int, wavPath: String) {
        // root owns the file; ensure the dir exists
        Shell.cmd("mkdir -p '${File(wavPath).parent}'").exec()
        launch(card, "'$wavPath'", Mode.RECORD)
    }

    private fun launch(card: Int, target: String, m: Mode) {
        stop()
        ensureBinary()
        mode = m
        val cmd = "$runBin $target -D $card -d 0 -c 2 -r 44100 -b 32 -p 512 -n 4"
        val levels = object : CallbackList<String>() {
            override fun onAddElement(line: String?) {
                if (line == null || !line.startsWith("LV ")) return
                val p = line.split(' ')
                if (p.size >= 3) {
                    val l = p[1].toFloatOrNull() ?: return
                    val r = p[2].toFloatOrNull() ?: return
                    onLevel?.invoke(l, r)
                }
            }
        }
        val sink = object : CallbackList<String>() { override fun onAddElement(line: String?) {} }
        val sh = Shell.Builder.create().build()
        capShell = sh
        sh.newJob().add(cmd).to(sink, levels).submit { mode = Mode.IDLE }
    }

    /** SIGINT the running tinycap (clean WAV finalise) and tear down its shell. */
    fun stop() {
        Shell.cmd("pkill -INT -f '$runBin'").exec()
        capShell?.let { runCatching { it.close() } }
        capShell = null
        mode = Mode.IDLE
    }
}
