package com.oprec

import com.oprec.capture.MasterEngine
import com.oprec.capture.TakesRepo
import com.oprec.capture.WavUtil
import java.io.File
import kotlin.math.abs
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Uses the real ffmpeg, as the app does. */
class MasterTest {
    private val root = File.createTempFile("oprec", "").apply { delete(); mkdirs() }
    private val take = File(root, "take_1700000000000").apply { mkdirs() }
    private val raw = File(take, "00_raw.wav")

    @AfterTest
    fun cleanUp() { root.deleteRecursively() }

    private fun quietTake() {
        val rnd = java.util.Random(1)
        val samples = java.nio.ByteBuffer.allocate(44100 * 8 * 8).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        repeat(44100 * 8 * 2) { samples.putInt((rnd.nextGaussian() * 0.01 * Int.MAX_VALUE).toInt()) }
        raw.writeBytes(wavHeader(samples.capacity()) + samples.array())
    }

    /** The plain 44-byte header the app writes: 32-bit, stereo, 44.1 kHz. */
    private fun wavHeader(bytes: Int): ByteArray =
        java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(bytes + 36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(2).putInt(44100).putInt(44100 * 8).putShort(8).putShort(32)
            .put("data".toByteArray()).putInt(bytes).array()

    /** Loudness of a finished master, read back through ffmpeg. */
    private fun loudness(file: File): Float {
        val wav = File(root, file.name + ".wav")
        assertEquals(0, ProcessBuilder("ffmpeg", "-v", "error", "-y", "-i", file.path, wav.path).inheritIO().start().waitFor())
        return assertNotNull(MasterEngine.measure(wav.path)).i
    }

    @Test
    fun `a quiet take is mastered to the chosen loudness and the original is kept`() {
        quietTake()
        val before = raw.readBytes()
        val a = assertNotNull(MasterEngine.measure(raw.path))
        assertTrue(a.i < -25f, "the test take should be quiet, is ${a.i} LUFS")

        val club = MasterEngine.Params(-9f, 3f, -1f, "mp3")
        assertEquals(1, MasterEngine.render(raw.path, take.path, "night bus", club, a, keep = false, clean = false))
        assertEquals(2, MasterEngine.render(raw.path, take.path, "night bus", club.copy(targetLufs = -16f, drive = 0f, format = "flac"), a, keep = false, clean = false))

        val names = MasterEngine.listMasters(take.path).map { it.fileName }
        assertEquals(listOf("night bus (master 1).mp3", "night bus (master 2).flac"), names)
        val loud = loudness(File(take, names[0]))
        val mellow = loudness(File(take, names[1]))
        assertTrue(abs(loud + 9f) < 2f, "club should be near -9 LUFS, is ${loud}")
        assertTrue(abs(mellow + 16f) < 2f, "mellow should be near -16 LUFS, is ${mellow}")
        assertContentEquals(before, raw.readBytes())
    }

    @Test
    fun `takes are listed with name, length and master`() {
        quietTake()
        TakesRepo.rename(TakesRepo.list(root.path).single(), "night bus")
        val t = TakesRepo.list(root.path).single()
        assertEquals("night bus", t.name)
        assertEquals(8, t.durSec)
        assertEquals(false, t.mastered)
    }

    @Test
    fun `an unfinished wav header is repaired and other files are left alone`() {
        quietTake()
        val good = raw.readBytes()
        val broken = good.copyOf().also { for (i in 40..43) it[i] = 0 }
        raw.writeBytes(broken)
        WavUtil.fixHeader(raw)
        assertContentEquals(good.copyOfRange(40, 44), raw.readBytes().copyOfRange(40, 44))

        val mp3 = File(take, "x.mp3").apply { writeBytes(ByteArray(200) { 7 }) }
        WavUtil.fixHeader(mp3)
        assertContentEquals(ByteArray(200) { 7 }, mp3.readBytes())
    }

    @Test
    fun `file names are safe`() {
        assertEquals("night-bus-2", MasterEngine.slug("Night Bus / 2!", "x"))
        assertEquals("take-1", MasterEngine.slug("", "take_1"))
    }
}
