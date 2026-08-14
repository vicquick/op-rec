package com.oprec.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Tok
import kotlin.math.max

/** One slot above the bottom nav: recording status (priority) → playing scrub bar → hidden. */
@Composable
fun StatusStrip(cap: CaptureController, pc: PlaybackController, onExpandPlayer: () -> Unit = {}) {
    when {
        cap.recording -> RecordingStrip(cap)
        pc.current != null -> NowPlayingBar(pc, onExpandPlayer)
        else -> Unit
    }
}

@Composable
private fun RecordingStrip(cap: CaptureController) {
    val frame = cap.tick // live
    val engine = cap.engine
    val level = max(engine.levelL, engine.levelR) + 0f * frame
    val infinite = rememberInfiniteTransition(label = "rec")
    val dotAlpha by infinite.animateFloat(1f, 0.25f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "dot")

    Row(
        Modifier.fillMaxWidth().background(Tok.bg1).border(1.dp, Tok.line, RoundedCornerShape(0.dp))
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(9.dp).alpha(dotAlpha).clip(CircleShape).background(Tok.clip))
        Spacer(Modifier.width(9.dp))
        MicroLabel("rec", color = Tok.clip, tracking = 0.18f)
        Spacer(Modifier.width(12.dp))
        Text(fmtTime(cap.elapsedSec), fontFamily = Dseg7, fontSize = 15.sp, color = Tok.inkHi)
        Spacer(Modifier.width(14.dp))
        CompactMeter(level, Modifier.weight(1f).height(8.dp))
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(Tok.bg2).border(1.dp, Tok.line, CircleShape)
                .clickable { cap.stopRecord() },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(11.dp).clip(RoundedCornerShape(2.dp)).background(Tok.clip))
        }
    }
}

@Composable
private fun CompactMeter(level: Float, modifier: Modifier) {
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2f)
        drawRoundRect(Tok.bg3, size = Size(size.width, size.height), cornerRadius = r)
        val w = level.coerceIn(0f, 1f) * size.width
        val color: Color = when {
            level >= 0.9f -> Tok.clip
            level >= 0.7f -> Tok.warn
            else -> Tok.ok
        }
        if (w > 0f) drawRoundRect(color, topLeft = Offset(0f, 0f), size = Size(w, size.height), cornerRadius = r)
    }
}
