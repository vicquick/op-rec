package com.oprec.capture

import android.util.Base64

/** On-device mastering via Termux's ffmpeg (run as root). Measure + render the club chain. */
object MasterEngine {
    // ffmpeg is staged into our OWN app data dir (bin/ + lib/) rather than run from
    // Termux: the app's root shell (su) is not mlstrustedsubject, so it can't cross into
    // Termux's SELinux MLS categories — "ffmpeg: inaccessible or not found". Our own
    // app_data_file is always reachable. Staged by scripts/stage-ffmpeg.sh.
    private const val TERMUX = "/data/data/com.oprec/files/ff"

    // de-pocket / clean stage (restores muffled mic recordings; off by default for line-in)
    private const val DEPOCKET =
        "highpass=f=85,afftdn=nr=10:nf=-30,equalizer=f=250:t=q:w=1.4:g=-3," +
            "equalizer=f=3500:t=q:w=1.2:g=4,treble=g=4:f=4500,crystalizer=i=1.8," +
            "acompressor=threshold=-18dB:ratio=3:attack=15:release=180:makeup=3"

    data class Analysis(val i: Float, val tp: Float, val lra: Float, val thresh: Float)
    data class Params(val targetLufs: Float, val drive: Float, val ceiling: Float, val format: String)

    private fun ff(args: String): List<String> = sh("ffmpeg -hide_banner -nostats $args")

    private fun sh(cmd: String): List<String> {
        val full = "P=$TERMUX; export PATH=\$P/bin:/system/bin LD_LIBRARY_PATH=\$P/lib; $cmd"
        return try {
            val p = ProcessBuilder("su", "-c", full).redirectErrorStream(true).start()
            val out = p.inputStream.bufferedReader().readLines()
            p.waitFor()
            out
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun sizeOf(path: String): Long = try {
        ProcessBuilder("su", "-c", "stat -c %s '$path' 2>/dev/null").redirectErrorStream(true)
            .start().inputStream.bufferedReader().readText().trim().toLongOrNull() ?: 0L
    } catch (e: Exception) { 0L }

    private fun grab(lines: List<String>, key: String): Float? {
        val re = Regex("\"$key\"\\s*:\\s*\"(-?[0-9.]+)\"")
        for (l in lines) re.find(l)?.let { return it.groupValues[1].toFloatOrNull() }
        return null
    }

    fun measure(rawPath: String): Analysis? {
        // loudnorm prints its JSON on STDERR. Capturing su's merged stderr stream directly is
        // unreliable on KernelSU (its su -c can allocate a PTY / buffer oddly, swallowing the
        // block) — which made analysis silently fail every time. Instead redirect the JSON to a
        // file inside the shell and read that back: bulletproof regardless of how su pipes.
        // -ignore_length tolerates unfinalised WAV headers (data_sz=0 after a USB-yank stop).
        val tmp = "/data/local/tmp/oprec_loudnorm.json"
        sh("ffmpeg -hide_banner -nostats -ignore_length 1 -i '$rawPath' " +
            "-af loudnorm=print_format=json -f null - >/dev/null 2>'$tmp'")
        val out = sh("cat '$tmp' 2>/dev/null; rm -f '$tmp'")
        // Only the integrated loudness is essential; the rest get sane fallbacks so a missing
        // field never aborts the whole analysis.
        val i = grab(out, "input_i") ?: return null
        val tp = grab(out, "input_tp") ?: -1f
        val lra = grab(out, "input_lra") ?: 7f
        val th = grab(out, "input_thresh") ?: (i - 10f)
        return Analysis(i, tp, lra, th)
    }

    private fun masterChain(p: Params, a: Analysis?): String {
        val tgt = p.targetLufs; val cl = p.ceiling
        return when {
            p.drive > 0f ->
                "volume=${p.drive}dB,alimiter=limit=${cl}dB:attack=5:release=50:level=false," +
                    "loudnorm=I=$tgt:TP=$cl:LRA=11"
            a != null ->
                "loudnorm=I=$tgt:TP=$cl:LRA=11:measured_I=${a.i}:measured_tp=${a.tp}:measured_lra=${a.lra}:measured_thresh=${a.thresh}:linear=true"
            else ->
                "loudnorm=I=$tgt:TP=$cl:LRA=11"
        }
    }

    /**
     * Render the master into the take folder. drive+limiter then loudnorm to target.
     * keep → also leaves 04_master.wav. clean → prepends the de-pocket stage.
     * Writes manifest.json. Returns success.
     */
    fun render(rawPath: String, takeDir: String, p: Params, a: Analysis?, keep: Boolean, clean: Boolean, trim: Pair<Float, Float>? = null): Boolean {
        val base = masterChain(p, a)
        var chain = if (clean) "$DEPOCKET,$base" else base
        if (trim != null) chain = "atrim=start=${trim.first}:end=${trim.second},asetpts=PTS-STARTPTS,$chain"
        val mid = "$takeDir/04_master.wav"
        val out = "$takeDir/05_master.${p.format}"
        // 1) apply chain → 24-bit wav master (-ignore_length tolerates unfinalised headers)
        ff("-y -ignore_length 1 -i '$rawPath' -af '$chain' -c:a pcm_s24le '$mid'")
        // 2) encode deliverable
        val enc = if (p.format == "flac") "-c:a flac" else "-c:a libmp3lame -b:a 320k"
        ff("-y -i '$mid' $enc '$out'")
        val ok = sizeOf(out) > 1000L
        if (ok) writeManifest(takeDir, p, a, clean)
        if (!keep) sh("rm -f '$mid'")
        return ok
    }

    private fun writeManifest(takeDir: String, p: Params, a: Analysis?, clean: Boolean) {
        val inJson = if (a != null) "{\"i\":${a.i},\"tp\":${a.tp},\"lra\":${a.lra}}" else "null"
        val json = "{\"master\":\"05_master.${p.format}\",\"target\":${p.targetLufs}," +
            "\"drive\":${p.drive},\"ceiling\":${p.ceiling},\"format\":\"${p.format}\"," +
            "\"clean\":$clean,\"in\":$inJson}"
        val b64 = Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP)
        sh("echo $b64 | base64 -d > '$takeDir/manifest.json'")
    }
}
