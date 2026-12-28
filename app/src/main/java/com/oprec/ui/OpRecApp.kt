package com.oprec.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.oprec.capture.TakeFile
import com.oprec.capture.WaveDb
import com.oprec.ui.master.MasterScreen
import kotlin.math.min
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.oprec.ui.library.LibraryScreen
import com.oprec.ui.record.RecordScreen
import com.oprec.ui.settings.SettingsScreen
import com.oprec.ui.theme.Tok

private enum class Screen { Record, Library, Settings }

@Composable
fun OpRecApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings = remember { AppSettings(context) }
    val waveDb = remember { WaveDb(context) }
    val pc = remember { PlaybackController(context, scope, waveDb) }
    val setStore = remember { SetStore(context) }
    val root = remember { RootAccess() }
    val cap = remember { CaptureController(context, scope, settings, waveDb, setStore, root) }
    val ac = remember { AnalysisController(scope, settings, waveDb) }
    val tc = remember { TakesController(context, scope, settings, waveDb, root) }
    val retryRoot = { cap.rescan(); tc.refresh() }
    DisposableEffect(Unit) { onDispose { pc.close(); cap.close(); ac.close() } }
    // keep the takes list hot for the whole app lifetime; refresh on record/keep + path change
    LaunchedEffect(cap.takesVersion, settings.path) { tc.refresh() }
    CaptureLoop(cap)
    var screen by remember { mutableStateOf(Screen.Record) }
    var masterTake by remember { mutableStateOf<TakeFile?>(null) }
    var playerExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(pc.current) { if (pc.current == null) playerExpanded = false }
    // back gesture unwinds the overlays, innermost first, before leaving the app
    BackHandler(enabled = playerExpanded || masterTake != null) {
        if (playerExpanded) playerExpanded = false else masterTake = null
    }
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().background(Tok.bg0)) {
            Box(Modifier.fillMaxWidth().weight(1f)) {
                val mt = masterTake
                if (mt != null) {
                    // when a device set is active, its LUFS is the master's default target
                    MasterScreen(mt, settings, pc, waveDb, defaultLufs = cap.activeSet?.lufs ?: settings.targetLufs, onBack = { masterTake = null })
                } else when (screen) {
                    Screen.Record -> RecordScreen(cap, settings, root, retryRoot)
                    Screen.Library -> LibraryScreen(settings, pc, waveDb, cap, ac, tc, root, retryRoot, onOpen = { masterTake = it })
                    Screen.Settings -> SettingsScreen(settings, setStore, cap, tc)
                }
            }
            StatusStrip(cap, pc, onExpandPlayer = { playerExpanded = true })
            BottomNav(screen) { screen = it; masterTake = null }
        }
        AnimatedVisibility(
            visible = playerExpanded && pc.current != null,
            enter = slideInVertically(tween(220)) { it } + fadeIn(tween(140)),
            exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(160)),
        ) {
            PlayerScreen(pc, onCollapse = { playerExpanded = false })
        }
    }

    cap.pendingName?.let {
        NameDialog(
            title = "name take",
            initial = "",
            confirmLabel = "keep",
            dismissLabel = "discard",
            allowBlank = true,
            onConfirm = { name -> cap.confirmKeep(name) },
            onDismiss = { cap.discard() },
        )
    }
}

@Composable
private fun CaptureLoop(cap: CaptureController) {
    LaunchedEffect(Unit) {
        var last = withFrameNanos { it }
        val introUntil = last + 480_000_000L
        while (true) {
            withFrameNanos { now ->
                val dt = min(0.05f, (now - last) / 1e9f)
                last = now
                cap.step(dt, now / 1e9f, now, introUntil)
            }
        }
    }
}

@Composable
private fun BottomNav(current: Screen, onSelect: (Screen) -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Tok.line))
        Row(Modifier.fillMaxWidth().height(58.dp).background(Tok.bg0)) {
            NavItem(Modifier.weight(1f), "rec", current == Screen.Record, onClick = { onSelect(Screen.Record) }) { tint ->
                Box(Modifier.size(11.dp).clip(CircleShape).background(tint))
            }
            NavItem(Modifier.weight(1f), "takes", current == Screen.Library, onClick = { onSelect(Screen.Library) }) { tint ->
                Column(verticalArrangement = Arrangement.spacedBy(2.5.dp)) {
                    repeat(3) { Box(Modifier.size(width = 13.dp, height = 1.5.dp).clip(RoundedCornerShape(1.dp)).background(tint)) }
                }
            }
            NavItem(Modifier.weight(1f), "set", current == Screen.Settings, onClick = { onSelect(Screen.Settings) }) { tint ->
                Column(verticalArrangement = Arrangement.spacedBy(3.5.dp)) {
                    Box(Modifier.size(width = 14.dp, height = 1.5.dp).clip(RoundedCornerShape(1.dp)).background(tint))
                    Box(Modifier.size(width = 14.dp, height = 1.5.dp).clip(RoundedCornerShape(1.dp)).background(tint))
                }
            }
        }
    }
}

@Composable
private fun NavItem(
    modifier: Modifier,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val tint = if (active) Tok.accent else Tok.inkLow
    Column(
        modifier.fillMaxSize().clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        icon(tint)
        Spacer(Modifier.height(6.dp))
        MicroLabel(label, color = tint, size = 9.sp, tracking = 0.16f)
    }
}
