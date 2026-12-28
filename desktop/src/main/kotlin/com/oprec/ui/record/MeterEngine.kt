package com.oprec.ui.record

import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** Meter floor: the ladder + peak-hold span METER_FLOOR dB → 0 dBFS. */
private const val METER_FLOOR = 48f

/** Linear peak (0..1) → dB-normalised meter position (0 at the floor, 1 at 0 dBFS). */
private fun dbNorm(lin: Float): Float {
    if (lin <= 0.0004f) return 0f
    val db = 20f * log10(lin)
    return ((db + METER_FLOOR) / METER_FLOOR).coerceIn(0f, 1f)
}

/** Signal intensity profiles — mirror the prototype's intensity(). */
enum class Intensity(
    val center: Float, val swing: Float, val tp: Float,
    val trLo: Float, val trHi: Float, val maxv: Float,
) {
    Calm(0.56f, 0.15f, 0.005f, 0.06f, 0.30f, 0.94f),
    Typical(0.73f, 0.18f, 0.012f, 0.10f, 0.42f, 1.14f),
    Hot(0.86f, 0.12f, 0.022f, 0.12f, 0.50f, 1.20f),
}

private class Chan {
    var p1 = Random.nextFloat() * 6.28f
    var p2 = Random.nextFloat() * 6.28f
    var p3 = Random.nextFloat() * 6.28f
    var level = 0f       // linear peak (ballistics + dB readout)
    var disp = 0f        // dB-normalised display 0..1 (drives the ladder)
    var peakIdx = -1f
    var holdT = 0f
    var tr = 0f
}

/**
 * Drives the level meter. For slice 1 it synthesises a believable signal so the
 * UI is alive on a real device; the same surface (level L/R, peakIdx, clip, dB)
 * will later be fed by real PCM RMS/peak from the tinycap capture stream.
 */
class MeterEngine {
    val seg = 40

    private val l = Chan()
    private val r = Chan()

    var levelL = 0f; private set
    var levelR = 0f; private set
    var peakL = -1f; private set
    var peakR = -1f; private set
    var clipped = false; private set
    var dbHold = -60f; private set

    private var dbHoldT = 0f

    /** When true, levels come from real PCM (feed()) instead of the synthetic signal. */
    @Volatile var external = false
    @Volatile private var exL = 0f
    @Volatile private var exR = 0f

    /** Push real per-channel peak (0..1) from the capture backend. */
    fun feed(l: Float, r: Float) { exL = l; exR = r }

    fun clearClip() { clipped = false }

    /** Apply a 0..1 sample to a channel through the ballistics + peak-hold + clip. */
    private fun apply(c: Chan, dt: Float, sample: Float) {
        if (sample >= 1.0f && !clipped) clipped = true
        val target = min(1f, sample)
        if (target > c.level) c.level = target else c.level += (target - c.level) * min(1f, dt / 0.3f)
        c.disp = dbNorm(c.level)
        val lit = round(c.disp * seg) - 1
        if (lit > c.peakIdx) { c.peakIdx = lit; c.holdT = 1.2f }
        else { c.holdT -= dt; if (c.holdT <= 0) c.peakIdx = max(lit, c.peakIdx - dt * 22f) }
    }

    private fun signal(c: Chan, t: Float, cfg: Intensity): Float {
        val n = cfg.center + cfg.swing *
            (0.55f * sin(t * 1.7f + c.p1) + 0.30f * sin(t * 0.9f + c.p2) + 0.15f * sin(t * 3.3f + c.p3))
        if (Random.nextFloat() < cfg.tp) c.tr = cfg.trLo + Random.nextFloat() * (cfg.trHi - cfg.trLo)
        c.tr *= 0.84f
        return max(0f, min(cfg.maxv, n + c.tr))
    }

    private fun stepChan(c: Chan, dt: Float, t: Float, cfg: Intensity, live: Boolean) {
        val sample = if (live) signal(c, t, cfg) else 0f
        val target = if (live) min(1f, sample) else 0f
        if (live && sample >= 1.0f && !clipped) clipped = true
        if (target > c.level) c.level = target else c.level += (target - c.level) * min(1f, dt / 0.3f)
        c.disp = dbNorm(c.level)
        val lit = round(c.disp * seg) - 1
        if (lit > c.peakIdx) { c.peakIdx = lit; c.holdT = 1.2f }
        else { c.holdT -= dt; if (c.holdT <= 0) c.peakIdx = max(lit, c.peakIdx - dt * 22f) }
    }

    /** Force a smooth intro fill 0..1 (e in 0..1). */
    fun intro(e: Float) {
        l.level = e; r.level = e
        l.disp = e; r.disp = e
        l.peakIdx = round(e * seg) - 1; r.peakIdx = round(e * seg) - 1
        publish()
    }

    fun step(dt: Float, t: Float, cfg: Intensity, live: Boolean) {
        if (external) {
            apply(l, dt, exL)
            apply(r, dt, exR)
        } else {
            stepChan(l, dt, t, cfg, live)
            stepChan(r, dt, t, cfg, live)
        }
        // real dBFS peak readout with hold + decay
        val lv = max(l.level, r.level)
        var db = if (lv <= 0.0006f) -60f else 20f * log10(lv)
        db = max(-60f, min(0f, db))
        if (db > dbHold) { dbHold = db; dbHoldT = 1.2f }
        else { dbHoldT -= dt; if (dbHoldT <= 0) dbHold += (db - dbHold) * min(1f, dt * 2.2f) }
        publish()
    }

    /** Everything the meters show, packed into one number: equal means nothing to redraw. */
    fun picture(): Long {
        var h = (dbHold * 10).roundToInt().toLong()
        for (v in floatArrayOf(levelL * seg, levelR * seg, peakL, peakR)) h = h * 128 + v.roundToInt() + 1
        return h
    }

    private fun publish() {
        // ladder is dB-scaled: publish the dB-normalised display, not the linear level
        levelL = l.disp; levelR = r.disp
        peakL = l.peakIdx; peakR = r.peakIdx
    }
}

/** introUntil easing helper. */
fun introEase(p: Float): Float = 1f - (1f - p).pow(4)
