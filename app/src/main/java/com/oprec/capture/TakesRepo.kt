package com.oprec.capture

import com.oprec.capture.Root.q
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Base64

/** A recorded take on disk. */
data class TakeFile(
    val id: String,        // never changes, e.g. take_1782846868447; also the key of cached data
    val name: String,      // display name, "" if unnamed
    val sizeBytes: Long,
    val ms: Long,          // when it was recorded, epoch millis
    val durSec: Int,
    val mastered: Boolean,
    val dir: String,       // the take's folder
    val tidy: Boolean = true, // false when it still has the layout from before 0.3
) {
    /** The untouched recording. Asks the root shell each time, because it can turn from WAV into FLAC. */
    val rawPath: String get() = TakesRepo.original(dir) ?: "$dir/${TakesRepo.RECORDING}"
}

/** A deleted take, which can be put back for [TakesRepo.TRASH_DAYS] days. */
data class DeletedTake(val path: String, val folder: String, val deletedSec: Long)

/**
 * The takes folder. A take is a folder like "2026-12-28 night bus" with
 * "night bus (original).flac", "night bus (master 1).mp3" and take.json.
 * While recording, and in takes from before 0.3, it is take_<millis>/00_raw.wav.
 * The Linux app reads and writes the same layout.
 */
object TakesRepo {
    const val RECORDING = "00_raw.wav"
    const val TRASH_DAYS = 30
    private const val TRASH = ".trash"
    private val ORIGINAL = Regex(" \\(original\\)\\.(wav|flac)$")
    private val TRASHED = Regex("^(\\d{10})_(.+)$")

    /** A name that is safe as a file name on every system, or "" when nothing is left of it. */
    fun safeName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), " ").replace(Regex("\\s+"), " ")
            .trim { it == ' ' || it == '.' }.take(80).trim()

    fun original(dir: String): String? = load(dir)?.second

    fun load(dir: String): Pair<TakeFile, String>? = scan(q(dir)).firstOrNull()

    fun list(dir: String): List<TakeFile> = scan("${q(dir)}/*").map { it.first }.distinctBy { it.id }

    /** Reads all matching folders with one root shell, which is much faster than one for each. */
    private fun scan(pattern: String): List<Pair<TakeFile, String>> {
        val out = Root.sh(
            "for d in $pattern; do [ -d \"\$d\" ] || continue; echo \"D|\$d\"; " +
                "[ -f \"\$d/${TakeInfo.FILE}\" ] && echo \"J|\$(base64 < \"\$d/${TakeInfo.FILE}\" | tr -d '\\n')\"; " +
                "[ -f \"\$d/name.txt\" ] && echo \"N|\$(base64 < \"\$d/name.txt\" | tr -d '\\n')\"; " +
                "for w in \"\$d/$RECORDING\" \"\$d\"/*' (original).'*; do [ -f \"\$w\" ] && " +
                "echo \"H|\$(dd if=\"\$w\" bs=44 count=1 2>/dev/null | base64 | tr -d '\\n')|\$w\"; done; " +
                "stat -c 'F|%s|%n' \"\$d\"/* 2>/dev/null; done",
        )
        val takes = mutableListOf<Pair<TakeFile, String>>()
        var dir = ""
        var info: JSONObject? = null
        var oldName = ""
        val heads = LinkedHashMap<String, ByteArray>()
        val sizes = LinkedHashMap<String, Long>()
        fun finish() {
            if (dir.isNotEmpty()) take(dir, info, oldName, heads, sizes)?.let { takes += it }
            info = null; oldName = ""; heads.clear(); sizes.clear()
        }
        for (line in out) {
            val p = line.split("|", limit = 3)
            when (p[0]) {
                "D" -> { finish(); dir = line.substring(2) }
                "J" -> info = Root.decode(line.substring(2))?.let { runCatching { JSONObject(it) }.getOrNull() }
                "N" -> oldName = Root.decode(line.substring(2))?.trim() ?: ""
                "H" -> if (p.size == 3) heads[p[2].substringAfterLast('/')] =
                    runCatching { Base64.getDecoder().decode(p[1]) }.getOrDefault(ByteArray(0))
                "F" -> if (p.size == 3) sizes[p[2].substringAfterLast('/')] = p[1].toLongOrNull() ?: 0L
            }
        }
        finish()
        return takes
    }

    private fun take(
        dir: String, info: JSONObject?, oldName: String, heads: Map<String, ByteArray>, sizes: Map<String, Long>,
    ): Pair<TakeFile, String>? {
        val raw = info?.optString("original")?.takeIf { it in heads }
            ?: RECORDING.takeIf { it in heads }
            ?: heads.keys.filter { ORIGINAL.containsMatchIn(it) }.maxOrNull()
            ?: return null
        val size = sizes[raw] ?: return null
        val head = heads.getValue(raw)
        val id = info?.optString("id")?.takeIf { it.isNotBlank() } ?: dir.substringAfterLast('/')
        val name = if (info != null && info.has("name")) info.optString("name") else oldName
        val ms = info?.optLong("ms")?.takeIf { it > 0 } ?: id.removePrefix("take_").toLongOrNull() ?: 0L
        val sec = if (raw.endsWith(".flac")) WavUtil.flacDurationSec(head) else WavUtil.durationSec(head, size)
        val mastered = sizes.keys.any { MasterEngine.isMaster(it) }
        return TakeFile(id, name, size, ms, sec, mastered, dir, info != null) to "$dir/$raw"
    }

    /**
     * Gives a take its name: the folder, the original, and the masters that carry the old name.
     * Also brings a take from before 0.3 to the current layout. Returns the take in its new place.
     */
    fun rename(take: TakeFile, name: String, device: String? = null): TakeFile {
        val dir = take.dir
        val raw = original(dir) ?: return take
        val time = Instant.ofEpochMilli(take.ms).atZone(ZoneId.systemDefault())
        val clean = safeName(name)
        val stem = clean.ifEmpty { "take" }
        val oldStems = setOf(safeName(take.name).ifEmpty { "take" }, MasterEngine.slug(take.name, take.id), "orig")

        val newRaw = "$stem (original).${raw.substringAfterLast('.')}"
        if ("$dir/$newRaw" != raw) check(Root.ok("mv ${q(raw)} ${q("$dir/$newRaw")}")) { "cannot rename $raw" }
        val renamed = HashMap<String, String>()
        for (m in MasterEngine.listMasters(dir)) {
            if (m.name !in oldStems) continue
            val to = MasterEngine.masterName(stem, m.version, m.format)
            if (to != m.fileName && Root.ok("mv ${q(m.path)} ${q("$dir/$to")}")) renamed[m.fileName] = to
        }
        val manifest = Root.read("$dir/manifest.json")
        val version = MasterEngine.readDefaultVersion(dir)
        val saved = TakeInfo.update(dir) { info ->
            importOld(info, manifest)
            if (version != null && version > 0) info.put("default", version)
            info.put("id", take.id).put("ms", take.ms).put("name", name.trim())
            info.put("recorded", time.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME))
            info.put("seconds", take.durSec).put("original", newRaw)
            if (device != null) info.put("device", device)
            TakeInfo.masters(info).forEach { m -> renamed[m.optString("file")]?.let { m.put("file", it) } }
        }
        check(saved) { "cannot write ${TakeInfo.FILE}" }
        // the old files only go once the new one is really there
        if (TakeInfo.read(dir)?.has("name") == true) {
            Root.sh("rm -f ${q("$dir/name.txt")} ${q("$dir/manifest.json")} ${q("$dir/master_default.txt")}")
        }
        // the uncompressed file of the newest master
        MasterEngine.listMasters(dir).lastOrNull()?.version?.let { newest ->
            val to = MasterEngine.workFile(dir, newest)
            Root.sh("[ -f ${q("$dir/04_master.wav")} ] && [ ! -e ${q(to)} ] && mkdir -p ${q("$dir/work")} && mv ${q("$dir/04_master.wav")} ${q(to)}")
        }

        val title = time.format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) + " " +
            clean.ifEmpty { "take " + time.format(DateTimeFormatter.ofPattern("HH.mm")) }
        val parent = dir.substringBeforeLast('/')
        var place = dir
        for (n in 1..99) {
            val target = "$parent/$title" + if (n > 1) " $n" else ""
            if (target == dir) break
            if (Root.ok("[ ! -e ${q(target)} ]")) {
                if (Root.ok("mv ${q(dir)} ${q(target)}")) place = target
                break
            }
        }
        return load(place)?.first ?: take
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
    fun old(takes: List<TakeFile>): List<TakeFile> = takes.filter { !it.tidy }

    /** Brings one old take to the current layout. Its sound, masters, name and date stay the same. */
    fun tidy(take: TakeFile, flac: Boolean): TakeFile {
        check(Root.check()) { "no root access" }
        val t = rename(take, take.name)
        return if (flac) compress(t) else t
    }

    /**
     * Turns the original from WAV into FLAC, which is smaller. The WAV is only removed when the
     * FLAC decodes to exactly the same samples, otherwise it stays a WAV.
     * Without ffmpeg nothing happens.
     */
    fun compress(take: TakeFile): TakeFile {
        val dir = take.dir
        val wav = original(dir)?.takeIf { it.endsWith(".wav") } ?: return take
        val tmp = "$dir/original.flac.part"
        val flac = wav.removeSuffix(".wav") + ".flac"
        try {
            // 24 bits when that holds everything, because more players open it; otherwise all 32
            val want = MasterEngine.audioHash(wav) ?: return take
            val same = listOf(false, true).any { MasterEngine.toFlac(wav, tmp, exact32 = it) && MasterEngine.audioHash(tmp) == want }
            if (!same) return take
            if (!Root.ok("mv ${q(tmp)} ${q(flac)}")) return take
            TakeInfo.update(dir) { it.put("original", flac.substringAfterLast('/')) }
            Root.sh("rm -f ${q(wav)}")
        } finally {
            Root.sh("rm -f ${q(tmp)}")
        }
        return load(dir)?.first ?: take
    }

    /** Moves the take to "recently deleted". False when that failed; it is then still in its place. */
    fun delete(take: TakeFile): Boolean {
        val trash = take.dir.substringBeforeLast('/') + "/$TRASH"
        val to = "$trash/${System.currentTimeMillis() / 1000}_${take.dir.substringAfterLast('/')}"
        return Root.ok("mkdir -p ${q(trash)} && [ ! -e ${q(to)} ] && mv ${q(take.dir)} ${q(to)}")
    }

    fun deleted(dir: String): List<DeletedTake> =
        Root.sh("ls -1 ${q("$dir/$TRASH")} 2>/dev/null").mapNotNull { n ->
            TRASHED.find(n)?.let { DeletedTake("$dir/$TRASH/$n", it.groupValues[2], it.groupValues[1].toLong()) }
        }.sortedByDescending { it.deletedSec }

    fun restore(dir: String, t: DeletedTake): Boolean {
        for (n in 1..99) {
            val to = "$dir/${t.folder}" + if (n > 1) " $n" else ""
            if (Root.ok("[ ! -e ${q(to)} ]")) return Root.ok("mv ${q(t.path)} ${q(to)}")
        }
        return false
    }

    /** Removes for good what was deleted more than [TRASH_DAYS] days ago. */
    fun emptyOldTrash(dir: String, nowSec: Long = System.currentTimeMillis() / 1000) {
        deleted(dir).filter { nowSec - it.deletedSec > TRASH_DAYS * 86400L }.forEach { Root.sh("rm -rf ${q(it.path)}") }
    }

    /** A copy the app itself can read, as WAV. For the waveform. */
    fun copyAsWav(from: String, to: String): Boolean =
        (if (from.endsWith(".wav")) Root.ok("cp ${q(from)} ${q(to)}") else MasterEngine.toWav(from, to)) &&
            Root.ok("chmod 0644 ${q(to)}")
}
