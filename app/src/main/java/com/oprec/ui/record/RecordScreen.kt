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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.oprec.capture.RootTinycapBackend
import com.oprec.capture.TakesRepo
import com.oprec.ui.AppSettings
import com.oprec.ui.MicroLabel
import com.oprec.ui.NameDialog
import com.oprec.ui.fmtDb
import com.oprec.ui.fmtTime
import com.oprec.ui.theme.Dseg14
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Tok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun RecordScreen(settings: AppSettings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val engine = remember { MeterEngine() }
    val backend = remember { RootTinycapBackend(context) }
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(false) }
    var cardIndex by remember { mutableStateOf<Int?>(null) }
    var recording by remember { mutableStateOf(false) }
    var recT by remember { mutableFloatStateOf(0f) }
    var recStartMs by remember { mutableLongStateOf(0L) }
    var currentTakeId by remember { mutableStateOf<String?>(null) }
    var pendingName by remember { mutableStateOf<String?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    val haptics = LocalHapticFeedback.current

    // real device detection — poll /proc/asound/cards; feed real PCM levels to the meter
    LaunchedEffect(Unit) {
        backend.onLevel = { l, r -> engine.feed(l, r) }
        while (true) {
            val c = withContext(Dispatchers.IO) { runCatching { backend.detectCard() }.getOrNull() }
            connected = c != null
            cardIndex = c
            engine.external = c != null
            delay(1500)
        }
    }
    // monitor when connected & idle; release when gone
    LaunchedEffect(connected, cardIndex, recording) {
        val card = cardIndex
        withContext(Dispatchers.IO) {
            if (connected && card != null && !recording) runCatching { backend.startMonitor(card, settings.rate, settings.bits) }
            else if (!connected) runCatching { backend.stop() }
        }
    }
    DisposableEffect(Unit) {
        onDispose { Thread { runCatching { backend.stop() } }.start() }
    }

    LaunchedFrameLoop(
        onFrame = { dt, t, now, introUntil ->
            if (now < introUntil) {
                val p = 1f - (introUntil - now) / 4.8e8f
                engine.intro(introEase(p.coerceIn(0f, 1f)))
            } else {
                engine.step(dt, t, Intensity.Calm, connected)
                if (recording) recT = (System.currentTimeMillis() - recStartMs) / 1000f
            }
            tick++
        },
    )
    @Suppress("UNUSED_EXPRESSION") tick // ensure 60fps recompose

    Column(
        modifier = modifier.fillMaxSize().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        // ---- device chip ----
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            DeviceChip(connected, "OP-XY · ${settings.bitsLabel()} · ${settings.rateLabel()}") {
                scope.launch {
                    val c = withContext(Dispatchers.IO) { runCatching { backend.detectCard() }.getOrNull() }
                    connected = c != null; cardIndex = c; engine.external = c != null
                }
            }
        }

        // ---- meter block ----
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
            // dB readout
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                MicroLabel("peak · dbfs", color = Tok.inkLow, tracking = 0.18f)
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = fmtDb(engine.dbHold, connected),
                        fontFamily = Dseg14,
                        fontSize = 44.sp,
                        color = Tok.inkHi,
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        "dB", fontWeight = FontWeight.W600, fontSize = 12.sp,
                        letterSpacing = 0.12.em, color = Tok.inkMid,
                        modifier = Modifier.padding(bottom = 5.dp),
                    )
                }
            }
        }

        // ---- transport ----
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.height(46.dp), contentAlignment = Alignment.BottomCenter) {
                if (recording) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(fmtTime(recT), fontFamily = Dseg7, fontSize = 24.sp, color = Tok.inkHi)
                        Spacer(Modifier.height(5.dp))
                        MicroLabel("${"%.1f".format(recT * 0.3528f)} MB · 44.1K / S32", tracking = 0.13f)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            RecordButton(recording, connected) {
                val card = cardIndex ?: return@RecordButton
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (!recording) {
                    val ms = System.currentTimeMillis()
                    currentTakeId = "take_$ms"
                    recStartMs = ms
                    recT = 0f
                    recording = true
                    val path = "${settings.path}/$currentTakeId/00_raw.wav"
                    scope.launch(Dispatchers.IO) { runCatching { backend.startRecord(card, path, settings.rate, settings.bits) } }
                } else {
                    recording = false
                    scope.launch(Dispatchers.IO) { runCatching { backend.stop() } }
                    pendingName = currentTakeId // prompt to name the take just saved
                }
            }
            Spacer(Modifier.height(16.dp))
            MicroLabel(if (recording) "stop" else "rec", tracking = 0.2f)
        }
    }

    pendingName?.let { id ->
        NameDialog(
            title = "name take",
            initial = "",
            confirmLabel = "keep",
            dismissLabel = "discard",
            allowBlank = true,
            onConfirm = { name ->
                if (name.isNotBlank()) scope.launch(Dispatchers.IO) { runCatching { TakesRepo.rename(settings.path, id, name) } }
                pendingName = null
            },
            onDismiss = {
                scope.launch(Dispatchers.IO) { runCatching { TakesRepo.delete(settings.path, id) } }
                pendingName = null
            },
        )
    }
}

@Composable
private fun LaunchedFrameLoop(onFrame: (dt: Float, t: Float, now: Long, introUntil: Long) -> Unit) {
    androidx.compose.runtime.LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        val introUntil = last + 480_000_000L
        while (true) {
            withFrameNanos { now ->
                val dt = min(0.05f, (now - last) / 1e9f)
                last = now
                onFrame(dt, now / 1e9f, now, introUntil)
            }
        }
    }
}

@Composable
private fun DeviceChip(connected: Boolean, label: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(Tok.bg2)
            .border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(start = 13.dp, end = 15.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (connected) Tok.accent else Tok.inkLow))
        Spacer(Modifier.width(10.dp))
        MicroLabel(
            if (connected) label else "no device",
            color = if (connected) Tok.inkHi else Tok.inkMid,
            tracking = 0.13f,
        )
    }
}

@Composable
private fun ClipFlag(clipped: Boolean, onClear: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(if (clipped) Tok.clip else Tok.bg2)
            .border(1.dp, if (clipped) Tok.clip else Tok.line, RoundedCornerShape(5.dp))
            .clickable(onClick = onClear)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        MicroLabel("clip", color = if (clipped) Tok.bg0 else Tok.inkLow, tracking = 0.18f)
    }
}

@Composable
private fun ChannelRow(label: String, level: Float, peakIdx: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            label, color = Tok.inkMid, fontSize = 11.sp, fontWeight = FontWeight.W600,
            modifier = Modifier.width(11.dp),
        )
        Spacer(Modifier.width(13.dp))
        MeterLadder(level, peakIdx, Modifier.weight(1f))
    }
}

@Composable
private fun RecordButton(recording: Boolean, connected: Boolean, onClick: () -> Unit) {
    val infinite = rememberInfiniteTransition(label = "recpulse")
    val pulse by infinite.animateFloat(
        initialValue = 1f, targetValue = 0.30f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse),
        label = "pulse",
    )
    Box(
        Modifier
            .size(112.dp)
            .alpha(if (connected) 1f else 0.45f)
            .clip(CircleShape)
            .background(Tok.bg2)
            .clickable(enabled = connected, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .alpha(if (recording) pulse else 1f)
                .border(2.dp, if (recording) Tok.accent else Tok.line, CircleShape),
        )
        if (recording) {
            Box(Modifier.size(26.dp).clip(RoundedCornerShape(3.dp)).background(Tok.inkHi))
        }
    }
}
