package com.oprec.capture

import com.oprec.capture.Root.q
import com.oprec.capture.Root.sh
import org.json.JSONArray
import org.json.JSONObject

/** On-device mastering via Termux's ffmpeg (run as root). Measure + render the club chain. */
object MasterEngine {
    // ffmpeg is staged into our OWN app data dir (bin/ + lib/) rather than run from
    // Termux: the app's root shell (su) is not mlstrustedsubject, so it can't cross into
    // Termux's SELinux MLS categories — "ffmpeg: inaccessible or not found". Our own
    // app_data_file is always reachable. Staged by scripts/stage-ffmpeg.sh, path in Root.

    // de-pocket / clean stage (restores muffled mic recordings; off by default for line-in)
    private const val DEPOCKET =
        "highpass=f=85,afftdn=nr=10:nf=-30,equalizer=f=250:t=q:w=1.4:g=-3," +
            "equalizer=f=3500:t=q:w=1.2:g=4,treble=g=4:f=4500,crystalizer=i=1.8," +
            "acompressor=threshold=-18dB:ratio=3:attack=15:release=180:makeup=3"

    data class Analysis(val i: Float, val tp: Float, val lra: Float, val thresh: Float)
    data class Params(val targetLufs: Float, val drive: Float, val ceiling: Float, val format: String)

    /** One rendered master on disk: "<name> (master <version>).<format>", or <name>_master<version> before 0.3. */
    data class MasterVersion(val version: Int, val format: String, val path: String, val fileName: String, val name: String)

    /** Filesystem-safe stem from a take's display name; falls back to the folder id. */
    fun slug(name: String, fallback: String): String {
        fun clean(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return clean(name).ifBlank { clean(fallback).ifBlank { "take" } }
    }

    private val MASTER = Regex("(?: \\(master (\\d+)\\)|_master(\\d+))\\.(mp3|flac)$")
    private val LEGACY = Regex("^05_master\\.(mp3|flac)$")

    fun isMaster(fileName: String) = MASTER.containsMatchIn(fileName) || LEGACY.containsMatchIn(fileName)

    /** All mastered versions in a take dir, oldest→newest. Legacy 05_master.* folds in as v0. */
    fun listMasters(takeDir: String): List<MasterVersion> =
        sh("ls -1 ${q(takeDir)} 2>/dev/null").mapNotNull { f ->
            MASTER.find(f)?.let {
                MasterVersion((it.groupValues[1] + it.groupValues[2]).toInt(), it.groupValues[3], "$takeDir/$f", f, f.substring(0, it.range.first))
            } ?: LEGACY.find(f)?.let { MasterVersion(0, it.groupValues[1], "$takeDir/$f", f, "orig") }
        }.sortedBy { it.version }

    private fun nextVersion(takeDir: String): Int =
        (listMasters(takeDir).maxOfOrNull { it.version } ?: 0) + 1

    fun masterName(stem: String, version: Int, format: String) = "$stem (master $version).$format"

    fun deleteMaster(path: String) {
        sh("rm -f ${q(path)}")
        val name = path.substringAfterLast('/')
        TakeInfo.update(path.substringBeforeLast('/')) { info ->
            TakeInfo.setMasters(info, TakeInfo.masters(info).filter { it.optString("file") != name })
        }
    }

    /** Give one master its own name. */
    fun renameMaster(takeDir: String, v: MasterVersion, newName: String) {
        val to = masterName(TakesRepo.safeName(newName).ifEmpty { "take" }, v.version, v.format)
        if (to == v.fileName || !Root.ok("[ ! -e ${q("$takeDir/$to")} ] && mv ${q(v.path)} ${q("$takeDir/$to")}")) return
        TakeInfo.update(takeDir) { info -> TakeInfo.masters(info).forEach { if (it.optString("file") == v.fileName) it.put("file", to) } }
    }

    // The take's chosen default master — the version highlighted amber in the master
    // screen. Kept in take.json, so it travels with the take; before 0.3 in its own file.
    private const val DEFAULT_FILE = "master_default.txt"

    fun readDefaultVersion(takeDir: String): Int? =
        TakeInfo.read(takeDir)?.takeIf { it.has("default") }?.optInt("default")
            ?: Root.read("$takeDir/$DEFAULT_FILE")?.trim()?.toIntOrNull()

    fun writeDefaultVersion(takeDir: String, version: Int) {
        TakeInfo.update(takeDir) { it.put("default", version) }
    }

    /** The version a take plays by default: its saved pick, else the newest render. */
    fun defaultMaster(takeDir: String): MasterVersion? {
        val all = listMasters(takeDir)
        if (all.isEmpty()) return null
        val pick = readDefaultVersion(takeDir)
        return all.firstOrNull { it.version == pick } ?: all.maxByOrNull { it.version }
    }

    private fun ff(args: String): Boolean = Root.ok("ffmpeg -hide_banner -nostats -nostdin $args")

    // -ignore_length reads WAV files whose header was never finished; only WAV knows it
    private fun input(path: String) = (if (path.endsWith(".wav")) "-ignore_length 1 " else "") + "-i ${q(path)}"

    /**
     * [exact32] writes 32-bit FLAC. ffmpeg otherwise stops at 24 bits, but the OP-XY uses all 32.
     * ffmpeg before 6.0 cannot do it; the caller compares the sound and then keeps the WAV.
     */
    fun toFlac(from: String, to: String, exact32: Boolean = false): Boolean =
        ff("-y ${input(from)} -c:a flac ${if (exact32) "-strict experimental -sample_fmt s32 -bits_per_raw_sample 32 " else ""}-f flac ${q(to)}")

    fun toWav(from: String, to: String): Boolean = ff("-y ${input(from)} -bitexact -f wav ${q(to)}")

    /** A checksum of the decoded samples at 32 bits, the same for two files only if their sound is identical. */
    fun audioHash(path: String): String? {
        val src = if (path.endsWith(".part")) "-f flac -i ${q(path)}" else input(path)
        return sh("ffmpeg -v error -nostdin $src -map 0:a -c:a pcm_s32le -f md5 - 2>/dev/null").firstOrNull { it.startsWith("MD5=") }?.trim()
    }

    private fun grab(lines: List<String>, key: String): Float? {
        val re = Regex("\"$key\"\\s*:\\s*\"(-?[0-9.]+)\"")
        for (l in lines) re.find(l)?.let { return it.groupValues[1].toFloatOrNull() }
        return null
    }

    /**
     * @param tag makes the loudnorm scratch file unique — several measures can run
     * concurrently (analyse-all) and must not clobber each other's JSON.
     */
    fun measure(rawPath: String, tag: String = "single", durSec: Int = 0, onProgress: ((Float) -> Unit)? = null): Analysis? {
        // loudnorm prints its JSON on STDERR. Capturing su's merged stderr stream directly is
        // unreliable on KernelSU (its su -c can allocate a PTY / buffer oddly, swallowing the
        // block) — which made analysis silently fail every time. Instead redirect the JSON to a
        // file inside the shell and read that back: bulletproof regardless of how su pipes.
        // -ignore_length tolerates unfinalised WAV headers (data_sz=0 after a USB-yank stop).
        val safeTag = tag.replace(Regex("[^A-Za-z0-9_]"), "_")
        val tmp = "${Root.tmp}/oprec_loudnorm_$safeTag.json"
        val prog = "${Root.tmp}/oprec_prog_$safeTag.txt"
        val track = onProgress != null && durSec > 0
        // -stats_period 0.15 makes ffmpeg emit -progress ~7×/s (default is 0.5s), so a
        // single take's bar creeps smoothly instead of stepping on coarse updates.
        val cmd = "ffmpeg -hide_banner -nostats " + (if (track) "-stats_period 0.15 -progress '$prog' " else "") +
            "-nostdin ${input(rawPath)} -af loudnorm=print_format=json -f null - >/dev/null 2>'$tmp'"
        if (track) {
            // real progress: ffmpeg -progress writes out_time_us periodically; poll it (single
            // sequential su every ~180ms — not the concurrent su-hammer that empties lists).
            sh("rm -f '$prog'")
            val p = runCatching { ProcessBuilder(Root.shell + (Root.setup + cmd)).redirectErrorStream(true).start() }.getOrNull()
            if (p != null) {
                while (p.isAlive) {
                    Thread.sleep(120)
                    val us = sh("grep -a out_time_us '$prog' 2>/dev/null | tail -1")
                        .firstOrNull()?.substringAfter("=")?.trim()?.toLongOrNull()
                    if (us != null) onProgress!!((us / (durSec * 1_000_000f)).coerceIn(0f, 0.99f))
                }
                p.waitFor()
                onProgress!!(1f)
            }
            sh("rm -f '$prog'")
        } else {
            sh(cmd)
        }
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
     * keep → also leaves the uncompressed master in work/. clean → prepends the de-pocket stage.
     * Writes its settings to take.json. Returns the version, or -1.
     */
    fun render(rawPath: String, takeDir: String, stem: String, p: Params, a: Analysis?, keep: Boolean, clean: Boolean, trim: Pair<Float, Float>? = null): Int {
        val base = masterChain(p, a)
        var chain = if (clean) "$DEPOCKET,$base" else base
        if (trim != null) chain = "atrim=start=${trim.first}:end=${trim.second},asetpts=PTS-STARTPTS,$chain"
        val ver = nextVersion(takeDir)
        val fileName = masterName(stem, ver, p.format)
        val mid = workFile(takeDir, ver)
        val out = "$takeDir/$fileName"
        sh("mkdir -p ${q("$takeDir/work")}")
        // 1) apply chain → 24-bit wav master  2) encode deliverable
        val enc = if (p.format == "flac") "-c:a flac" else "-c:a libmp3lame -b:a 320k"
        val ok = ff("-y ${input(rawPath)} -af ${q(chain)} -c:a pcm_s24le ${q(mid)}") && ff("-y -i ${q(mid)} $enc ${q(out)}")
        if (ok) runCatching { remember(takeDir, fileName, ver, p, a, clean, trim) } else sh("rm -f ${q(out)}")
        if (!keep || !ok) sh("rm -f ${q(mid)}")
        sh("rmdir ${q("$takeDir/work")} 2>/dev/null") // only when empty
        return if (ok) ver else -1
    }

    /** The uncompressed master, kept with "keep intermediates". */
    fun workFile(takeDir: String, version: Int) = "$takeDir/work/master $version.wav"

    /** Every master keeps the settings it was made with. */
    private fun remember(takeDir: String, fileName: String, ver: Int, p: Params, a: Analysis?, clean: Boolean, trim: Pair<Float, Float>?) {
        fun n(v: Float) = Math.round(v * 100.0) / 100.0
        val m = JSONObject().put("file", fileName).put("version", ver).put("format", p.format)
            .put("lufs", n(p.targetLufs)).put("drive", n(p.drive)).put("ceiling", n(p.ceiling)).put("clean", clean)
        if (trim != null) m.put("trim", JSONArray(listOf(n(trim.first), n(trim.second))))
        TakeInfo.update(takeDir) { info ->
            if (a != null) info.put("loudness", JSONObject().put("lufs", n(a.i)).put("peak", n(a.tp)).put("range", n(a.lra)))
            TakeInfo.setMasters(info, TakeInfo.masters(info).filter { it.optInt("version") != ver } + m)
        }
    }
}
