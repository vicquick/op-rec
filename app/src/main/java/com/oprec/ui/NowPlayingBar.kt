package com.oprec.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlin.math.roundToInt

@Composable
fun NowPlayingBar(pc: PlaybackController, onExpand: () -> Unit = {}) {
    val take = pc.current ?: return
    Column(
        Modifier.fillMaxWidth().background(Tok.bg1)
            .border(width = 1.dp, color = Tok.line, shape = RoundedCornerShape(0.dp))
            .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(32.dp).clip(CircleShape).background(Tok.accent)
                    .clip(CircleShape).padding(0.dp)
                    .pointerInput(Unit) { detectTapGestures { if (pc.playing) pc.pause() else pc.resume() } },
                contentAlignment = Alignment.Center,
            ) {
                if (pc.playing) {
                    Row {
                        Box(Modifier.size(width = 3.dp, height = 11.dp).background(Tok.bg0))
                        Spacer(Modifier.width(3.dp))
                        Box(Modifier.size(width = 3.dp, height = 11.dp).background(Tok.bg0))
                    }
                } else {
                    Canvas(Modifier.size(11.dp)) {
                        val p = androidx.compose.ui.graphics.Path().apply {
                            moveTo(size.width * 0.15f, 0f); lineTo(size.width, size.height / 2f)
                            lineTo(size.width * 0.15f, size.height); close()
                        }
                        drawPath(p, Tok.bg0)
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            // tap this region (not the play disc or the wave) to expand the full player
            Row(
                Modifier.weight(1f).clickable(onClick = onExpand),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        take.name.ifBlank { "untitled" }, color = Tok.inkHi,
                        fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 14.sp,
                    )
                    MicroLabel(pc.variantLabel, color = if (pc.variant == "master") Tok.accent else Tok.inkLow, size = 9.sp, tracking = 0.14f)
                }
                Text(
                    "${fmt(pc.positionMs)} / ${fmt(pc.durationMs)}",
                    fontFamily = Dseg7, fontSize = 12.sp, color = Tok.inkMid,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        ScrubWave(pc)
    }
}

@Composable
private fun ScrubWave(pc: PlaybackController) {
    val env = pc.envelope
    val progress = if (pc.durationMs > 0) pc.positionMs.toFloat() / pc.durationMs else 0f
    Canvas(
        Modifier.fillMaxWidth().height(34.dp)
            .pointerInput(Unit) {
                detectTapGestures { o -> pc.seekFraction(o.x / size.width) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ -> pc.seekFraction(change.position.x / size.width) }
            },
    ) {
        if (env.isEmpty()) return@Canvas
        val n = env.size
        val gap = 2f
        val w = (size.width - gap * (n - 1)) / n
        val cursorX = progress.coerceIn(0f, 1f) * size.width
        for (i in 0 until n) {
            val h = (env[i].coerceAtLeast(0.03f)) * size.height
            val x = i * (w + gap)
            val played = x + w / 2f <= cursorX
            drawRect(
                color = if (played) Tok.accent else Tok.inkLow,
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(w, h),
            )
        }
        // cursor
        drawRect(Tok.inkHi, topLeft = Offset(cursorX - 1f, 0f), size = Size(2f, size.height))
    }
}

private fun fmt(ms: Int): String {
    val s = (ms / 1000.0).roundToInt()
    return "%d:%02d".format(s / 60, s % 60)
}
