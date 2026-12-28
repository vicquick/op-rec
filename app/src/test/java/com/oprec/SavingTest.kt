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
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** How takes are stored. Runs the real commands in an ordinary shell instead of a root shell. */
class SavingTest {
    private val root = File.createTempFile("oprec", "").apply { delete(); mkdirs() }
    private val ms = java.time.LocalDateTime.of(2026, 12, 28, 17, 42).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()

    @BeforeTest
    fun ordinaryShell() { Root.shell = listOf("bash", "-c"); Root.setup = ""; Root.tmp = root.path.substringBeforeLast("/") }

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
    fun `the wav stays when flac would lose anything`() {
        record(mask = -1) // all 32 bits in use
        val t = TakesRepo.rename(only(), "night bus")
        val bytes = File(t.rawPath).readBytes()
        val after = TakesRepo.compress(t)
        assertEquals(listOf("night bus (original).wav", "take.json"), files(after.dir))
        assertContentEquals(bytes, File(after.rawPath).readBytes())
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
        val old = only()
        assertEquals("Night Bus", old.name)
        assertEquals(1, MasterEngine.defaultMaster(old.dir)!!.version)

        val t = TakesRepo.rename(old, "Night Bus")
        assertEquals(old.id, t.id)
        assertEquals(1, MasterEngine.defaultMaster(t.dir)!!.version)
        assertTrue("Night Bus (master 1).mp3" in files(t.dir) && "name.txt" !in files(t.dir))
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
}
