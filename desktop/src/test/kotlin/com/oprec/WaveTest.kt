package com.oprec

import com.oprec.capture.TakesRepo
import com.oprec.capture.WaveDb
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WaveTest {
    /** Quiet first half, loud second half: 32-bit, stereo, 44.1 kHz. */
    private fun wav(): ByteArray {
        val frames = 44100
        val b = ByteBuffer.allocate(44 + frames * 8).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + frames * 8).put("WAVEfmt ".toByteArray()).putInt(16)
            .putShort(1).putShort(2).putInt(44100).putInt(44100 * 8).putShort(8).putShort(32)
            .put("data".toByteArray()).putInt(frames * 8)
        repeat(frames) { i ->
            val v = ((if (i < frames / 2) 0.1 else 0.8) * Int.MAX_VALUE).toInt()
            b.putInt(v).putInt(v)
        }
        return b.array()
    }

    @Test
    fun `waveform bars keep the peaks and fill the height`() {
        assertContentEquals(floatArrayOf(0.5f, 1f), com.oprec.ui.waveBars(floatArrayOf(0.1f, 0.2f, 0.4f, 0.1f), 2))
        assertContentEquals(floatArrayOf(0f, 0f), com.oprec.ui.waveBars(floatArrayOf(0f, 0f), 90))
    }

    @Test
    fun `a take has its real waveform before it is ever played`() {
        val root = File.createTempFile("oprec", "").apply { delete(); mkdirs() }
        try {
            val raw = File(root, "take_1700000000001/00_raw.wav").apply { parentFile.mkdirs(); writeBytes(wav()) }
            val take = TakesRepo.list(root.path).single()
            val db = WaveDb()
            val env = assertNotNull(db.rawEnvelope(take.id, take.sizeBytes, raw))
            assertTrue(env[10] in 0.05f..0.15f && env[150] in 0.75f..0.85f)
            assertContentEquals(env, db.get(WaveDb.rawKey(take.id, take.sizeBytes)))
            assertNull(db.rawEnvelope("missing", 1, File(root, "missing.wav")))
        } finally {
            root.deleteRecursively()
        }
    }
}
