package com.oprec.capture

import org.json.JSONObject
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** A recorded take on disk. */
data class TakeFile(
    val id: String,        // never changes, e.g. take_1782846868447; also the key of cached data
    val name: String,      // display name, "" if unnamed
    val sizeBytes: Long,
    val ms: Long,          // when it was recorded, epoch millis
    val durSec: Int,
    val mastered: Boolean,
    val dir: String,       // the take's folder
) {
    /** The untouched recording. Looked up each time, because it can turn from WAV into FLAC. */
    val rawPath: String get() = (TakesRepo.original(File(dir)) ?: File(dir, TakesRepo.RECORDING)).path
}

/**
 * The takes folder. A take is a folder like "2026-12-28 night bus" with
 * "night bus (original).flac", "night bus (master 1).mp3" and take.json.
 * While recording, and in takes from before 0.3, it is take_<millis>/00_raw.wav.
 */
object TakesRepo {
    const val RECORDING = "00_raw.wav"
    private val ORIGINAL = Regex(" \\(original\\)\\.(wav|flac)$")

    /** A name that is safe as a file name on every system, or "" when nothing is left of it. */
    fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").replace(Regex("\\s+"), " ")
            .trim { it == ' ' || it == '.' }.take(80).trim()

    fun original(dir: File): File? {
        TakeInfo.read(dir)?.optString("original")?.takeIf { it.isNotBlank() }
            ?.let { File(dir, it) }?.takeIf { it.isFile }?.let { return it }
        File(dir, RECORDING).takeIf { it.isFile }?.let { return it }
        return dir.listFiles { f -> f.isFile && ORIGINAL.containsMatchIn(f.name) }?.maxByOrNull { it.name }
    }

    fun load(d: File): TakeFile? {
        val raw = original(d) ?: return null
        val info = TakeInfo.read(d)
        val id = info?.optString("id")?.takeIf { it.isNotBlank() } ?: d.name
        val name = if (info != null && info.has("name")) info.optString("name")
        else runCatching { File(d, "name.txt").readText().trim() }.getOrDefault("")
        val ms = info?.optLong("ms")?.takeIf { it > 0 } ?: id.removePrefix("take_").toLongOrNull() ?: raw.lastModified()
        return TakeFile(id, name, raw.length(), ms, seconds(raw), MasterEngine.listMasters(d.path).isNotEmpty(), d.path)
    }

    fun list(dir: String): List<TakeFile> =
        (File(dir).listFiles { f -> f.isDirectory && !f.name.startsWith(".") } ?: emptyArray())
            .mapNotNull { runCatching { load(it) }.getOrNull() }
            .distinctBy { it.id }

    private fun seconds(raw: File): Int = runCatching {
        val head = ByteArray(44)
        raw.inputStream().use { it.readNBytes(head, 0, 44) }
        if (raw.extension == "flac") WavUtil.flacDurationSec(head) else WavUtil.durationSec(head, raw.length())
    }.getOrDefault(0)

    /**
     * Gives a take its name: the folder, the original, and the masters that carry the old name.
     * Also brings a take from before 0.3 to the current layout. Returns the take in its new place.
     */
    fun rename(take: TakeFile, name: String, device: String? = null): TakeFile {
        val dir = File(take.dir)
        val raw = original(dir) ?: return take
        val time = Instant.ofEpochMilli(take.ms).atZone(ZoneId.systemDefault())
        val clean = safeName(name)
        val stem = clean.ifEmpty { "take" }
        val oldStems = setOf(safeName(take.name).ifEmpty { "take" }, MasterEngine.slug(take.name, take.id), "orig")

        val newRaw = File(dir, "$stem (original).${raw.extension}")
        if (newRaw != raw) check(raw.renameTo(newRaw)) { "cannot rename ${raw.name}" }
        val renamed = HashMap<String, String>()
        for (m in MasterEngine.listMasters(dir.path)) {
            if (m.name !in oldStems) continue
            val to = MasterEngine.masterName(stem, m.version, m.format)
            if (to != m.fileName && File(m.path).renameTo(File(dir, to))) renamed[m.fileName] = to
        }
        val manifest = File(dir, "manifest.json")
        val version = MasterEngine.readDefaultVersion(dir.path)
        TakeInfo.update(dir) { info ->
            importOld(info, runCatching { manifest.readText() }.getOrNull())
            if (version != null && version > 0) info.put("default", version)
            info.put("id", take.id).put("ms", take.ms).put("name", name.trim())
            info.put("recorded", time.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            info.put("seconds", take.durSec).put("original", newRaw.name)
            if (device != null) info.put("device", device)
            TakeInfo.masters(info).forEach { m -> renamed[m.optString("file")]?.let { m.put("file", it) } }
        }
        listOf("name.txt", "manifest.json", "master_default.txt").forEach { File(dir, it).delete() }
        // the uncompressed file of the newest master
        val oldWork = File(dir, "04_master.wav")
        val newest = MasterEngine.listMasters(dir.path).lastOrNull()?.version
        if (oldWork.isFile && newest != null) {
            val to = File(MasterEngine.workFile(dir.path, newest))
            to.parentFile.mkdirs()
            if (!to.exists()) oldWork.renameTo(to)
        }

        val title = time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + " " +
            clean.ifEmpty { "take " + time.format(DateTimeFormatter.ofPattern("HH.mm")) }
        var target = File(dir.parentFile, title)
        var n = 2
        while (target != dir && target.exists()) target = File(dir.parentFile, "$title ${n++}")
        val place = if (target == dir || dir.renameTo(target)) target else dir
        return load(place) ?: take
    }

    /** What the files of a take from before 0.3 say about its last master, in today's form. */
    private fun importOld(info: JSONObject, manifest: String?) {
        val old = manifest?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return
        if (TakeInfo.masters(info).isNotEmpty() || !old.has("version")) return
        val m = JSONObject().put("file", old.optString("master")).put("version", old.optInt("version")).put("format", old.optString("format"))
            .put("lufs", old.optDouble("target", -9.0)).put("drive", old.optDouble("drive", 0.0))
            .put("ceiling", old.optDouble("ceiling", -1.0)).put("clean", old.optBoolean("clean"))
        TakeInfo.setMasters(info, listOf(m))
    }

    /** Takes that still have the layout from before 0.3. */
    fun old(takes: List<TakeFile>): List<TakeFile> = takes.filter { TakeInfo.read(File(it.dir)) == null }

    /** Brings one old take to the current layout. Its sound, masters, name and date stay the same. */
    fun tidy(take: TakeFile, flac: Boolean): TakeFile {
        val t = rename(take, take.name)
        return if (flac) compress(t) else t
    }

    /**
     * Turns the original from WAV into FLAC, about half the size. The WAV is only removed when the
     * FLAC decodes to exactly the same samples; a true 32-bit recording does not and stays a WAV.
     */
    fun compress(take: TakeFile): TakeFile {
        val dir = File(take.dir)
        val wav = original(dir)?.takeIf { it.extension == "wav" } ?: return take
        val tmp = File(dir, "original.flac.part")
        val flac = File(dir, wav.nameWithoutExtension + ".flac")
        try {
            // 24 bits when that holds everything, because more players open it; otherwise all 32
            val want = MasterEngine.audioHash(wav) ?: return take
            val same = listOf(false, true).any { MasterEngine.toFlac(wav, tmp, exact32 = it) && MasterEngine.audioHash(tmp) == want }
            if (!same) return take
            if (!tmp.renameTo(flac)) return take
            TakeInfo.update(dir) { it.put("original", flac.name) }
            wav.delete()
        } finally {
            tmp.delete()
        }
        return load(dir) ?: take
    }

    fun delete(take: TakeFile): Boolean = Trash.move(File(take.dir))
}
