package com.oprec.ui.master

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.capture.MasterEngine
import com.oprec.capture.TakeFile
import com.oprec.capture.TakesRepo
import com.oprec.capture.WavUtil
import com.oprec.capture.WaveDb
import com.oprec.ui.waveBars
import java.io.File
import com.oprec.ui.AppSettings
import com.oprec.ui.EditDialog
import com.oprec.ui.AccentBar
import com.oprec.ui.AnalysingDots
import com.oprec.ui.MicroLabel
import com.oprec.ui.PercentReadout
import com.oprec.ui.NameDialog
import com.oprec.ui.Preset
import com.oprec.ui.PresetStore
import com.oprec.ui.PlaybackController
import com.oprec.ui.Sharer
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

@Composable
fun MasterScreen(
    take: TakeFile,
    settings: AppSettings,
    pc: PlaybackController,
    waveDb: WaveDb,
    defaultLufs: Float = settings.targetLufs,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val takeDir = take.dir

    var analysis by remember { mutableStateOf<MasterEngine.Analysis?>(null) }
    var measuring by remember { mutableStateOf(true) }
    var measureProgress by remember { mutableFloatStateOf(0f) }
    var analyzeNonce by remember { mutableIntStateOf(0) }
    var preset by remember { mutableStateOf("club") }
    var target by remember { mutableFloatStateOf(defaultLufs) }
    var drive by remember { mutableFloatStateOf(3f) }
    var ceiling by remember { mutableFloatStateOf(-1f) }
    var format by remember { mutableStateOf(settings.format) }
    var clean by remember { mutableStateOf(false) }
    var trimStart by remember { mutableFloatStateOf(0f) }
    var trimEnd by remember { mutableFloatStateOf(1f) }
    var rendering by remember { mutableStateOf(false) }
    var renderMsg by remember { mutableStateOf<String?>(null) }
    var versions by remember { mutableStateOf<List<MasterEngine.MasterVersion>>(emptyList()) }
    var selVer by remember { mutableStateOf<Int?>(null) }
    var editVer by remember { mutableStateOf<MasterEngine.MasterVersion?>(null) }
    val rendered = versions.isNotEmpty()
    val stem = remember(take.id, take.name) { TakesRepo.safeName(take.name).ifEmpty { "take" } }
    val env by produceState<FloatArray?>(null, take.id, take.sizeBytes) {
        value = withContext(Dispatchers.IO) { waveDb.rawEnvelope(take) }
    }
    val presetStore = remember { PresetStore(context) }
    var savingPreset by remember { mutableStateOf(false) }
    var editPreset by remember { mutableStateOf<Preset?>(null) }
    fun applyP(p: Preset) { preset = p.id; target = p.lufs; drive = p.drive; ceiling = p.ceil }

    LaunchedEffect(take.id, analyzeNonce) {
        // cached analysis makes opening a take instant; a tap on the card (analyzeNonce)
        // forces a fresh measure. Cache self-invalidates when the raw file size changes.
        val cached = if (analyzeNonce == 0) {
            withContext(Dispatchers.IO) { waveDb.getAnalysis(take.id, take.sizeBytes) }
        } else {
            null
        }
        measuring = cached == null
        measureProgress = 0f
        val a = cached ?: withContext(Dispatchers.IO) {
            runCatching { MasterEngine.measure(take.rawPath, take.id, take.durSec) { measureProgress = it } }.getOrNull()
                ?.also { waveDb.putAnalysis(take.id, take.sizeBytes, it) }
        }
        analysis = a
        measuring = false
        val pid = if (a != null && a.i > -9f) "mellow" else "club"
        presetStore.find(pid)?.let { applyP(it) }
    }

    // versions load independently of the (slow) analysis, so an existing master is
    // instantly listed + playable — no waiting on ffmpeg loudnorm.
    LaunchedEffect(take.id) {
        val (vs, def) = withContext(Dispatchers.IO) {
            MasterEngine.listMasters(takeDir) to MasterEngine.defaultMaster(takeDir)
        }
        versions = vs
        selVer = def?.version
    }

    // selecting a version IS setting this take's default — persist it with the take
    fun selectVersion(v: MasterEngine.MasterVersion) {
        selVer = v.version
        scope.launch {
            withContext(Dispatchers.IO) { MasterEngine.writeDefaultVersion(takeDir, v.version) }
        }
        pc.playMasterVersion(take, v.path, v.version)
    }

    Column(Modifier.fillMaxSize()) {
        // header
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 22.dp, top = 22.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(30.dp).clip(RoundedCornerShape(6.dp)).background(Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(6.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) { Text("‹", color = Tok.inkMid, fontSize = 20.sp) }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(take.name.ifBlank { "untitled" }, color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 18.sp)
                MicroLabel("master · ${settings.rateLabel()} / ${settings.bitsLabel()}", color = Tok.inkLow, size = 10.sp, tracking = 0.12f, modifier = Modifier.padding(top = 3.dp))
            }
            if (rendered) {
                val shareV = versions.firstOrNull { it.version == selVer } ?: versions.lastOrNull()
                Box(
                    Modifier.clip(RoundedCornerShape(6.dp)).background(Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(6.dp))
                        .clickable { shareV?.let { v -> scope.launch { Sharer.share(context, v.path, v.format, take.name) } } }
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                ) { MicroLabel("share", color = Tok.accent, tracking = 0.12f) }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))

        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Spacer(Modifier.height(16.dp))
            TrimWave(env, trimStart, trimEnd, { trimStart = it }, { trimEnd = it })
            Spacer(Modifier.height(6.dp))
            val trimmed = trimStart > 0.001f || trimEnd < 0.999f
            MicroLabel(
                if (trimmed) "trim · ${fmtSec((trimEnd - trimStart) * take.durSec)} of ${fmtSec(take.durSec.toFloat())}" else "trim · full · drag the handles",
                color = if (trimmed) Tok.accent else Tok.inkLow, size = 10.sp, tracking = 0.1f,
            )
            Spacer(Modifier.height(18.dp))

            // analysis card
            AnalysisCard(measuring, measureProgress, analysis, target) { if (!measuring) analyzeNonce++ }
            Spacer(Modifier.height(18.dp))

            // presets
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MicroLabel("preset", color = Tok.inkMid, tracking = 0.16f)
                MicroLabel("long-press custom to rename/delete", color = Tok.inkLow, size = 9.sp, tracking = 0.06f)
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presetStore.all.forEach { p ->
                    PresetChip(p.name, p.id == preset, custom = !p.builtin, onApply = { applyP(p) }, onLong = { if (!p.builtin) editPreset = p })
                }
                SaveChip { savingPreset = true }
            }
            Spacer(Modifier.height(20.dp))

            // manual
            SliderRow("target lufs", "%.1f".format(target)) {
                LabeledSlider(target, -16f, -6f) { target = (it * 2).toInt() / 2f; preset = "custom" }
            }
            SliderRow("drive", "%.1f".format(drive)) {
                LabeledSlider(drive, 0f, 12f) { drive = (it * 2).toInt() / 2f; preset = "custom" }
            }
            SliderRow("ceiling dbtp", "%.1f".format(ceiling)) {
                LabeledSlider(ceiling, -3f, 0f) { ceiling = (it * 10).toInt() / 10f; preset = "custom" }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                MicroLabel("format", color = Tok.inkMid, tracking = 0.14f)
                Row(Modifier.clip(RoundedCornerShape(5.dp)).border(1.dp, Tok.line, RoundedCornerShape(5.dp))) {
                    Seg("mp3 320", format == "mp3") { format = "mp3" }
                    Seg("flac", format == "flac") { format = "flac" }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    MicroLabel("clean", color = Tok.inkMid, tracking = 0.14f)
                    MicroLabel("de-pocket eq · for muffled mic", color = Tok.inkLow, size = 9.sp, tracking = 0.06f, modifier = Modifier.padding(top = 2.dp))
                }
                Toggle(clean) { clean = !clean }
            }
            Spacer(Modifier.height(22.dp))

            // master versions — pick which one the master button plays
            if (versions.isNotEmpty()) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
                    MicroLabel("master versions", color = Tok.inkMid, tracking = 0.16f)
                    Column(horizontalAlignment = Alignment.End) {
                        MicroLabel("long-press to rename/", color = Tok.inkLow, size = 9.sp, tracking = 0.06f)
                        MicroLabel("delete · amber = default", color = Tok.inkLow, size = 9.sp, tracking = 0.06f)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    versions.forEach { v ->
                        val custom = v.name.isNotBlank() && v.name != stem && v.name != MasterEngine.slug(take.name, take.id) && v.name != "orig"
                        val base = if (custom) v.name else if (v.version == 0) "orig" else "v${v.version}"
                        VersionChip(
                            label = "$base · ${v.format}",
                            selected = v.version == selVer,
                            onSelect = { selectVersion(v) },
                            onLong = { editVer = v },
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
            }

            // A/B
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Ab("play raw", Modifier.weight(1f)) { pc.playRaw(take, settings.path) }
                val playV = versions.firstOrNull { it.version == selVer } ?: versions.lastOrNull()
                Ab(if (playV != null) "play master" else "master n/a", Modifier.weight(1f), enabled = playV != null) {
                    playV?.let { pc.playMasterVersion(take, it.path, it.version) }
                }
            }
            Spacer(Modifier.height(16.dp))

            // render
            renderMsg?.let {
                MicroLabel(it, color = if (rendered) Tok.accent else Tok.inkMid, tracking = 0.12f, modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
            }
            Box(
                Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(6.dp))
                    .background(if (rendering) Tok.bg2 else Tok.accent)
                    .clickable(enabled = !rendering) {
                        rendering = true; renderMsg = "rendering…"
                        val trim = if (trimStart > 0.001f || trimEnd < 0.999f) Pair(trimStart * take.durSec, trimEnd * take.durSec) else null
                        scope.launch {
                            val ver = withContext(Dispatchers.IO) {
                                runCatching {
                                    MasterEngine.render(take.rawPath, takeDir, stem, MasterEngine.Params(target, drive, ceiling, format), analysis, settings.keep, clean, trim)
                                }.getOrDefault(-1)
                            }
                            rendering = false
                            if (ver > 0) {
                                // a fresh render becomes this take's default
                                versions = withContext(Dispatchers.IO) {
                                    MasterEngine.writeDefaultVersion(takeDir, ver)
                                    // cache the master's REAL waveform from the WAV intermediate
                                    // (in work/, present when 'keep') so library/player show
                                    // the mastered shape, not a raw fallback.
                                    val tmp = File(context.cacheDir, "mastenv.wav")
                                    runCatching {
                                        TakesRepo.copyAsWav(MasterEngine.workFile(takeDir, ver), tmp.absolutePath)
                                    }
                                    if (tmp.length() > 1000) {
                                        WavUtil.fixHeader(tmp)
                                        WavUtil.envelope(tmp).takeIf { e -> e.any { it > 0f } }?.let { waveDb.put("${take.id}__m$ver", it) }
                                    }
                                    tmp.delete()
                                    MasterEngine.listMasters(takeDir)
                                }
                                selVer = ver
                            }
                            renderMsg = if (ver > 0) "done · ${MasterEngine.masterName(stem, ver, format)}" else "render failed — check ffmpeg"
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    if (rendering) "rendering…" else "render master",
                    color = if (rendering) Tok.inkMid else Tok.bg0,
                    fontFamily = Grotesk, fontWeight = FontWeight.W700, fontSize = 13.sp,
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }

    if (savingPreset) {
        NameDialog(
            title = "save preset", initial = "",
            onConfirm = { name -> applyP(presetStore.add(name, target, drive, ceiling)); savingPreset = false },
            onDismiss = { savingPreset = false },
        )
    }
    editPreset?.let { p ->
        EditDialog(
            title = "preset",
            initial = p.name,
            onRename = { presetStore.rename(p.id, it); editPreset = null },
            onDelete = { presetStore.delete(p.id); if (preset == p.id) preset = "custom"; editPreset = null },
            onDismiss = { editPreset = null },
        )
    }
    editVer?.let { v ->
        EditDialog(
            title = if (v.version == 0) "master orig" else "master v${v.version}",
            initial = if (v.name == "orig") "" else v.name,
            onRename = { newName ->
                scope.launch {
                    versions = withContext(Dispatchers.IO) {
                        MasterEngine.renameMaster(takeDir, v, newName)
                        MasterEngine.listMasters(takeDir)
                    }
                    editVer = null
                }
            },
            onDelete = {
                scope.launch {
                    versions = withContext(Dispatchers.IO) {
                        MasterEngine.deleteMaster(v.path)
                        MasterEngine.listMasters(takeDir)
                    }
                    // deleting the default hands the role to the newest survivor
                    if (selVer == v.version) {
                        val fallback = versions.maxByOrNull { it.version }?.version
                        selVer = fallback
                        withContext(Dispatchers.IO) { if (fallback != null) MasterEngine.writeDefaultVersion(takeDir, fallback) }
                    }
                    editVer = null
                }
            },
            onDismiss = { editVer = null },
        )
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun VersionChip(label: String, selected: Boolean, onSelect: () -> Unit, onLong: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Tok.accent else Tok.bg2)
            .border(1.dp, if (selected) Tok.accent else Tok.line, RoundedCornerShape(50))
            .combinedClickable(onClick = onSelect, onLongClick = onLong).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        MicroLabel(label, color = if (selected) Tok.bg0 else Tok.inkMid, tracking = 0.1f)
    }
}

@Composable
private fun AnalysisCard(measuring: Boolean, progress: Float, a: MasterEngine.Analysis?, target: Float, onRetry: () -> Unit) {
    // one animated value drives both the % readout and the bar, so they creep in
    // lockstep and glide across ffmpeg's progress updates (no abrupt steps).
    val anim by animateFloatAsState(if (measuring) progress.coerceIn(0f, 1f) else 0f, tween(220, easing = LinearEasing), label = "measure")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp)).background(Tok.bg1).border(1.dp, Tok.line, RoundedCornerShape(6.dp))
            .clickable(enabled = !measuring, onClick = onRetry).padding(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            MicroLabel("analysis", color = Tok.inkLow, tracking = 0.18f)
            if (measuring) {
                PercentReadout(anim)
            } else {
                MicroLabel(if (a == null) "tap to analyse" else "tap to re-analyse", color = Tok.accent, tracking = 0.12f)
            }
        }
        Spacer(Modifier.height(8.dp))
        if (measuring || a == null) {
            if (measuring) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("analysing", color = Tok.inkMid, fontFamily = Grotesk, fontSize = 14.sp)
                    Spacer(Modifier.width(7.dp))
                    AnalysingDots()
                }
                Spacer(Modifier.height(10.dp))
                AccentBar(anim)
            } else {
                Text("couldn't analyse", color = Tok.inkMid, fontFamily = Grotesk, fontSize = 14.sp)
            }
        } else {
            Text(
                "${"%.1f".format(a.i)} LUFS  ·  ${"%.1f".format(a.tp)} dBTP  ·  LRA ${"%.1f".format(a.lra)}",
                color = Tok.inkHi, fontFamily = Dseg7, fontSize = 15.sp,
            )
            Spacer(Modifier.height(8.dp))
            hints(a, target).forEach { h ->
                Row(Modifier.padding(top = 4.dp)) {
                    Text("→ ", color = Tok.accent, fontSize = 13.sp)
                    Text(h, color = Tok.inkMid, fontFamily = Grotesk, fontSize = 13.sp)
                }
            }
        }
    }
}

private fun hints(a: MasterEngine.Analysis, target: Float): List<String> {
    val out = mutableListOf<String>()
    val lift = target - a.i
    when {
        a.i < -14f -> out += "quiet at ${"%.1f".format(a.i)} LUFS → +${"%.1f".format(lift)} dB to target"
        a.i > -9f -> out += "already loud (${"%.1f".format(a.i)} LUFS)"
        else -> out += "${"%.1f".format(a.i)} LUFS → ${if (lift >= 0) "+" else ""}${"%.1f".format(lift)} dB to target"
    }
    out += if (a.tp > -1f) "hot peaks ${"%.1f".format(a.tp)} dBTP → limiter will catch" else "peaks ${"%.1f".format(a.tp)} dBTP, headroom ok"
    out += if (a.lra > 10f) "wide dynamics (LRA ${"%.1f".format(a.lra)}) → punch tightens" else "moderate dynamics (LRA ${"%.1f".format(a.lra)})"
    return out
}

private fun fmtSec(s: Float): String = "%d:%02d".format(s.toInt() / 60, s.toInt() % 60)

/** Waveform with two draggable trim handles; bars outside the kept region dim out. */
@Composable
private fun TrimWave(env: FloatArray?, start: Float, end: Float, onStart: (Float) -> Unit, onEnd: (Float) -> Unit) {
    val s by rememberUpdatedState(start)
    val e by rememberUpdatedState(end)
    Canvas(
        Modifier.fillMaxWidth().height(64.dp).pointerInput(Unit) {
            var active = -1
            detectDragGestures(
                onDragStart = { o -> val f = o.x / size.width; active = if (abs(f - s) <= abs(f - e)) 0 else 1 },
                onDrag = { change, _ ->
                    val f = (change.position.x / size.width).coerceIn(0f, 1f)
                    if (active == 0) onStart(f.coerceIn(0f, e - 0.02f)) else onEnd(f.coerceIn(s + 0.02f, 1f))
                },
            )
        },
    ) {
        if (env != null && env.isNotEmpty()) {
            val bars = waveBars(env, 90); val n = bars.size; val gap = 2f; val w = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val cx = (i + 0.5f) / n
                val h = max(0.03f, bars[i]) * size.height
                drawRect(if (cx in s..e) Tok.inkMid else Tok.bg3, topLeft = Offset(i * (w + gap), (size.height - h) / 2f), size = Size(w, h))
            }
        } else {
            drawRect(Tok.bg2, size = Size(size.width, 2f), topLeft = Offset(0f, size.height / 2f))
        }
        val sx = s * size.width; val ex = e * size.width
        drawRect(Tok.accent, topLeft = Offset(sx - 1.5f, 0f), size = Size(3f, size.height))
        drawRect(Tok.accent, topLeft = Offset(ex - 1.5f, 0f), size = Size(3f, size.height))
        drawRoundRect(Tok.accent, topLeft = Offset(sx - 5f, size.height / 2f - 9f), size = Size(10f, 18f), cornerRadius = CornerRadius(2f))
        drawRoundRect(Tok.accent, topLeft = Offset(ex - 5f, size.height / 2f - 9f), size = Size(10f, 18f), cornerRadius = CornerRadius(2f))
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun PresetChip(label: String, selected: Boolean, custom: Boolean, onApply: () -> Unit, onLong: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Tok.accent else Tok.bg2)
            .border(1.dp, if (selected) Tok.accent else if (custom) Tok.accentDim else Tok.line, RoundedCornerShape(50))
            .combinedClickable(onClick = onApply, onLongClick = onLong).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        MicroLabel(label, color = if (selected) Tok.bg0 else Tok.inkMid, tracking = 0.1f)
    }
}

@Composable
private fun SaveChip(onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        MicroLabel("+ save", color = Tok.inkHi, tracking = 0.1f)
    }
}

@Composable
private fun SliderRow(label: String, value: String, slider: @Composable () -> Unit) {
    Column(Modifier.padding(bottom = 14.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            MicroLabel(label, color = Tok.inkMid, tracking = 0.13f)
            Text(value, fontFamily = Dseg7, fontSize = 15.sp, color = Tok.inkHi)
        }
        Spacer(Modifier.height(6.dp))
        slider()
    }
}

@Composable
private fun LabeledSlider(value: Float, min: Float, max: Float, onChange: (Float) -> Unit) {
    val frac = ((value - min) / (max - min)).coerceIn(0f, 1f)
    Canvas(
        Modifier.fillMaxWidth().height(26.dp)
            .pointerInput(Unit) { detectTapGestures { o -> onChange(min + (o.x / size.width).coerceIn(0f, 1f) * (max - min)) } }
            .pointerInput(Unit) { detectHorizontalDragGestures { c, _ -> onChange(min + (c.position.x / size.width).coerceIn(0f, 1f) * (max - min)) } },
    ) {
        val cy = size.height / 2f
        drawRoundRect(Tok.bg3, topLeft = Offset(0f, cy - 2f), size = Size(size.width, 4f), cornerRadius = CornerRadius(2f))
        drawRoundRect(Tok.inkMid, topLeft = Offset(0f, cy - 2f), size = Size(frac * size.width, 4f), cornerRadius = CornerRadius(2f))
        val tx = frac * size.width
        drawRoundRect(Tok.bg2, topLeft = Offset(tx - 11f, cy - 9f), size = Size(22f, 18f), cornerRadius = CornerRadius(3f))
    }
}

@Composable
private fun Seg(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(Modifier.background(if (selected) Tok.bg3 else Color.Transparent).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp)) {
        MicroLabel(label, color = if (selected) Tok.inkHi else Tok.inkLow, size = 10.sp, tracking = 0.1f)
    }
}

@Composable
private fun Ab(label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp).clip(RoundedCornerShape(6.dp)).background(Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        MicroLabel(label, color = if (enabled) Tok.inkHi else Tok.inkLow, tracking = 0.12f)
    }
}

@Composable
private fun Toggle(on: Boolean, onToggle: () -> Unit) {
    Box(
        Modifier.width(38.dp).height(22.dp).clip(RoundedCornerShape(50))
            .background(if (on) Tok.accent else Tok.bg2).border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onToggle),
    ) {
        Box(Modifier.padding(start = if (on) 18.dp else 2.dp, top = 2.dp).size(16.dp).clip(CircleShape).background(if (on) Tok.bg0 else Tok.inkMid))
    }
}
