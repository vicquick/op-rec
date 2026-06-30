package com.oprec.capture

/** On-device mastering via Termux's ffmpeg (run as root). Measure + render the club chain. */
object MasterEngine {
    private const val TERMUX = "/data/data/com.termux/files/usr"

    data class Analysis(val i: Float, val tp: Float, val lra: Float, val thresh: Float)
    data class Params(val targetLufs: Float, val drive: Float, val ceiling: Float, val format: String)

    private fun ff(args: String): List<String> {
        val cmd = "P=$TERMUX; export PATH=\$P/bin:/system/bin LD_LIBRARY_PATH=\$P/lib; " +
            "ffmpeg -hide_banner -nostats $args"
        return try {
            val p = ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readLines()
            p.waitFor()
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun grab(lines: List<String>, key: String): Float? {
        val re = Regex("\"$key\"\\s*:\\s*\"(-?[0-9.]+)\"")
        for (l in lines) re.find(l)?.let { return it.groupValues[1].toFloatOrNull() }
        return null
    }

    /** loudnorm measurement pass → integrated LUFS, true peak, LRA, threshold. */
    fun measure(rawPath: String): Analysis? {
        val out = ff("-i '$rawPath' -af loudnorm=print_format=json -f null -")
        val i = grab(out, "input_i") ?: return null
        val tp = grab(out, "input_tp") ?: return null
        val lra = grab(out, "input_lra") ?: return null
        val th = grab(out, "input_thresh") ?: return null
        return Analysis(i, tp, lra, th)
    }

    /**
     * Render the master to outPath. 2-pass loudnorm (linear) to the target, then optional
     * drive + brickwall limiter for club punch. Encodes mp3 320k or flac.
     */
    fun render(rawPath: String, outPath: String, p: Params, a: Analysis?): Boolean {
        val tgt = p.targetLufs; val cl = p.ceiling
        // drive>0: push into the limiter for density, THEN loudnorm to the exact target (punch).
        // drive=0: transparent — 2-pass linear loudnorm when measured, else single-pass.
        val chain = when {
            p.drive > 0f ->
                "volume=${p.drive}dB,alimiter=limit=${cl}dB:attack=5:release=50:level=false," +
                    "loudnorm=I=$tgt:TP=$cl:LRA=11"
            a != null ->
                "loudnorm=I=$tgt:TP=$cl:LRA=11:measured_I=${a.i}:measured_tp=${a.tp}:measured_lra=${a.lra}:measured_thresh=${a.thresh}:linear=true"
            else ->
                "loudnorm=I=$tgt:TP=$cl:LRA=11"
        }
        val enc = if (p.format == "flac") "-c:a flac" else "-c:a libmp3lame -b:a 320k"
        ff("-y -i '$rawPath' -af '$chain' $enc '$outPath'")
        // verify the output exists and is non-trivial
        val chk = try {
            ProcessBuilder("su", "-c", "stat -c %s '$outPath' 2>/dev/null").redirectErrorStream(true)
                .start().inputStream.bufferedReader().readText().trim().toLongOrNull() ?: 0L
        } catch (e: Exception) { 0L }
        return chk > 1000L
    }
}
