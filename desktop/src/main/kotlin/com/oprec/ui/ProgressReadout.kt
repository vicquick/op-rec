package com.oprec.ui

import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.keyframes
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Tok
import kotlin.math.roundToInt

/**
 * Instrument-panel percent readout. Each digit is a lit amber glyph sitting over
 * its own dim 7-segment "ghost" (a full '8'), exactly like a real LCD: the frame
 * never moves, and when the value ticks only the changed digit's lit layer
 * redraws — no whole-number flash. Feed it an already-animated fraction so it and
 * the bar move in lockstep.
 */
@Composable
fun PercentReadout(frac: Float, size: TextUnit = 13.sp, modifier: Modifier = Modifier) {
    val pct = (frac.coerceIn(0f, 1f) * 100).roundToInt()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        pct.toString().forEach { c -> DsegDigit(c, size) }
        Text("%", fontFamily = Dseg7, fontSize = size, fontWeight = FontWeight.W400, color = Tok.accent)
    }
}

@Composable
private fun DsegDigit(c: Char, size: TextUnit) {
    Box(contentAlignment = Alignment.Center) {
        // dim ghost — all segments, like an unlit LCD cell
        Text("8", fontFamily = Dseg7, fontSize = size, color = Tok.bg3)
        // the lit digit on top
        Text(c.toString(), fontFamily = Dseg7, fontSize = size, color = Tok.accent)
    }
}

/**
 * Thin accent progress bar. Caller supplies the (animated) fraction so it grows in
 * lockstep with [PercentReadout]; on a dim [Tok.bg3] track, filled in [Tok.accent].
 */
@Composable
fun AccentBar(frac: Float, modifier: Modifier = Modifier) {
    Canvas(modifier.fillMaxWidth().height(3.dp)) {
        drawRect(Tok.bg3, size = Size(size.width, size.height))
        val w = frac.coerceIn(0f, 1f) * size.width
        if (w > 0f) drawRect(Tok.accent, size = Size(w, size.height))
    }
}

/**
 * "working" indicator — three dots that zoom up in sequence and fade with scale, so
 * the ellipsis reads as a calm, flowing pulse (no bounce). Replaces a static "…".
 */
@Composable
fun AnalysingDots(color: Color = Tok.inkMid, dot: Dp = 4.dp, gap: Dp = 4.dp) {
    val t = rememberInfiniteTransition(label = "dots")
    Row(verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val s by t.animateFloat(
                initialValue = 0.55f, targetValue = 0.55f,
                animationSpec = infiniteRepeatable(
                    animation = keyframes {
                        durationMillis = 1050
                        0.55f at 0
                        1f at 260
                        0.55f at 560
                        0.55f at 1050
                    },
                    initialStartOffset = StartOffset(i * 190),
                ),
                label = "dot$i",
            )
            if (i > 0) Spacer(Modifier.width(gap))
            Box(
                Modifier.size(dot)
                    .scale(s)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.35f + 0.65f * ((s - 0.55f) / 0.45f))),
            )
        }
    }
}
