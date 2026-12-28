package com.oprec.ui.record

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.oprec.ui.theme.Tok
import kotlin.math.roundToInt

private const val SEG = 40

private fun zoneBase(i: Int): Color = when {
    i >= 36 -> Tok.clip
    i >= 28 -> Tok.warn
    else -> Tok.ok
}

private fun zoneBright(i: Int): Color = when {
    i >= 36 -> Tok.clipB
    i >= 28 -> Tok.warnB
    else -> Tok.okB
}

/**
 * One channel of the hero meter: SEG discrete LED segments, zone-coloured by
 * level reached, with a bright peak-hold segment. Spec: DESIGN-SYSTEM.md §4.
 */
@Composable
fun MeterLadder(
    level: () -> Float,
    peak: () -> Int,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.fillMaxWidth().height(22.dp)) {
        val gapPx = 3.dp.toPx()
        val radius = CornerRadius(1.dp.toPx())
        val segW = (size.width - gapPx * (SEG - 1)) / SEG
        // read here, so a new level repaints this meter and nothing else
        val peakIdx = peak()
        val lit = (level() * SEG).roundToInt()
        for (i in 0 until SEG) {
            val x = i * (segW + gapPx)
            val c = if (i < lit) zoneBase(i) else Tok.off
            drawRoundRect(
                color = c,
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = radius,
            )
        }
        if (peakIdx in 0 until SEG) {
            val x = peakIdx * (segW + gapPx)
            drawRoundRect(
                color = zoneBright(peakIdx),
                topLeft = Offset(x, 0f),
                size = Size(segW, size.height),
                cornerRadius = radius,
            )
        }
    }
}
