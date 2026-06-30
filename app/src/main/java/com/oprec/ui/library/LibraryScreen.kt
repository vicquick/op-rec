package com.oprec.ui.library

import android.media.MediaPlayer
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.capture.TakeFile
import com.oprec.capture.TakesRepo
import com.oprec.ui.MicroLabel
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

@Composable
fun LibraryScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var takes by remember { mutableStateOf<List<TakeFile>>(emptyList()) }
    var reload by remember { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf<TakeFile?>(null) }
    var playingId by remember { mutableStateOf<String?>(null) }
    val player = remember { mutableStateOf<MediaPlayer?>(null) }

    LaunchedEffect(reload) {
        takes = withContext(Dispatchers.IO) { runCatching { TakesRepo.list() }.getOrDefault(emptyList()) }
    }
    DisposableEffect(Unit) {
        onDispose { runCatching { player.value?.release() }; player.value = null }
    }

    fun stopPlay() {
        runCatching { player.value?.release() }
        player.value = null
        playingId = null
    }

    fun togglePlay(t: TakeFile) {
        if (playingId == t.id) { stopPlay(); return }
        stopPlay()
        playingId = t.id
        scope.launch(Dispatchers.IO) {
            val cache = File(context.cacheDir, "preview.wav").absolutePath
            // root-copy the take into our own cache so MediaPlayer can read it
            runCatching {
                ProcessBuilder("su", "-c", "cp '/sdcard/OP-Rec/${t.id}/00_raw.wav' '$cache' && chmod 0644 '$cache'")
                    .start().waitFor()
            }
            val ok = runCatching {
                val mp = MediaPlayer()
                mp.setDataSource(cache)
                mp.prepare()
                mp.setOnCompletionListener { stopPlay() }
                mp.start()
                player.value = mp
                true
            }.getOrDefault(false)
            if (!ok) withContext(Dispatchers.Main) { stopPlay() }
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
                MicroLabel("date ▾", color = Tok.inkLow, tracking = 0.13f)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))

        if (takes.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                MicroLabel("no takes yet — record one", color = Tok.inkLow, tracking = 0.12f)
            }
        } else {
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                items(takes, key = { it.id }) { t ->
                    TakeRow(
                        t = t,
                        playing = playingId == t.id,
                        onPlay = { togglePlay(t) },
                        onRename = { renaming = t },
                        onDelete = {
                            scope.launch {
                                withContext(Dispatchers.IO) { runCatching { TakesRepo.delete(t.id) } }
                                if (playingId == t.id) stopPlay()
                                reload++
                            }
                        },
                    )
                }
                item {
                    MicroLabel(
                        "/sdcard/OP-Rec · non-destructive",
                        color = Tok.inkLow, tracking = 0.12f, align = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                    )
                }
            }
        }
    }

    renaming?.let { t ->
        RenameDialog(
            initial = t.name.ifBlank { "" },
            onDismiss = { renaming = null },
            onConfirm = { newName ->
                renaming = null
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { TakesRepo.rename(t.id, newName) } }
                    reload++
                }
            },
        )
    }
}

@Composable
private fun TakeRow(
    t: TakeFile,
    playing: Boolean,
    onPlay: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val clock = remember(t.ms) { SimpleDateFormat("HH:mm", Locale.US).format(Date(t.ms)) }
    val date = remember(t.ms) { SimpleDateFormat("MM·dd", Locale.US).format(Date(t.ms)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 13.dp), verticalAlignment = Alignment.CenterVertically) {
        // play / stop
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(if (playing) Tok.accent else Tok.bg2)
                .border(1.dp, if (playing) Tok.accent else Tok.line, CircleShape)
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) {
            if (playing) {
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
        Text(clock, fontFamily = Dseg7, fontSize = 13.sp, color = Tok.inkLow, modifier = Modifier.width(42.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                t.name.ifBlank { "untitled" },
                color = if (t.name.isBlank()) Tok.inkMid else Tok.inkHi,
                fontFamily = Grotesk, fontWeight = FontWeight.W500, fontSize = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            MicroLabel("$date · ${fmtDur(t.durSec)} · ${"%.1f".format(t.sizeBytes / 1_048_576.0)} MB", color = Tok.inkLow, size = 10.sp, tracking = 0.1f)
        }
        Spacer(Modifier.width(8.dp))
        WaveSprite(t.ms, Modifier.width(70.dp).height(26.dp))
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

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("rename take", fontFamily = Grotesk) },
        text = { OutlinedTextField(value = value, onValueChange = { value = it }, singleLine = true) },
        confirmButton = {
            TextButton(onClick = { if (value.text.isNotBlank()) onConfirm(value.text.trim()) }) { Text("save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel") } },
        containerColor = Tok.bg1,
    )
}

private fun fmtDur(sec: Int): String = "%d:%02d".format(sec / 60, sec % 60)

@Composable
private fun WaveSprite(seedL: Long, modifier: Modifier) {
    val seed = (seedL % 100000L).toInt()
    Canvas(modifier) {
        val n = 38
        var s = seed * 131 + 7
        fun rnd(): Float { s = (s * 1103515245 + 12345) and 0x7fffffff; return (s % 1000) / 1000f }
        val gap = 2f
        val w = (size.width - gap * (n - 1)) / n
        for (i in 0 until n) {
            val env = sin((i.toFloat() / n) * PI).toFloat()
            val burst = 0.5f + 0.5f * sin(i * 0.6f + seed * 1.3f)
            val h = max(0.05f, (0.18f + 0.82f * rnd() * burst) * (0.35f + 0.65f * env)) * size.height
            val x = i * (w + gap)
            drawRect(Tok.inkLow, topLeft = Offset(x, (size.height - h) / 2f), size = Size(w, h))
        }
    }
}
