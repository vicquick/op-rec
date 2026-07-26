package com.oprec.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlin.math.roundToInt

/**
 * Full-screen "now playing" faceplate. Expanded from the bottom now-playing bar.
 * Sanctioned symmetry (§3): a player *is* a faceplate. Transport centred, freq
 * progress ladder below it, DSEG readouts, one amber accent on the play action.
 * The skip discs step through the whole take queue (wrapping at both ends); each
 * take plays its default track — newest rendered master, else raw.
 */
@Composable
fun PlayerScreen(pc: PlaybackController, onCollapse: () -> Unit) {
    val take = pc.current ?: return
    Column(
        Modifier.fillMaxSize().background(Tok.bg0).padding(horizontal = 20.dp),
    ) {
        // top rail — collapse (arrow down) top-right
        Row(Modifier.fillMaxWidth().padding(top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            MicroLabel("now playing", color = Tok.inkLow, size = 10.sp, tracking = 0.18f, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(32.dp).clip(RoundedCornerShape(6.dp)).background(Tok.bg2)
                    .border(1.dp, Tok.line, RoundedCornerShape(6.dp)).clickable(onClick = onCollapse),
                contentAlignment = Alignment.Center,
            ) { Chevron(down = true, color = Tok.inkMid) }
        }

        Spacer(Modifier.weight(1f))

        // title + source
        Text(
            take.name.ifBlank { "untitled" }, color = Tok.inkHi, fontFamily = Grotesk,
            fontWeight = FontWeight.W600, fontSize = 22.sp, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        MicroLabel(
            pc.variantLabel, color = if (pc.variant == "master") Tok.accent else Tok.inkMid,
            size = 11.sp, tracking = 0.2f, align = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(44.dp))

        // transport — centred
        Row(
            Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SkipButton(forward = false) { pc.skipTake(-1) }
            Spacer(Modifier.size(28.dp))
            PlayPauseButton(pc.playing) { if (pc.playing) pc.pause() else pc.resume() }
            Spacer(Modifier.size(28.dp))
            SkipButton(forward = true) { pc.skipTake(1) }
        }

        Spacer(Modifier.height(34.dp))

        // freq progress ladder
        FreqBar(pc)
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmt(pc.positionMs), fontFamily = Dseg7, fontSize = 14.sp, color = Tok.inkHi)
            Text(fmt(pc.durationMs), fontFamily = Dseg7, fontSize = 14.sp, color = Tok.inkLow)
        }

        Spacer(Modifier.weight(1.25f))
    }
}

@Composable
private fun PlayPauseButton(playing: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(76.dp).clip(CircleShape).background(Tok.accent).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (playing) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(width = 5.dp, height = 22.dp).background(Tok.bg0))
                Box(Modifier.size(width = 5.dp, height = 22.dp).background(Tok.bg0))
            }
        } else {
            Canvas(Modifier.size(24.dp)) {
                val p = Path().apply {
                    moveTo(size.width * 0.16f, 0f); lineTo(size.width, size.height / 2f)
                    lineTo(size.width * 0.16f, size.height); close()
                }
                drawPath(p, Tok.bg0)
            }
        }
    }
}

/** 52dp secondary transport disc with a double-chevron; prev/next silk-screen label. */
@Composable
private fun SkipButton(forward: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(52.dp).clip(CircleShape).background(Tok.bg2)
            .border(1.dp, Tok.line, CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(width = 20.dp, height = 12.dp)) {
                val sw = 1.5.dp.toPx()
                val midY = size.height / 2f
                val cw = size.width * 0.42f
                fun chevron(cx: Float) {
                    val dir = if (forward) 1f else -1f
                    val back = cx - dir * cw / 2f
                    val tip = cx + dir * cw / 2f
                    drawLine(Tok.inkMid, Offset(back, 0f), Offset(tip, midY), sw, StrokeCap.Square)
                    drawLine(Tok.inkMid, Offset(tip, midY), Offset(back, size.height), sw, StrokeCap.Square)
                }
                chevron(size.width * 0.34f)
                chevron(size.width * 0.66f)
            }
            Spacer(Modifier.height(3.dp))
            MicroLabel(if (forward) "next" else "prev", color = Tok.inkLow, size = 8.sp, tracking = 0.1f)
        }
    }
}

/** Collapse glyph — a down chevron, 1.5dp geometric stroke, square caps. */
@Composable
private fun Chevron(down: Boolean, color: androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.size(width = 15.dp, height = 9.dp)) {
        val sw = 1.5.dp.toPx()
        if (down) {
            drawLine(color, Offset(0f, 0f), Offset(size.width / 2f, size.height), sw, StrokeCap.Square)
            drawLine(color, Offset(size.width / 2f, size.height), Offset(size.width, 0f), sw, StrokeCap.Square)
        }
    }
}

/** The progress ladder — envelope bars, played amber, unplayed ink-low, tap/drag to scrub. */
@Composable
private fun FreqBar(pc: PlaybackController) {
    val env = pc.envelope
    val progress = if (pc.durationMs > 0) pc.positionMs.toFloat() / pc.durationMs else 0f
    Canvas(
        Modifier.fillMaxWidth().height(72.dp)
            .pointerInput(Unit) { detectTapGestures { o -> pc.seekFraction(o.x / size.width) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> pc.seekFraction(c.position.x / size.width) } },
    ) {
        if (env.isEmpty()) {
            drawRect(Tok.bg2, topLeft = Offset(0f, size.height / 2f - 1f), size = Size(size.width, 2f))
            return@Canvas
        }
        val n = env.size
        val gap = 3f
        val w = (size.width - gap * (n - 1)) / n
        val cursorX = progress.coerceIn(0f, 1f) * size.width
        for (i in 0 until n) {
            val h = env[i].coerceAtLeast(0.03f) * size.height
            val x = i * (w + gap)
            val played = x + w / 2f <= cursorX
            drawRect(
                color = if (played) Tok.accent else Tok.inkLow,
                topLeft = Offset(x, (size.height - h) / 2f),
                size = Size(w, h),
            )
        }
        drawRect(Tok.inkHi, topLeft = Offset(cursorX - 1f, 0f), size = Size(2f, size.height))
    }
}

private fun fmt(ms: Int): String {
    val s = (ms / 1000.0).roundToInt()
    return "%d:%02d".format(s / 60, s % 60)
}
