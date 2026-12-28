package com.oprec.ui.record

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.oprec.ui.CaptureController
import com.oprec.ui.AppSettings
import com.oprec.ui.MicroLabel
import com.oprec.ui.NoRootNotice
import com.oprec.ui.RootAccess
import com.oprec.ui.fmtDb
import com.oprec.ui.fmtTime
import com.oprec.ui.theme.Dseg14
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Tok
import kotlin.math.roundToInt

@Composable
fun RecordScreen(cap: CaptureController, settings: AppSettings, root: RootAccess, onRetryRoot: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val frame = cap.tick // subscribe → 60fps recompose of the meter
    val engine = cap.engine

    Column(
        modifier = modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                val d = cap.device
                // the active set names the device (may carry '\n' for a 2-line name); the
                // vendor-stripped device name is the fallback when no set matches
                val name = cap.activeSet?.name ?: d?.name
                val label = if (d != null) "$name · S${d.bits} · ${rateLabel(d.rate)}" else if (root.missing) "no root access" else "no device"
                DeviceChip(cap.connected, label) { cap.rescan() }
            }
            MonitorButton(
                on = cap.monitor,
                modifier = Modifier.align(Alignment.CenterEnd),
                onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    cap.toggleMonitor()
                },
            )
        }

        if (root.missing) NoRootNotice(root.checking, onRetryRoot) else Column {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MicroLabel("input", tracking = 0.16f)
            }
            ChannelRow("L", engine.levelL, engine.peakL.roundToInt())
            Spacer(Modifier.height(8.dp))
            ChannelRow("R", engine.levelR, engine.peakR.roundToInt())
            Spacer(Modifier.height(26.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MicroLabel("peak · dbfs", color = Tok.inkLow, tracking = 0.18f)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(fmtDb(engine.dbHold + 0f * frame, cap.connected), fontFamily = Dseg14, fontSize = 44.sp, color = Tok.inkHi)
                    Spacer(Modifier.width(9.dp))
                    Text("dB", fontWeight = FontWeight.W600, fontSize = 12.sp, letterSpacing = 0.12.em, color = Tok.inkMid, modifier = Modifier.padding(bottom = 5.dp))
                }
            }
        }

        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(46.dp), contentAlignment = Alignment.BottomCenter) {
                if (cap.recording) {
                    val mb = cap.elapsedSec.toLong() * settings.rate * 2L * settings.bits / 8L / 1000L / 1000L
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(fmtTime(cap.elapsedSec), fontFamily = Dseg7, fontSize = 24.sp, color = Tok.inkHi)
                        Spacer(Modifier.height(5.dp))
                        MicroLabel("$mb MB · ${settings.rateLabel()} / ${settings.bitsLabel()}", tracking = 0.13f)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            RecordButton(cap.recording, cap.connected) {
                if (cap.cardIndex == null) return@RecordButton
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (!cap.recording) cap.startRecord() else cap.stopRecord()
            }
            Spacer(Modifier.height(16.dp))
            MicroLabel(if (cap.recording) "stop" else "rec", tracking = 0.2f)
        }
    }
}

/** "44,1K" / "48K" from a raw sample rate. */
private fun rateLabel(rate: Int): String =
    if (rate % 1000 == 0) "${rate / 1000}K" else "%.1fK".format(rate / 1000f).replace('.', ',')

/** Live monitor toggle. Speaker glyph = streaming to the phone; slash = muted. */
@Composable
private fun MonitorButton(on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val tint = if (on) Tok.accent else Tok.inkLow
    Box(
        modifier.size(38.dp).clip(CircleShape)
            .background(if (on) Tok.accentDim else Tok.bg2)
            .border(1.dp, if (on) Tok.accent else Tok.line, CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(18.dp)) {
            val w = size.width; val h = size.height
            val sw = 1.6.dp.toPx()
            // speaker body: small box on the left + cone opening right
            val boxW = w * 0.30f; val coneR = w * 0.30f
            val cy = h / 2f
            val boxTop = cy - h * 0.16f; val boxBot = cy + h * 0.16f
            val body = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, boxTop); lineTo(boxW, boxTop)
                lineTo(boxW + coneR, cy - h * 0.34f)
                lineTo(boxW + coneR, cy + h * 0.34f)
                lineTo(boxW, boxBot); lineTo(0f, boxBot); close()
            }
            drawPath(body, tint)
            if (on) {
                // two sound arcs
                for (i in 1..2) {
                    val r = w * (0.16f * i)
                    drawArc(
                        tint, startAngle = -45f, sweepAngle = 90f, useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(boxW + coneR + w * 0.02f - r, cy - r),
                        size = androidx.compose.ui.geometry.Size(r * 2, r * 2),
                        style = androidx.compose.ui.graphics.drawscope.Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    )
                }
            } else {
                // mute slash
                drawLine(
                    Tok.clip,
                    androidx.compose.ui.geometry.Offset(w * 0.08f, h * 0.12f),
                    androidx.compose.ui.geometry.Offset(w * 0.92f, h * 0.88f),
                    sw + 0.4.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun DeviceChip(connected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(start = 13.dp, end = 15.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (connected) Tok.accent else Tok.inkLow))
        Spacer(Modifier.width(10.dp))
        MicroLabel(label, color = if (connected) Tok.inkHi else Tok.inkMid, tracking = 0.13f)
    }
}

@Composable
private fun ChannelRow(label: String, level: Float, peakIdx: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Tok.inkMid, fontSize = 11.sp, fontWeight = FontWeight.W600, modifier = Modifier.width(11.dp))
        Spacer(Modifier.width(13.dp))
        MeterLadder(level, peakIdx, Modifier.weight(1f))
    }
}

@Composable
private fun RecordButton(recording: Boolean, connected: Boolean, onClick: () -> Unit) {
    val infinite = rememberInfiniteTransition(label = "recpulse")
    val pulse by infinite.animateFloat(
        initialValue = 1f, targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse), label = "pulse",
    )
    Box(
        Modifier.size(112.dp).alpha(if (connected) 1f else 0.45f).clip(CircleShape).background(Tok.bg2)
            .clickable(enabled = connected, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.fillMaxSize().alpha(if (recording) pulse else 1f).border(2.dp, if (recording) Tok.accent else Tok.line, CircleShape))
        if (recording) Box(Modifier.size(26.dp).clip(RoundedCornerShape(3.dp)).background(Tok.inkHi))
    }
}
