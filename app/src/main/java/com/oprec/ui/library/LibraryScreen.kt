package com.oprec.ui.library

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.heightIn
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
import com.oprec.capture.TakesCache
import com.oprec.capture.DeletedTake
import com.oprec.capture.TakesRepo
import com.oprec.capture.WaveDb
import com.oprec.ui.waveBars
import com.oprec.ui.AnalysisController
import com.oprec.ui.AppSettings
import com.oprec.ui.CaptureController
import com.oprec.ui.FileOpener
import com.oprec.ui.MicroLabel
import com.oprec.ui.NameDialog
import com.oprec.ui.PickDialog
import com.oprec.ui.AccentBar
import com.oprec.ui.AnalysingDots
import com.oprec.ui.PercentReadout
import com.oprec.ui.NoRootNotice
import com.oprec.ui.PlaybackController
import com.oprec.ui.RootAccess
import com.oprec.ui.TakesController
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
    ac: AnalysisController,
    tc: TakesController,
    root: RootAccess,
    onRetryRoot: () -> Unit,
    onOpen: (TakeFile) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    // takes/envs live in the app-level controller — hot across navigation, no flash
    val takes = tc.takes
    val envs = tc.envs
    val loaded = tc.loaded
    var renaming by remember { mutableStateOf<TakeFile?>(null) }
    var sort by remember { mutableStateOf("newest first") }
    var sortDialog by remember { mutableStateOf(false) }
    var filesMsg by remember { mutableStateOf<String?>(null) }
    var pathSheet by remember { mutableStateOf(false) }
    var trashOpen by remember { mutableStateOf(false) }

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

    // the transport skips through exactly what the user sees, in the order they see it
    LaunchedEffect(sorted, settings.path) { pc.setQueue(sorted, settings.path) }

    val totalMb = takes.sumOf { it.sizeBytes } / 1_048_576.0

    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("takes", color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 22.sp)
                    Spacer(Modifier.height(8.dp))
                    MicroLabel(if (root.missing) "no root access" else "${takes.size} takes · ${"%.1f".format(totalMb)} MB", tracking = 0.13f)
                }
                Column(horizontalAlignment = Alignment.End) {
                    MicroLabel("$sort ▾", color = Tok.inkLow, tracking = 0.1f, modifier = Modifier.clickable { sortDialog = true }.padding(6.dp))
                    if (takes.isNotEmpty() && !root.missing) {
                        Spacer(Modifier.height(2.dp))
                        if (ac.running) {
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(6.dp)) {
                                MicroLabel("analysing", color = Tok.inkLow, size = 10.sp, tracking = 0.1f)
                                Spacer(Modifier.width(5.dp))
                                AnalysingDots(color = Tok.inkLow, dot = 3.dp, gap = 3.dp)
                            }
                        } else {
                            MicroLabel(
                                "analyse all", color = Tok.accent, size = 10.sp, tracking = 0.1f,
                                modifier = Modifier.clickable { ac.analyseAll(takes) }.padding(6.dp),
                            )
                        }
                    }
                }
            }
        }
        AnalysisProgress(ac, onReanalyse = { ac.analyseAll(takes, force = true) })
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))

        if (root.missing) {
            Box(Modifier.fillMaxSize().padding(horizontal = 22.dp), contentAlignment = Alignment.Center) {
                NoRootNotice(root.checking, onRetryRoot)
            }
        } else if (sorted.isEmpty()) {
            // only claim 'no takes' after a real scan finished — never during the initial load
            if (loaded) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        MicroLabel("no takes yet — record one", color = Tok.inkLow, tracking = 0.12f)
                        if (tc.deleted.isNotEmpty()) DeletedLink(tc.deleted.size) { trashOpen = true }
                    }
                }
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
                        onOpenInFiles = {
                            val ok = FileOpener.openFolder(context, t.dir)
                            if (!ok) filesMsg = "no files app handled that folder"
                        },
                        onDelete = {
                            scope.launch {
                                if (!withContext(Dispatchers.IO) { TakesRepo.delete(t) }) filesMsg = "could not delete the take, it is still there"
                                if (isCurrent) pc.close()
                                tc.refresh()
                            }
                        },
                    )
                }
                item {
                    // the path is the handle for opening the library folder in Files
                    MicroLabel(
                        settings.path, color = Tok.inkLow, tracking = 0.12f, align = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().clickable { pathSheet = true }.padding(vertical = 20.dp),
                    )
                    if (tc.deleted.isNotEmpty()) DeletedLink(tc.deleted.size) { trashOpen = true }
                }
            }
        }
    }

    if (trashOpen) {
        DeletedDialog(
            tc.deleted,
            onRestore = { d ->
                scope.launch {
                    if (!withContext(Dispatchers.IO) { TakesRepo.restore(settings.path, d) }) filesMsg = "could not put it back"
                    trashOpen = tc.deleted.size > 1
                    tc.refresh()
                }
            },
            onDismiss = { trashOpen = false },
        )
    }

    if (pathSheet) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pathSheet = false },
            title = { Text("takes folder", fontFamily = Grotesk) },
            text = { Text(settings.path, color = Tok.inkMid, fontFamily = Grotesk, fontSize = 14.sp) },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    pathSheet = false
                    if (!FileOpener.openFolder(context, settings.path)) filesMsg = "no files app handled that folder"
                }) { Text("open in files", color = Tok.accent) }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { pathSheet = false }) { Text("cancel") } },
            containerColor = Tok.bg1,
        )
    }

    filesMsg?.let { m ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { filesMsg = null },
            title = { Text("files", fontFamily = Grotesk) },
            text = { Text(m, color = Tok.inkMid, fontFamily = Grotesk) },
            confirmButton = { androidx.compose.material3.TextButton(onClick = { filesMsg = null }) { Text("ok") } },
            containerColor = Tok.bg1,
        )
    }

    if (sortDialog) PickDialog("sort by", SORTS, { it }, sort, { sort = it; sortDialog = false }, { sortDialog = false })
    renaming?.let { t ->
        NameDialog(
            title = "rename take", initial = t.name,
            onConfirm = { newName ->
                renaming = null
                scope.launch {
                    val ok = withContext(Dispatchers.IO) { runCatching { TakesRepo.rename(t, newName).name == newName.trim() }.getOrDefault(false) }
                    if (!ok && !root.missing) filesMsg = "could not rename the take, nothing is lost"
                    tc.refresh()
                }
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
    onOpenInFiles: () -> Unit,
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
                DropdownMenuItem(text = { Text("open in files") }, onClick = { menu = false; onOpenInFiles() })
                DropdownMenuItem(text = { Text("delete", color = Tok.clip) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

/**
 * Compact progress readout for batch analysis — a determinate accent bar with the
 * real count. Not modal: analysis keeps running while you browse, play or master.
 */
@Composable
private fun AnalysisProgress(ac: AnalysisController, onReanalyse: () -> Unit) {
    val msg = ac.summary
    if (!ac.running && msg == null) return
    val frac by animateFloatAsState(ac.fraction, tween(220, easing = androidx.compose.animation.core.LinearEasing), label = "analysis")
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 22.dp).padding(bottom = 14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            MicroLabel(
                if (ac.running) {
                    "analysing ${ac.done}/${ac.total}" + if (ac.cached > 0) " · ${ac.cached} cached" else ""
                } else {
                    msg ?: ""
                },
                color = if (ac.running) Tok.inkMid else Tok.accent,
                size = 10.sp, tracking = 0.12f, maxLines = 1, softWrap = false,
                modifier = Modifier.weight(1f),
            )
            if (ac.running) {
                PercentReadout(frac, size = 12.sp)
                Spacer(Modifier.width(10.dp))
            } else {
                // re-analyse everything, sits just left of dismiss
                MicroLabel(
                    "re-analyse", color = Tok.accent, size = 9.sp, tracking = 0.1f,
                    modifier = Modifier.clickable { ac.dismiss(); onReanalyse() }.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
            MicroLabel(
                if (ac.running) "stop" else "dismiss",
                color = if (ac.running) Tok.clip else Tok.inkLow,
                size = 9.sp, tracking = 0.1f,
                modifier = Modifier.clickable { if (ac.running) ac.cancel() else ac.dismiss() }.padding(start = if (ac.running) 0.dp else 10.dp, top = 2.dp, bottom = 2.dp),
            )
        }
        if (ac.running) {
            Spacer(Modifier.height(7.dp))
            AccentBar(frac)
            Spacer(Modifier.height(5.dp))
            MicroLabel(ac.currentName, color = Tok.inkLow, size = 9.sp, tracking = 0.06f, maxLines = 1, softWrap = false)
        }
    }
}

private fun fmtDur(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

@Composable
private fun DeletedLink(count: Int, onClick: () -> Unit) {
    MicroLabel(
        "recently deleted · $count", color = Tok.inkMid, tracking = 0.12f, align = TextAlign.Center,
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp),
    )
}

@Composable
private fun DeletedDialog(items: List<DeletedTake>, onRestore: (DeletedTake) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("recently deleted", fontFamily = Grotesk) },
        text = {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                item {
                    Text(
                        "Tap a take to put it back. After ${TakesRepo.TRASH_DAYS} days it is removed for good.",
                        color = Tok.inkMid, fontFamily = Grotesk, fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp),
                    )
                }
                items(items, key = { it.path }) { d ->
                    Text(
                        d.folder, color = Tok.inkHi, fontFamily = Grotesk, fontSize = 15.sp,
                        modifier = Modifier.fillMaxWidth().clickable { onRestore(d) }.padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("close", color = Tok.accent) } },
        containerColor = Tok.bg1,
    )
}

/** Real cached envelope if present, else a deterministic seeded sprite. */
@Composable
private fun WaveThumb(env: FloatArray?, seedL: Long, modifier: Modifier) {
    Canvas(modifier) {
        val gap = 2f
        if (env != null && env.isNotEmpty()) {
            val bars = waveBars(env, 18)
            val n = bars.size
            val w = (size.width - gap * (n - 1)) / n
            for (i in 0 until n) {
                val h = max(0.04f, bars[i]) * size.height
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
