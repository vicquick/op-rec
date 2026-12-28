package com.oprec.ui.settings

import androidx.compose.animation.core.animateDpAsState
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.AlertDialog
import com.oprec.ui.CompactField
import androidx.compose.material3.TextButton
import com.oprec.ui.AppSettings
import com.oprec.ui.CaptureController
import com.oprec.ui.TakesController
import com.oprec.ui.DEPTHS
import com.oprec.ui.DeviceSet
import com.oprec.ui.EditDialog
import com.oprec.ui.LUFS_STEPS
import com.oprec.ui.MicroLabel
import com.oprec.ui.NameDialog
import com.oprec.ui.PickDialog
import com.oprec.ui.RATES
import com.oprec.ui.SetStore
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok

private fun rateLbl(r: Int) = if (r % 1000 == 0) "${r / 1000}K" else "%.1fK".format(r / 1000f)
private val GAIN_STEPS = listOf(0f, 6f, 12f, 18f, 24f, 30f)

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SettingsScreen(settings: AppSettings, setStore: SetStore, cap: CaptureController, tc: TakesController, modifier: Modifier = Modifier) {
    var dialog by remember { mutableStateOf<String?>(null) }
    var editSet by remember { mutableStateOf<DeviceSet?>(null) }
    var editName by remember { mutableStateOf<DeviceSet?>(null) }
    var newSet by remember { mutableStateOf(false) }

    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 16.dp)) {
            Text("settings", color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 22.sp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Section("capture")
            PickRow("sample rate", rateLbl(settings.rate)) { dialog = "rate" }
            PickRow("bit depth", "S${settings.bits}") { dialog = "bits" }
            ValueRow("backend", cap.backendLabel)

            // section header with a small + flush top-right → new-set modal
            Row(Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                MicroLabel("device sets", color = Tok.inkLow, tracking = 0.18f)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier.size(24.dp).clip(RoundedCornerShape(7.dp)).background(Tok.bg2)
                        .border(1.dp, Tok.line, RoundedCornerShape(7.dp))
                        .clickable { newSet = true },
                    contentAlignment = Alignment.Center,
                ) {
                    // drawn cross — Text "+" sits off-center from font metrics
                    androidx.compose.foundation.Canvas(Modifier.size(9.dp)) {
                        val sw = 1.5.dp.toPx()
                        val c = size.width / 2f
                        drawLine(Tok.inkMid, androidx.compose.ui.geometry.Offset(c, 0f), androidx.compose.ui.geometry.Offset(c, size.height), sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                        drawLine(Tok.inkMid, androidx.compose.ui.geometry.Offset(0f, c), androidx.compose.ui.geometry.Offset(size.width, c), sw, cap = androidx.compose.ui.graphics.StrokeCap.Round)
                    }
                }
            }
            MicroLabel("amber = active · tap to tune · long-press to rename/delete", color = Tok.inkLow, size = 9.sp, tracking = 0.06f, modifier = Modifier.padding(bottom = 10.dp))
            // grid of 3 per row; a trailing partial row is centered at the same
            // cell width (half-weight spacers), so 2 cells sit neatly under 3
            run {
                val sets = setStore.all
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    sets.indices.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            val pad = (3 - row.size) / 2f
                            if (pad > 0f) Spacer(Modifier.weight(pad))
                            row.forEach { idx ->
                                val s = sets[idx]
                                SetChip(
                                    set = s,
                                    active = s.id == cap.activeSet?.id,
                                    modifier = Modifier.weight(1f),
                                    onTap = { editSet = s },
                                    onLong = { editName = s },
                                )
                            }
                            if (pad > 0f) Spacer(Modifier.weight(pad))
                        }
                    }
                }
            }

            Section("master defaults")
            PickRow("target loudness", "${"%.1f".format(settings.targetLufs)} LUFS") { dialog = "lufs" }
            PickRow("format", settings.format.uppercase()) { dialog = "fmt" }
            ToggleRow("store originals as flac", settings.flac) { settings.flac = !settings.flac; settings.persist() }
            ToggleRow("keep intermediates", settings.keep) { settings.keep = !settings.keep; settings.persist() }
            ToggleRow("auto-master on stop", settings.auto) { settings.auto = !settings.auto; settings.persist() }

            Section("storage")
            PickRow("path", settings.path) { dialog = "path" }
            PickRow("tidy old takes", tc.tidying ?: tc.tidyResult ?: "rename + flac") { dialog = "tidy" }

            MicroLabel(
                "OP-Rec 0.3.0 · arecord + ffmpeg",
                color = Tok.inkLow, tracking = 0.14f, align = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
            )
        }
    }

    if (newSet) {
        NewSetDialog(
            prefillName = cap.device?.name ?: "",
            prefillMatch = cap.device?.rawName ?: "",
            alsaNow = listOfNotNull(cap.device?.rawName),
            onCreate = { name, match ->
                newSet = false
                editSet = setStore.add(name, match, 0f, settings.targetLufs, settings.format)
            },
            onDismiss = { newSet = false },
        )
    }
    editSet?.let { s ->
        SetEditDialog(
            set = s,
            onSave = { gain, lufs, fmt -> setStore.update(s.id, gain, lufs, fmt); editSet = null },
            onDismiss = { editSet = null },
        )
    }
    editName?.let { s ->
        EditDialog(
            title = "device set",
            initial = s.name,
            onRename = { setStore.rename(s.id, it); editName = null },
            onDelete = { setStore.delete(s.id); editName = null },
            onDismiss = { editName = null },
            canDelete = !s.builtin,
        )
    }

    when (dialog) {
        "rate" -> PickDialog("sample rate", RATES, ::rateLbl, settings.rate, { settings.rate = it; settings.persist(); dialog = null }, { dialog = null })
        "bits" -> PickDialog("bit depth", DEPTHS, { "S$it" }, settings.bits, { settings.bits = it; settings.persist(); dialog = null }, { dialog = null })
        "lufs" -> PickDialog("target loudness", LUFS_STEPS, { "%.1f LUFS".format(it) }, settings.targetLufs, { settings.targetLufs = it; settings.persist(); dialog = null }, { dialog = null })
        "fmt" -> PickDialog("format", listOf("mp3", "flac"), { it.uppercase() }, settings.format, { settings.format = it; settings.persist(); dialog = null }, { dialog = null })
        "tidy" -> TidyDialog(settings.flac, { dialog = null; tc.tidyAll() }, { dialog = null })
        "path" -> NameDialog("storage path", settings.path, onConfirm = { settings.path = it; settings.persist(); dialog = null }, onDismiss = { dialog = null })
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SetChip(set: DeviceSet, active: Boolean, modifier: Modifier = Modifier, onTap: () -> Unit, onLong: () -> Unit) {
    Column(
        modifier.clip(RoundedCornerShape(10.dp)).background(if (active) Tok.accent else Tok.bg2)
            .border(1.dp, if (active) Tok.accent else if (!set.builtin) Tok.accentDim else Tok.line, RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onTap, onLongClick = onLong)
            .padding(horizontal = 12.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // name (may be two lines)
        set.name.split("\n").forEach { ln ->
            MicroLabel(ln, color = if (active) Tok.bg0 else Tok.inkHi, size = 11.sp, tracking = 0.08f)
        }
        Spacer(Modifier.height(3.dp))
        MicroLabel(
            "+${set.gainDb.toInt()}dB · ${"%.0f".format(set.lufs)} LUFS",
            color = if (active) Tok.bg0 else Tok.inkLow, size = 8.sp, tracking = 0.04f,
        )
    }
}

/** Tune a device set: monitor gain + master LUFS + format, all as chip rows. */
@Composable
private fun SetEditDialog(set: DeviceSet, onSave: (Float, Float, String) -> Unit, onDismiss: () -> Unit) {
    var gain by remember { mutableStateOf(set.gainDb) }
    var lufs by remember { mutableStateOf(set.lufs) }
    var fmt by remember { mutableStateOf(set.format) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(set.name.replace("\n", " "), fontFamily = Grotesk) },
        text = {
            Column {
                MicroLabel("monitor gain", color = Tok.inkMid, tracking = 0.14f)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    GAIN_STEPS.forEach { g -> ValueChip("+${g.toInt()}", g == gain) { gain = g } }
                }
                Spacer(Modifier.height(16.dp))
                MicroLabel("target loudness", color = Tok.inkMid, tracking = 0.14f)
                Spacer(Modifier.height(8.dp))
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    LUFS_STEPS.forEach { l -> ValueChip("${l.toInt()}", l == lufs) { lufs = l } }
                }
                Spacer(Modifier.height(16.dp))
                MicroLabel("format", color = Tok.inkMid, tracking = 0.14f)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ValueChip("MP3", fmt == "mp3") { fmt = "mp3" }
                    ValueChip("FLAC", fmt == "flac") { fmt = "flac" }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(gain, lufs, fmt) }) { Text("save", color = Tok.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel") } },
        containerColor = Tok.bg1,
    )
}

@Composable
private fun ValueChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.clip(RoundedCornerShape(50)).background(if (selected) Tok.accent else Tok.bg2)
            .border(1.dp, if (selected) Tok.accent else Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        MicroLabel(label, color = if (selected) Tok.bg0 else Tok.inkMid, size = 10.sp, tracking = 0.08f)
    }
}

@Composable
private fun Section(title: String) {
    MicroLabel(title, color = Tok.inkLow, tracking = 0.18f, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
}

@Composable
private fun PickRow(label: String, value: String, onTap: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onTap).padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Tok.inkHi, fontFamily = Grotesk, fontSize = 14.sp)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(value, color = Tok.accent, fontFamily = Grotesk, fontWeight = FontWeight.W500, fontSize = 13.sp)
            Spacer(Modifier.width(8.dp))
            MicroLabel("›", color = Tok.inkLow, size = 14.sp, tracking = 0f)
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
}

@Composable
private fun ValueRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Tok.inkHi, fontFamily = Grotesk, fontSize = 14.sp)
        MicroLabel(value, color = Tok.inkMid, tracking = 0.1f)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
}

@Composable
private fun ToggleRow(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Tok.inkHi, fontFamily = Grotesk, fontSize = 14.sp)
        Switch(on, onToggle)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
}

@Composable
private fun Switch(on: Boolean, onToggle: () -> Unit) {
    val x by animateDpAsState(if (on) 16.dp else 0.dp, label = "switch")
    Box(
        Modifier.width(38.dp).height(22.dp).clip(RoundedCornerShape(50))
            .background(if (on) Tok.accent else Tok.bg2)
            .border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onToggle),
    ) {
        Box(
            Modifier.padding(start = 2.dp + x, top = 2.dp).size(16.dp).clip(CircleShape)
                .background(if (on) Tok.bg0 else Tok.inkMid),
        )
    }
}

/** Create a device set: name + ALSA match token (prefilled from a connected
 *  device); gain/LUFS/format tuning opens right after in SetEditDialog. */
@Composable
private fun NewSetDialog(
    prefillName: String,
    prefillMatch: String,
    alsaNow: List<String>,
    onCreate: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(prefillName) }
    var match by remember { mutableStateOf(prefillMatch) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("new device set", fontFamily = Grotesk) },
        text = {
            Column {
                MicroLabel("name", color = Tok.inkMid, tracking = 0.14f)
                Spacer(Modifier.height(6.dp))
                CompactField(name, { name = it })
                Spacer(Modifier.height(14.dp))
                MicroLabel("device match (alsa name contains)", color = Tok.inkMid, tracking = 0.14f)
                Spacer(Modifier.height(6.dp))
                CompactField(match, { match = it })
                if (alsaNow.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    MicroLabel("seen by alsa now — tap to use", color = Tok.inkLow, size = 9.sp, tracking = 0.06f)
                    Spacer(Modifier.height(6.dp))
                    alsaNow.forEach { dev ->
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (match == dev) Tok.accentDim else Tok.bg2)
                                .border(1.dp, if (match == dev) Tok.accent else Tok.line, RoundedCornerShape(8.dp))
                                .clickable { match = dev }
                                .padding(horizontal = 12.dp, vertical = 9.dp),
                        ) {
                            MicroLabel(dev, color = if (match == dev) Tok.inkHi else Tok.inkMid, size = 10.sp, tracking = 0.06f)
                        }
                        Spacer(Modifier.height(6.dp))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onCreate(name.trim(), match.trim()) }) { Text("create") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel") } },
        containerColor = Tok.bg1,
    )
}

@Composable
private fun TidyDialog(flac: Boolean, onStart: () -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("tidy old takes", fontFamily = Grotesk) },
        text = {
            Text(
                "Takes from before version 0.3 get folders and files with their real names. " +
                    (if (flac) "Originals become FLAC, which sounds exactly the same and is smaller. " else "") +
                    "Your masters stay. OP-Rec versions before 0.3 cannot open tidied takes.",
                color = Tok.inkMid, fontFamily = Grotesk, fontSize = 14.sp,
            )
        },
        confirmButton = { TextButton(onClick = onStart) { Text("tidy", color = Tok.accent) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("cancel") } },
        containerColor = Tok.bg1,
    )
}
