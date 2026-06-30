package com.oprec.ui.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.model.Take
import com.oprec.model.sampleTakes
import com.oprec.ui.MicroLabel
import com.oprec.ui.theme.Dseg7
import com.oprec.ui.theme.Grotesk
import com.oprec.ui.theme.Tok
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

@Composable
fun LibraryScreen(modifier: Modifier = Modifier) {
    Column(modifier.fillMaxSize()) {
        // header
        Column(
            Modifier.fillMaxWidth()
                .padding(start = 22.dp, end = 22.dp, top = 26.dp, bottom = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                Column {
                    Text("takes", color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 22.sp)
                    Spacer(Modifier.height(8.dp))
                    MicroLabel("${sampleTakes.size} takes · 2.4 GB", tracking = 0.13f)
                }
                MicroLabel("date ▾", color = Tok.inkLow, tracking = 0.13f)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
            items(sampleTakes) { t -> TakeRow(t) }
            item {
                MicroLabel(
                    "/sdcard/OP-Rec · non-destructive",
                    color = Tok.inkLow, tracking = 0.12f,
                    align = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 20.dp),
                )
            }
        }
    }
}

@Composable
private fun TakeRow(t: Take) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // play
        Box(
            Modifier.size(30.dp).clip(CircleShape).background(Tok.bg2)
                .border(1.dp, Tok.line, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(10.dp)) {
                val p = androidx.compose.ui.graphics.Path().apply {
                    moveTo(size.width * 0.2f, 0f)
                    lineTo(size.width, size.height / 2f)
                    lineTo(size.width * 0.2f, size.height)
                    close()
                }
                drawPath(p, Tok.inkMid)
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(t.idStr, fontFamily = Dseg7, fontSize = 13.sp, color = Tok.inkLow, modifier = Modifier.width(30.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.width(74.dp)) {
            Text(t.name, color = Tok.inkHi, fontFamily = Grotesk, fontWeight = FontWeight.W500, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            MicroLabel(t.date, color = Tok.inkLow, size = 10.sp, tracking = 0.1f)
        }
        Spacer(Modifier.width(10.dp))
        WaveSprite(t.seed, Modifier.weight(1f).height(30.dp))
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(t.dur, fontFamily = Dseg7, fontSize = 12.sp, color = Tok.inkMid)
            Spacer(Modifier.height(4.dp))
            LufsBadge(t)
        }
    }
}

@Composable
private fun LufsBadge(t: Take) {
    val mastered = t.mastered
    Box(
        Modifier.clip(RoundedCornerShape(3.dp))
            .border(1.dp, if (mastered) Tok.line else Color.Transparent, RoundedCornerShape(3.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
    ) {
        Text(
            if (mastered) "${"%.1f".format(t.lufs)} LUFS" else "RAW",
            color = if (mastered) Tok.accent else Tok.inkLow,
            fontFamily = Grotesk, fontWeight = FontWeight.W600, fontSize = 9.sp,
        )
    }
}

/** Deterministic static waveform sprite (seeded), TE ledger style. */
@Composable
private fun WaveSprite(seed: Int, modifier: Modifier) {
    Canvas(modifier) {
        val n = 40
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
