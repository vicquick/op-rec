package com.oprec.capture

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Desktop mastering via system ffmpeg (must be on PATH). Same filter chains as Android. */
object MasterEngine {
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

    /** All mastered versions in a take dir, oldest→newest. Legacy 05_master.* folds in as v0. */
    fun listMasters(takeDir: String): List<MasterVersion> {
        val re = Regex("(?: \\(master (\\d+)\\)|_master(\\d+))\\.(mp3|flac)$")
        val legacy = Regex("^05_master\\.(mp3|flac)$")
        val dir = File(takeDir)
        val files = dir.listFiles()?.map { it.name } ?: emptyList()
        return files.mapNotNull { f ->
            re.find(f)?.let { MasterVersion((it.groupValues[1] + it.groupValues[2]).toInt(), it.groupValues[3], "$takeDir/$f", f, f.substring(0, it.range.first)) }
                ?: legacy.find(f)?.let { MasterVersion(0, it.groupValues[1], "$takeDir/$f", f, "orig") }
        }.sortedBy { it.version }
    }

    private fun nextVersion(takeDir: String): Int =
        (listMasters(takeDir).maxOfOrNull { it.version } ?: 0) + 1

    fun masterName(stem: String, version: Int, format: String) = "$stem (master $version).$format"

    fun deleteMaster(path: String): Boolean {
        val f = File(path)
        if (!Trash.move(f)) return false
        TakeInfo.update(f.parentFile) { info -> TakeInfo.setMasters(info, TakeInfo.masters(info).filter { it.optString("file") != f.name }) }
        return true
    }

    /** Give one master its own name. */
    fun renameMaster(takeDir: String, v: MasterVersion, newName: String) {
        val to = masterName(TakesRepo.safeName(newName).ifEmpty { "take" }, v.version, v.format)
        if (to == v.fileName || File(takeDir, to).exists() || !File(v.path).renameTo(File(takeDir, to))) return
        TakeInfo.update(File(takeDir)) { info -> TakeInfo.masters(info).forEach { if (it.optString("file") == v.fileName) it.put("file", to) } }
    }

    // The take's chosen default master — the version highlighted amber in the master
    // screen. Kept in take.json, so it travels with the take; before 0.3 in its own file.
    private const val DEFAULT_FILE = "master_default.txt"

    fun readDefaultVersion(takeDir: String): Int? =
        TakeInfo.read(File(takeDir))?.takeIf { it.has("default") }?.optInt("default") ?: runCatching { File(takeDir, DEFAULT_FILE).readText().trim().toIntOrNull() }.getOrNull()

    fun writeDefaultVersion(takeDir: String, version: Int) {
        runCatching { TakeInfo.update(File(takeDir)) { it.put("default", version) } }
    }

    /** The version a take plays by default: its saved pick, else the newest render. */
    fun defaultMaster(takeDir: String): MasterVersion? {
        val all = listMasters(takeDir)
        if (all.isEmpty()) return null
        val pick = readDefaultVersion(takeDir)
        return all.firstOrNull { it.version == pick } ?: all.maxByOrNull { it.version }
    }

    private fun ff(args: List<String>): List<String> = sh(listOf("ffmpeg", "-hide_banner", "-nostats") + args)

    private fun sh(cmd: List<String>): List<String> = try {
        val p = ProcessBuilder(cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        p.waitFor()
        out
    } catch (e: Exception) {
        emptyList()
    }

    // -ignore_length reads WAV files whose header was never finished; only WAV knows it
    private fun input(path: String) =
        if (path.endsWith(".wav")) listOf("-ignore_length", "1", "-i", path) else listOf("-i", path)

    private fun run(args: List<String>): Boolean = runCatching {
        ProcessBuilder(listOf("ffmpeg", "-v", "error", "-nostdin", "-y") + args)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start().waitFor() == 0
    }.getOrDefault(false)

    /**
     * [exact32] writes 32-bit FLAC. ffmpeg otherwise stops at 24 bits, but the OP-XY uses all 32.
     * ffmpeg before 6.0 cannot do it; the caller compares the sound and then keeps the WAV.
     */
    fun toFlac(from: File, to: File, exact32: Boolean = false): Boolean {
        val bits = if (exact32) listOf("-strict", "experimental", "-sample_fmt", "s32", "-bits_per_raw_sample", "32") else emptyList()
        return run(input(from.path) + listOf("-c:a", "flac") + bits + listOf("-f", "flac", to.path))
    }

    fun toWav(from: File, to: File): Boolean = run(input(from.path) + listOf("-bitexact", "-f", "wav", to.path))

    /** A checksum of the decoded samples at 32 bits, the same for two files only if their sound is identical. */
    fun audioHash(f: File): String? = runCatching {
        val name = if (f.name.endsWith(".part")) listOf("-f", "flac", "-i", f.path) else input(f.path)
        val p = ProcessBuilder(listOf("ffmpeg", "-v", "error", "-nostdin") + name + listOf("-map", "0:a", "-c:a", "pcm_s32le", "-f", "md5", "-"))
            .redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val out = p.inputStream.bufferedReader().readText().trim()
        out.takeIf { p.waitFor() == 0 && it.startsWith("MD5=") }
    }.getOrNull()

    private fun sizeOf(path: String): Long = File(path).length()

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
        val safeTag = tag.replace(Regex("[^A-Za-z0-9_]"), "_")
        val tmpDir = File(System.getProperty("java.io.tmpdir"))
        val tmp = File(tmpDir, "oprec_loudnorm_$safeTag.json")
        val prog = File(tmpDir, "oprec_prog_$safeTag.txt")
        val track = onProgress != null && durSec > 0
        val cmd = mutableListOf("ffmpeg", "-hide_banner", "-nostats")
        if (track) cmd += listOf("-stats_period", "0.15", "-progress", prog.absolutePath)
        cmd += input(rawPath) + listOf(
            "-af", "loudnorm=print_format=json",
            "-f", "null", "-",
        )
        if (track) {
            prog.delete()
            val p = runCatching {
                ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.to(tmp)).start()
            }.getOrNull()
            if (p != null) {
                while (p.isAlive) {
                    Thread.sleep(120)
                    val us = runCatching {
                        prog.takeIf { it.exists() }?.readLines()
                            ?.lastOrNull { it.startsWith("out_time_us") }
                            ?.substringAfter("=")?.trim()?.toLongOrNull()
                    }.getOrNull()
                    if (us != null) onProgress!!((us / (durSec * 1_000_000f)).coerceIn(0f, 0.99f))
                }
                p.waitFor()
                onProgress!!(1f)
            }
            prog.delete()
        } else {
            runCatching {
                ProcessBuilder(cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.to(tmp)).start().waitFor()
            }
        }
        val out = runCatching { tmp.readLines() }.getOrDefault(emptyList())
        tmp.delete()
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
        File(mid).parentFile.mkdirs()
        val out = "$takeDir/$fileName"
        // 1) apply chain → 24-bit wav master (-ignore_length tolerates unfinalised headers)
        ff(listOf("-y") + input(rawPath) + listOf("-af", chain, "-c:a", "pcm_s24le", mid))
        // 2) encode deliverable
        val enc = if (p.format == "flac") listOf("-c:a", "flac") else listOf("-c:a", "libmp3lame", "-b:a", "320k")
        ff(listOf("-y", "-i", mid) + enc + listOf(out))
        val ok = sizeOf(out) > 1000L
        if (ok) runCatching { remember(takeDir, fileName, ver, p, a, clean, trim) } else File(out).delete()
        if (!keep || !ok) File(mid).delete()
        File(mid).parentFile.delete() // only when empty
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
        TakeInfo.update(File(takeDir)) { info ->
            if (a != null) info.put("loudness", JSONObject().put("lufs", n(a.i)).put("peak", n(a.tp)).put("range", n(a.lra)))
            TakeInfo.setMasters(info, TakeInfo.masters(info).filter { it.optInt("version") != ver } + m)
        }
    }
}
