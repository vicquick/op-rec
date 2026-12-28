package com.oprec

import com.oprec.capture.MasterEngine
import com.oprec.capture.Root
import com.oprec.capture.TakeInfo
import com.oprec.capture.TakesRepo
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How takes are stored. Runs the real commands in an ordinary shell instead of a root shell. */
class SavingTest {
    private val root = File.createTempFile("oprec", "").apply { delete(); mkdirs() }
    private val ms = java.time.LocalDateTime.of(2026, 12, 28, 17, 42).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @BeforeTest
    fun ordinaryShell() { Root.shell = listOf("bash", "-c"); Root.setup = ""; Root.isRoot = "true"; Root.tmp = root.path.substringBeforeLast("/") }

    @AfterTest
    fun cleanUp() { root.deleteRecursively() }

    /** A fresh recording as the recorder leaves it. [mask] clears the bits a device does not use. */
    private fun record(at: Long = ms, mask: Int = 0xff.inv(), seconds: Int = 2): File {
        val dir = File(root, "take_$at").apply { mkdirs() }
        val bytes = 44100 * seconds * 8
        val b = ByteBuffer.allocate(44 + bytes).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
            .putInt(44100).putInt(44100 * 8).putShort(8).putShort(32).put("data".toByteArray()).putInt(bytes)
        val rnd = java.util.Random(1)
        repeat(bytes / 4) { b.putInt((rnd.nextGaussian() * 0.05 * Int.MAX_VALUE).toInt() and mask) }
        File(dir, "00_raw.wav").writeBytes(b.array())
        return dir
    }

    private fun only() = TakesRepo.list(root.path).single()
    private fun files(dir: String) = File(dir).list()!!.sorted()

    @Test
    fun `a named take gets a readable folder and file`() {
        record()
        val t = TakesRepo.rename(only(), "night bus", "OP-XY")
        assertEquals("2026-12-28 night bus", File(t.dir).name)
        assertEquals(listOf("night bus (original).wav", "take.json"), files(t.dir))
        assertEquals(t, only())
        assertEquals("take_$ms", t.id)
        assertEquals(ms, t.ms)
        assertEquals("OP-XY", TakeInfo.read(t.dir)!!.getString("device"))
    }

    @Test
    fun `names are kept as typed but made safe for files, and never collide`() {
        record(ms); record(ms + 1000); record(ms + 2000)
        val (a, b, c) = TakesRepo.list(root.path).sortedBy { it.ms }
        val first = TakesRepo.rename(a, "a/b: \"c\"?")
        assertEquals("a/b: \"c\"?", first.name)
        assertEquals("2026-12-28 a b c", File(first.dir).name)
        assertEquals("2026-12-28 a b c 2", File(TakesRepo.rename(b, "a/b: \"c\"?").dir).name)
        assertEquals("2026-12-28 take 17.42", File(TakesRepo.rename(c, "../..").dir).name)
        assertEquals(3, TakesRepo.list(root.path).size)
        assertEquals(setOf(root.path), TakesRepo.list(root.path).map { File(it.dir).parent }.toSet())
    }

    @Test
    fun `flac replaces the wav when it is identical`() {
        record()
        val t = TakesRepo.rename(only(), "night bus")
        val before = MasterEngine.audioHash(t.rawPath)
        val f = TakesRepo.compress(t)
        assertEquals(listOf("night bus (original).flac", "take.json"), files(f.dir))
        assertEquals(before, MasterEngine.audioHash(f.rawPath))
        assertEquals(2, f.durSec)
        assertEquals(f, only())
        assertTrue(f.sizeBytes < t.sizeBytes)
        assertEquals(f.rawPath, t.rawPath) // a screen that still holds the old take finds the file
    }

    @Test
    fun `recordings that use all 32 bits lose nothing either`() {
        record(mask = -1) // like the OP-XY
        val t = TakesRepo.rename(only(), "night bus")
        val bytes = File(t.rawPath).readBytes()
        val want = MasterEngine.audioHash(t.rawPath)
        val after = TakesRepo.compress(t)
        if (after.rawPath.endsWith(".wav")) { // ffmpeg before 6.0
            assertContentEquals(bytes, File(after.rawPath).readBytes())
        } else {
            assertEquals(listOf("night bus (original).flac", "take.json"), files(after.dir))
        }
        assertEquals(want, MasterEngine.audioHash(after.rawPath))
    }

    @Test
    fun `renaming takes the masters along and keeps every setting`() {
        record()
        var t = TakesRepo.compress(TakesRepo.rename(only(), "night bus"))
        val club = MasterEngine.Params(-9f, 3f, -1f, "mp3")
        assertEquals(1, MasterEngine.render(t.rawPath, t.dir, "night bus", club, null, keep = true, clean = false, trim = 0.5f to 1.5f))
        assertEquals(2, MasterEngine.render(t.rawPath, t.dir, "night bus", club.copy(targetLufs = -7f), null, keep = false, clean = false))
        MasterEngine.renameMaster(t.dir, MasterEngine.listMasters(t.dir).last(), "for the club")
        MasterEngine.writeDefaultVersion(t.dir, 1)

        t = TakesRepo.rename(t, "day bus")
        assertEquals(listOf("day bus (master 1).mp3", "day bus (original).flac", "for the club (master 2).mp3", "take.json", "work"), files(t.dir))
        assertTrue(File(MasterEngine.workFile(t.dir, 1)).isFile)
        assertEquals(1, MasterEngine.defaultMaster(t.dir)!!.version)
        val masters = TakeInfo.masters(TakeInfo.read(t.dir)!!)
        assertEquals(listOf("day bus (master 1).mp3", "for the club (master 2).mp3"), masters.map { it.getString("file") })
        assertEquals(listOf(-9.0, -7.0), masters.map { it.getDouble("lufs") })
        assertEquals(0.5, masters[0].getJSONArray("trim").getDouble(0))
        assertTrue(t.mastered)
    }

    @Test
    fun `takes from before 0_3 still work and move over when renamed`() {
        val dir = record()
        File(dir, "name.txt").writeText("Night Bus")
        File(dir, "night-bus_master1.mp3").writeText("x")
        File(dir, "master_default.txt").writeText("1")
        File(dir, "05_master.mp3").writeText("first")
        File(dir, "04_master.wav").writeText("work")
        File(dir, "cover.jpg").writeText("mine")
        File(dir, "manifest.json").writeText("""{"master":"night-bus_master1.mp3","version":1,"target":-9.0,"drive":3.0,"ceiling":-1.0,"format":"mp3","clean":false,"in":null}""")
        val old = only()
        assertEquals(listOf(old), TakesRepo.old(TakesRepo.list(root.path)))
        assertEquals("Night Bus", old.name)
        assertEquals(1, MasterEngine.defaultMaster(old.dir)!!.version)

        val t = TakesRepo.tidy(old, flac = true)
        assertEquals(old.id, t.id)
        assertEquals(1, MasterEngine.defaultMaster(t.dir)!!.version)
        assertEquals(
            listOf("Night Bus (master 0).mp3", "Night Bus (master 1).mp3", "Night Bus (original).flac", "cover.jpg", "take.json", "work"),
            files(t.dir),
        )
        assertEquals("work", File(MasterEngine.workFile(t.dir, 1)).readText())
        val m = TakeInfo.masters(TakeInfo.read(t.dir)!!).single()
        assertEquals("Night Bus (master 1).mp3", m.getString("file"))
        assertEquals(3.0, m.getDouble("drive"))
        assertEquals(emptyList(), TakesRepo.old(TakesRepo.list(root.path)))
    }

    @Test
    fun `a deleted take can be put back, and goes for good after 30 days`() {
        record()
        val t = TakesRepo.rename(only(), "don't stop")
        assertTrue(TakesRepo.delete(t))
        assertEquals(emptyList(), TakesRepo.list(root.path))
        val d = TakesRepo.deleted(root.path).single()
        assertEquals("2026-12-28 don't stop", d.folder)
        assertTrue(TakesRepo.restore(root.path, d))
        assertEquals(t, only())

        TakesRepo.delete(t)
        val now = System.currentTimeMillis() / 1000
        TakesRepo.emptyOldTrash(root.path, now + 29 * 86400)
        assertEquals(1, TakesRepo.deleted(root.path).size)
        TakesRepo.emptyOldTrash(root.path, now + 31 * 86400)
        assertEquals(0, TakesRepo.deleted(root.path).size)
    }

    @Test
    fun `any name works, also with characters the shell treats specially`() {
        val names = listOf("don't stop", "\$(touch pwned) `id`", "a & b; c", "ünïcode 夜", "-rf", "100% \$HOME", "it''s")
        names.forEachIndexed { i, _ -> record(ms + i * 1000L, seconds = 1) }
        TakesRepo.list(root.path).sortedBy { it.ms }.zip(names).forEach { (t, n) ->
            val k = TakesRepo.compress(TakesRepo.rename(t, n))
            assertEquals(n, k.name)
            assertTrue(k.rawPath.endsWith(".flac"), k.rawPath)
            assertEquals(1, MasterEngine.render(k.rawPath, k.dir, TakesRepo.safeName(n), MasterEngine.Params(-9f, 3f, -1f, "mp3"), null, false, false))
            assertTrue(MasterEngine.measure(k.rawPath) != null)
        }
        assertEquals(names.toSet(), TakesRepo.list(root.path).map { it.name }.toSet())
        assertTrue(TakesRepo.list(root.path).all { it.mastered && it.durSec == 1 })
        assertFalse(File("pwned").exists())
    }

    @Test
    fun `without root nothing is changed, and it works again once root is allowed`() {
        record()
        val old = only()
        record(ms + 1000)
        val t = TakesRepo.rename(TakesRepo.list(root.path).maxBy { it.ms }, "night bus")
        TakesRepo.delete(t)
        val gone = TakesRepo.deleted(root.path).single()
        fun all() = root.walkTopDown().filter { it.isFile }.associate { it.path to it.readBytes().contentHashCode() }
        val before = all()

        // denied: su ends with an error; missing: there is no su at all; not root: it runs as someone else
        for (shell in listOf(listOf("false"), listOf("/no/such/su", "-c"), listOf("bash", "-c"))) {
            Root.shell = shell
            Root.isRoot = "[ \"\$(id -u)\" = nobody ]"
            assertFalse(Root.check())
            assertFailsWith<IllegalStateException> { TakesRepo.tidy(old, flac = true) }
            if (shell.first() == "bash") continue
            assertEquals(emptyList(), TakesRepo.list(root.path))
            assertEquals(old, TakesRepo.rename(old, "other"))
            assertEquals(old, TakesRepo.compress(old))
            assertFalse(TakesRepo.delete(old))
            assertFalse(TakesRepo.restore(root.path, gone))
            assertFalse(TakeInfo.update(old.dir) { it.put("name", "x") })
            TakesRepo.emptyOldTrash(root.path, ms / 1000 + 999 * 86400L)
        }
        assertEquals(before, all())

        ordinaryShell()
        assertTrue(Root.check())
        assertEquals("2026-12-28 take 17.42", File(TakesRepo.tidy(old, flac = true).dir).name)
    }

    @Test
    fun `a take_json that cannot be read is not replaced`() {
        record()
        val t = TakesRepo.rename(only(), "night bus")
        val f = File(t.dir, "take.json")
        val before = f.readText()
        // root fails for the first command only, as su sometimes does
        val flag = File(root, "failed-once")
        Root.setup = "if [ ! -e '${flag.path}' ]; then touch '${flag.path}'; exit 1; fi; "
        assertFalse(TakeInfo.update(t.dir) { it.put("default", 2) })
        assertEquals(before, f.readText())
        assertTrue(TakeInfo.update(t.dir) { it.put("default", 2) })
        assertEquals("night bus", TakeInfo.read(t.dir)!!.getString("name"))
    }
}
