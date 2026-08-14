package com.oprec.capture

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

    /** One rendered master on disk: <name>_master<version>.<format>. */
    data class MasterVersion(val version: Int, val format: String, val path: String, val fileName: String, val name: String)

    /** Filesystem-safe stem from a take's display name; falls back to the folder id. */
    fun slug(name: String, fallback: String): String {
        fun clean(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-')
        return clean(name).ifBlank { clean(fallback).ifBlank { "take" } }
    }

    /** All mastered versions in a take dir, oldest→newest. Legacy 05_master.* folds in as v0. */
    fun listMasters(takeDir: String): List<MasterVersion> {
        val re = Regex("_master(\\d+)\\.(mp3|flac)$")
        val legacy = Regex("^05_master\\.(mp3|flac)$")
        val dir = File(takeDir)
        val files = dir.listFiles()?.map { it.name } ?: emptyList()
        return files.mapNotNull { f ->
            re.find(f)?.let { MasterVersion(it.groupValues[1].toInt(), it.groupValues[2], "$takeDir/$f", f, f.substringBefore("_master")) }
                ?: legacy.find(f)?.let { MasterVersion(0, it.groupValues[1], "$takeDir/$f", f, "orig") }
        }.sortedBy { it.version }
    }

    private fun nextVersion(takeDir: String): Int =
        (listMasters(takeDir).maxOfOrNull { it.version } ?: 0) + 1

    fun deleteMaster(path: String) { File(path).delete() }

    /** Rename a master version's file stem, preserving the _masterN.ext suffix. */
    fun renameMaster(takeDir: String, v: MasterVersion, newName: String) {
        val stem = slug(newName, "master")
        val dst = "$takeDir/${stem}_master${v.version}.${v.format}"
        if (dst != v.path) File(v.path).renameTo(File(dst))
    }

    // The take's chosen default master — the version highlighted amber in the master
    // screen. Persisted next to the audio (like name.txt) so it travels with the take.
    private const val DEFAULT_FILE = "master_default.txt"

    fun readDefaultVersion(takeDir: String): Int? =
        runCatching { File(takeDir, DEFAULT_FILE).readText().trim().toIntOrNull() }.getOrNull()

    fun writeDefaultVersion(takeDir: String, version: Int) {
        runCatching { File(takeDir, DEFAULT_FILE).writeText(version.toString()) }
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
        cmd += listOf(
            "-ignore_length", "1", "-i", rawPath, "-af", "loudnorm=print_format=json",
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
     * keep → also leaves 04_master.wav. clean → prepends the de-pocket stage.
     * Writes manifest.json. Returns success.
     */
    fun render(rawPath: String, takeDir: String, slug: String, p: Params, a: Analysis?, keep: Boolean, clean: Boolean, trim: Pair<Float, Float>? = null): Int {
        val base = masterChain(p, a)
        var chain = if (clean) "$DEPOCKET,$base" else base
        if (trim != null) chain = "atrim=start=${trim.first}:end=${trim.second},asetpts=PTS-STARTPTS,$chain"
        val ver = nextVersion(takeDir)
        val fileName = "${slug}_master${ver}.${p.format}"
        val mid = "$takeDir/04_master.wav"
        val out = "$takeDir/$fileName"
        // 1) apply chain → 24-bit wav master (-ignore_length tolerates unfinalised headers)
        ff(listOf("-y", "-ignore_length", "1", "-i", rawPath, "-af", chain, "-c:a", "pcm_s24le", mid))
        // 2) encode deliverable
        val enc = if (p.format == "flac") listOf("-c:a", "flac") else listOf("-c:a", "libmp3lame", "-b:a", "320k")
        ff(listOf("-y", "-i", mid) + enc + listOf(out))
        val ok = sizeOf(out) > 1000L
        if (ok) writeManifest(takeDir, fileName, ver, p, a, clean)
        if (!keep) File(mid).delete()
        return if (ok) ver else -1
    }

    private fun writeManifest(takeDir: String, fileName: String, ver: Int, p: Params, a: Analysis?, clean: Boolean) {
        val inJson = if (a != null) "{\"i\":${a.i},\"tp\":${a.tp},\"lra\":${a.lra}}" else "null"
        val json = "{\"master\":\"$fileName\",\"version\":$ver,\"target\":${p.targetLufs}," +
            "\"drive\":${p.drive},\"ceiling\":${p.ceiling},\"format\":\"${p.format}\"," +
            "\"clean\":$clean,\"in\":$inJson}"
        runCatching { File(takeDir, "manifest.json").writeText(json) }
    }
}
