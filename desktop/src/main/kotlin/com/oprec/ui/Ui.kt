package com.oprec.ui

import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.cos
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlin.math.abs
import kotlin.math.floor

/** The TE signature micro-label: uppercase, tracked, small. */
@Composable
fun MicroLabel(
    text: String,
    color: Color = Tok.inkMid,
    size: TextUnit = 11.sp,
    tracking: Float = 0.14f,
    weight: FontWeight = FontWeight.W600,
    align: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    softWrap: Boolean = true,
    modifier: Modifier = Modifier,
) {
    Text(
        text = text.uppercase(),
        color = color,
        fontFamily = Grotesk,
        fontWeight = weight,
        fontSize = size,
        letterSpacing = tracking.em,
        textAlign = align,
        maxLines = maxLines,
        softWrap = softWrap,
        modifier = modifier,
    )
}

fun fmtTime(sec: Float): String {
    val m = floor(sec / 60f).toInt()
    val s = floor(sec % 60f).toInt()
    return "%02d:%02d".format(m, s)
}

/** DSEG uses ASCII '-' for minus. */
/**
 * The waveform as [n] bars for drawing, so each is wide enough to see. The loudest bar fills the
 * height, because raw takes are often quiet; the numbers tell the real level.
 */
fun waveBars(env: FloatArray, n: Int): FloatArray {
    val count = n.coerceIn(1, env.size)
    val bars = FloatArray(count) { i -> (i * env.size / count until (i + 1) * env.size / count).maxOf { env[it] } }
    val top = bars.max()
    return if (top > 0f) FloatArray(count) { bars[it] / top } else bars
}

/** Slow blink from 1 down to [low] and back while [active]; 10 steps a second, and none at rest. */
@Composable
fun blink(active: Boolean, low: Float, periodMs: Int): State<Float> = produceState(1f, active) {
    value = 1f
    val start = System.nanoTime()
    while (active) {
        delay(100)
        val phase = (System.nanoTime() - start) / 1e6 / periodMs * PI
        value = (low + (1f - low) * (0.5 + 0.5 * cos(phase))).toFloat()
    }
}

fun fmtDb(v: Float, connected: Boolean): String {
    if (!connected) return "--.-"
    if (v <= -48f) return "-48.0"
    return if (v >= 0f) "-0.0" else "%.1f".format(v)
}

/** Grotesk figure-minus (U+2212) for body text. */
fun uNum(v: Float): String = (if (v < 0) "−" else "") + "%.1f".format(abs(v))
