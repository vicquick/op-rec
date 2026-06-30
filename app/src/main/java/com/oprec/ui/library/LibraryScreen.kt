package com.oprec.ui.library

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.capture.TakeFile
import com.oprec.capture.TakesRepo
import com.oprec.capture.WaveDb
import com.oprec.ui.AppSettings
import com.oprec.ui.CaptureController
import com.oprec.ui.MicroLabel
import com.oprec.ui.NameDialog
import com.oprec.ui.PickDialog
import com.oprec.ui.PlaybackController
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

private val SORTS = listOf(
    "newest first", "oldest first", "name A–Z", "name Z–A", "longest first", "shortest first",
)

@Composable
fun LibraryScreen(
    settings: AppSettings,
    pc: PlaybackController,
    waveDb: WaveDb,
    cap: CaptureController,
    onOpen: (TakeFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var takes by remember { mutableStateOf<List<TakeFile>>(emptyList()) }
    var envs by remember { mutableStateOf<Map<String, FloatArray>>(emptyMap()) }
    var reload by remember { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf<TakeFile?>(null) }
    var sort by remember { mutableStateOf("newest first") }
    var sortDialog by remember { mutableStateOf(false) }

    // reload whenever a take is kept/discarded (cap.takesVersion) or path changes
    LaunchedEffect(reload, settings.path, cap.takesVersion) {
        takes = withContext(Dispatchers.IO) { runCatching { TakesRepo.list(settings.path) }.getOrDefault(emptyList()) }
    }
    // load cached envelopes; poll briefly so just-recorded takes pick up their pre-warm
    LaunchedEffect(takes) {
        repeat(8) {
            val m = withContext(Dispatchers.IO) { takes.mapNotNull { t -> waveDb.get(t.id)?.let { t.id to it } }.toMap() }
            envs = m
            if (m.size >= takes.size || takes.isEmpty()) return@LaunchedEffect
            kotlinx.coroutines.delay(700)
        }
    }

    val sorted = remember(takes, sort) {
        val base = when (sort) {
            "name A–Z", "name Z–A" -> takes.sortedBy { it.name.lowercase().ifBlank { "~" } }
            "longest first", "shortest first" -> takes.sortedBy { it.durSec }
            else -> takes.sortedBy { it.ms }
        }
        when (sort) {
            "newest first", "name Z–A", "longest first" -> base.reversed()
            else -> base
        }
    }

    val totalMb = takes.sumOf { it.sizeBytes } / 1_048_576.0

    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("takes", color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 22.sp)
                    Spacer(Modifier.height(8.dp))
                    MicroLabel("${takes.size} takes · ${"%.1f".format(totalMb)} MB", tracking = 0.13f)
                }
                MicroLabel("$sort ▾", color = Tok.inkLow, tracking = 0.1f, modifier = Modifier.clickable { sortDialog = true }.padding(6.dp))
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))

        if (sorted.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MicroLabel("no takes yet — record one", color = Tok.inkLow, tracking = 0.12f)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                items(sorted, key = { it.id }) { t ->
                    val isCurrent = pc.current?.id == t.id
                    TakeRow(
                        t = t,
                        isCurrent = isCurrent,
                        env = envs[t.id],
                        onTap = { if (isCurrent) pc.close() else pc.toggle(t, settings.path) },
                        onOpen = { onOpen(t) },
                        onRename = { renaming = t },
                        onDelete = {
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { TakesRepo.delete(settings.path, t.id); waveDb.delete(t.id) } }
                                if (isCurrent) pc.close()
                                reload++
                            }
                        },
                    )
                }
                item {
                    MicroLabel("${settings.path} · non-destructive", color = Tok.inkLow, tracking = 0.12f, align = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp))
                }
            }
        }
    }

    if (sortDialog) PickDialog("sort by", SORTS, { it }, sort, { sort = it; sortDialog = false }, { sortDialog = false })
    renaming?.let { t ->
        NameDialog(
            title = "rename take", initial = t.name,
            onConfirm = { newName ->
                renaming = null
                scope.launch { withContext(Dispatchers.IO) { runCatching { TakesRepo.rename(settings.path, t.id, newName) } }; reload++ }
            },
            onDismiss = { renaming = null },
        )
    }
}

@Composable
private fun TakeRow(
    t: TakeFile,
    isCurrent: Boolean,
    env: FloatArray?,
    onTap: () -> Unit,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val clock = remember(t.ms) { SimpleDateFormat("HH:mm", Locale.US).format(Date(t.ms)) }
    val date = remember(t.ms) { SimpleDateFormat("MM·dd", Locale.US).format(Date(t.ms)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(if (isCurrent) Tok.accent else Tok.bg2)
                .border(1.dp, if (isCurrent) Tok.accent else Tok.line, CircleShape)
                .clickable(onClick = onTap),
            contentAlignment = Alignment.Center,
        ) {
            if (isCurrent) {
                Box(Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(Tok.bg0))
            } else {
                Canvas(Modifier.size(10.dp)) {
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(size.width * 0.2f, 0f); lineTo(size.width, size.height / 2f)
                        lineTo(size.width * 0.2f, size.height); close()
                    }
                    drawPath(p, Tok.inkMid)
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(fmtDur(t.durSec), fontFamily = Dseg7, fontSize = 13.sp, color = Tok.inkLow, modifier = Modifier.width(42.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).clickable(onClick = onOpen)) {
            Text(
                t.name.ifBlank { "untitled" }, color = if (isCurrent) Tok.accent else if (t.name.isBlank()) Tok.inkMid else Tok.inkHi,
                fontFamily = Grotesk, fontWeight = FontWeight.W500, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                MicroLabel("$date · $clock · ${"%.1f".format(t.sizeBytes / 1_048_576.0)} MB", color = Tok.inkLow, size = 10.sp, tracking = 0.08f, maxLines = 1, softWrap = false)
                if (t.mastered) {
                    Spacer(Modifier.width(6.dp))
                    MicroLabel("master", color = Tok.accent, size = 9.sp, tracking = 0.08f, maxLines = 1, softWrap = false)
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        WaveThumb(env, t.ms, Modifier.width(52.dp).height(26.dp))
        Spacer(Modifier.width(6.dp))
        Box {
            Text("⋯", color = Tok.inkLow, fontSize = 18.sp, modifier = Modifier.clickable { menu = true }.padding(horizontal = 6.dp, vertical = 4.dp))
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text("rename") }, onClick = { menu = false; onRename() })
                DropdownMenuItem(text = { Text("delete", color = Tok.clip) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

private fun fmtDur(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

/** Real cached envelope if present, else a deterministic seeded sprite. */
@Composable
private fun WaveThumb(env: FloatArray?, seedL: Long, modifier: Modifier) {
    Canvas(modifier) {
        val gap = 2f
        if (env != null && env.isNotEmpty()) {
            val n = env.size
            val w = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val h = max(0.04f, env[i]) * size.height
                val x = i * (w + gap)
                drawRect(Tok.inkLow, topLeft = Offset(x, (size.height - h) / 2f), size = Size(w, h))
            }
        } else {
            val seed = (seedL % 100000L).toInt()
            val n = 36
            var s = seed * 131 + 7
            fun rnd(): Float { s = (s * 1103515245 + 12345) and 0x7fffffff; return (s % 1000) / 1000f }
            val w = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val env2 = sin((i.toFloat() / n) * PI).toFloat()
                val burst = 0.5f + 0.5f * sin(i * 0.6f + seed * 1.3f)
                val h = max(0.05f, (0.18f + 0.82f * rnd() * burst) * (0.35f + 0.65f * env2)) * size.height
                val x = i * (w + gap)
                drawRect(Tok.inkLow, topLeft = Offset(x, (size.height - h) / 2f), size = Size(w, h))
            }
        }
    }
}
