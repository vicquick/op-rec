package com.oprec

import com.oprec.capture.AlsaCaptureBackend
import com.oprec.capture.WaveDb
import com.oprec.ui.AppSettings
import com.oprec.ui.CaptureController
import com.oprec.ui.SetStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import java.io.File
import java.io.RandomAccessFile
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Runs the real capture code against a stand-in for `arecord`: card 0 is silent, card 1 (the
 * OP-XY) is loud. Files in [dir] decide what is plugged in.
 */
class CaptureTest {
    private val dir = File.createTempFile("oprec", "").apply { delete(); mkdirs() }
    private val laptop = File(dir, "card0")
    private val opxy = File(dir, "card1")
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val arecord = File(dir, "arecord").apply {
        writeText(
            """
            #!/bin/bash
            cd '${dir.path}'
            if [ "${'$'}1" = -l ]; then
              [ -e card0 ] && echo 'card 0: PCH [HDA Intel PCH], device 0: ALC [ALC Analog]'
              [ -e card2 ] && echo 'card 2: SP404MKII [SP-404MKII], device 0: USB Audio [USB Audio]'
              [ -e card1 ] && echo 'card 1: OPXY [OP-XY], device 0: USB Audio [USB Audio]'
              exit 0
            fi
            card=card0; byte='\000'
            case "${'$'}*" in *plughw:1,*) card=card1; byte='\100';; esac
            while [ -e ${'$'}card ]; do head -c 8192 /dev/zero | tr '\000' "${'$'}byte"; sleep 0.02; done
            """.trimIndent(),
        )
        setExecutable(true)
    }

    private val cap by lazy { CaptureController(scope, AppSettings(), WaveDb(), SetStore(), AlsaCaptureBackend(arecord.path)) }

    /** The level the bars show, after letting them move for a moment. */
    private fun level(): Float {
        repeat(40) { cap.engine.step(0.05f, 0f, com.oprec.ui.record.Intensity.Calm, true) }
        return cap.engine.levelL
    }

    private fun waitFor(what: String, seconds: Int = 8, check: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!check()) {
            assertTrue(System.currentTimeMillis() < end, "timed out: $what")
            Thread.sleep(50)
        }
    }

    @AfterTest
    fun cleanUp() {
        scope.cancel()
        cap.close()
        dir.deleteRecursively()
    }

    @Test
    fun `plugging in the OP-XY moves the bars to it`() {
        laptop.createNewFile()
        waitFor("laptop input") { cap.device?.card == 0 }
        assertEquals(0f, level())

        opxy.createNewFile()
        waitFor("OP-XY selected") { cap.device?.card == 1 }
        waitFor("bars follow the OP-XY") { level() > 0.5f }

        opxy.delete()
        waitFor("bars drop after unplugging") { cap.device?.card == 0 && level() == 0f }
    }

    @Test
    fun `a device with a set is chosen before the microphone, and the OP-XY before both`() {
        laptop.createNewFile()
        waitFor("laptop input") { cap.device?.card == 0 }
        val sp404 = File(dir, "card2").apply { createNewFile() }
        waitFor("SP-404 selected with its set") { cap.device?.card == 2 && cap.activeSet?.id == "sp404" }
        opxy.createNewFile()
        waitFor("OP-XY selected with its set") { cap.device?.card == 1 && cap.activeSet?.id == "op-xy" }
        opxy.delete(); sp404.delete()
        waitFor("back to the laptop") { cap.device?.card == 0 }
    }

    @Test
    fun `unplugging while recording keeps a valid take`() {
        opxy.createNewFile()
        waitFor("OP-XY selected") { cap.device?.card == 1 }
        cap.startRecord()
        val end = System.currentTimeMillis() + 1500
        while (System.currentTimeMillis() < end) { cap.step(0.05f, 0f, 1, 0); Thread.sleep(50) }

        opxy.delete()
        waitFor("recording ends") { !cap.recording && cap.pendingName != null }
        val wav = File(AppSettings().path, "${cap.pendingName}/00_raw.wav")
        waitFor("header is finished") { wav.length() > 44 && dataSize(wav) == wav.length() - 44 }
    }

    private fun dataSize(f: File): Long = RandomAccessFile(f, "r").use {
        it.seek(40)
        Integer.reverseBytes(it.readInt()).toLong()
    }
}
