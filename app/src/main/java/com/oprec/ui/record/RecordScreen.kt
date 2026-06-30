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
import com.oprec.ui.fmtDb
import com.oprec.ui.fmtTime
import com.oprec.ui.theme.Dseg14
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Tok
import kotlin.math.roundToInt

@Composable
fun RecordScreen(cap: CaptureController, settings: AppSettings, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val frame = cap.tick // subscribe → 60fps recompose of the meter
    val engine = cap.engine

    Column(
        modifier = modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            DeviceChip(cap.connected, "OP-XY · ${settings.bitsLabel()} · ${settings.rateLabel()}") { cap.rescan() }
        }

        Column {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MicroLabel("input", tracking = 0.16f)
                ClipFlag(engine.clipped) { engine.clearClip() }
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

@Composable
private fun DeviceChip(connected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(start = 13.dp, end = 15.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (connected) Tok.accent else Tok.inkLow))
        Spacer(Modifier.width(10.dp))
        MicroLabel(if (connected) label else "no device", color = if (connected) Tok.inkHi else Tok.inkMid, tracking = 0.13f)
    }
}

@Composable
private fun ClipFlag(clipped: Boolean, onClear: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(5.dp)).background(if (clipped) Tok.clip else Tok.bg2)
            .border(1.dp, if (clipped) Tok.clip else Tok.line, RoundedCornerShape(5.dp))
            .clickable(onClick = onClear).padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        MicroLabel("clip", color = if (clipped) Tok.bg0 else Tok.inkLow, tracking = 0.18f)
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
