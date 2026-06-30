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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.MicroLabel
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok

@Composable
fun SettingsScreen(modifier: Modifier = Modifier) {
    var keep by remember { mutableStateOf(true) }
    var auto by remember { mutableStateOf(false) }
    Column(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 16.dp)) {
            Text("settings", color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 22.sp)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)) {
            Section("capture")
            ValueRow("sample rate", "44.1K", mono = true)
            ValueRow("bit depth", "S32", mono = true)
            ValueRow("backend", "ROOT · ALSA")
            Section("master defaults")
            ValueRow("target loudness", "-9.0 LUFS", mono = true)
            ToggleRow("keep intermediates", keep) { keep = !keep }
            ToggleRow("auto-master on stop", auto) { auto = !auto }
            Section("storage")
            ValueRow("path", "/sdcard/OP-Rec")
            ValueRow("used", "2.4 GB", mono = true)
            MicroLabel(
                "OP-Rec 0.1 · path a · tinycap + ffmpeg",
                color = Tok.inkLow, tracking = 0.14f,
                align = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = 26.dp),
            )
        }
    }
}

@Composable
private fun Section(title: String) {
    MicroLabel(title, color = Tok.inkLow, tracking = 0.18f, modifier = Modifier.padding(top = 20.dp, bottom = 6.dp))
}

@Composable
private fun ValueRow(label: String, value: String, mono: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Tok.inkHi, fontFamily = Grotesk, fontSize = 14.sp)
        if (mono) Text(value, fontFamily = Dseg7, fontSize = 13.sp, color = Tok.inkMid)
        else MicroLabel(value, color = Tok.inkMid, tracking = 0.1f)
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
fun Switch(on: Boolean, onToggle: () -> Unit) {
    val x by animateDpAsState(if (on) 16.dp else 0.dp, label = "switch")
    Box(
        Modifier
            .width(38.dp).height(22.dp)
            .clip(RoundedCornerShape(50))
            .background(if (on) Tok.accent else Tok.bg2)
            .border(1.dp, Tok.line, RoundedCornerShape(50))
            .clickable(onClick = onToggle),
    ) {
        Box(
            Modifier
                .padding(start = 2.dp + x, top = 2.dp)
                .size(16.dp).clip(CircleShape)
                .background(if (on) Tok.bg0 else Tok.inkMid),
        )
    }
}
