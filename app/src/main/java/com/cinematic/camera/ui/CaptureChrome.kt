package com.cinematic.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.cinematic.camera.capture.CaptureState
import com.cinematic.camera.capture.Pipeline
import com.cinematic.camera.capture.Take

internal val Chrome = Ink.copy(alpha = .86f)
internal val CardShape = RoundedCornerShape(12.dp)

@Composable
internal fun CaptureDock(
    state: CaptureState, landscape: Boolean, hasCamera: Boolean,
    onMode: (Boolean) -> Unit, onCapture: () -> Unit, onFlip: () -> Unit, onPro: () -> Unit,
    review: @Composable () -> Unit,
) {
    val shutter: @Composable () -> Unit = {
        RecordKey(state.busy, state.busy == Take.RECORDING ||
            (!state.active && state.ready && !state.recovering), onCapture, state.photoMode)
    }
    val flip: @Composable () -> Unit = {
        if (hasCamera && !state.active && state.lenses.size > 1) {
            IconKey(ToolIcon.FLIP, "Switch camera", enabled = state.ready, action = onFlip)
        }
    }
    val pro: @Composable () -> Unit = {
        TextButton(onClick = onPro, enabled = !state.active || state.busy == Take.RECORDING,
            modifier = Modifier.sizeIn(minWidth = 48.dp, minHeight = 48.dp)
                .semantics { contentDescription = "Pro controls" },
            contentPadding = PaddingValues(horizontal = 6.dp)) {
            Text("Pro", color = if (!state.active || state.busy == Take.RECORDING) Paper else Muted)
        }
    }
    if (landscape) {
        Box(Modifier.width(168.dp).fillMaxHeight().background(Ink), contentAlignment = Alignment.Center) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CaptureModeSwitch(state, onMode)
                shutter()
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) { review() }
                    pro()
                    Box(Modifier.width(48.dp), contentAlignment = Alignment.Center) { flip() }
                }
            }
        }
    } else {
        Column(Modifier.widthIn(max = 384.dp).fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.width(52.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    CaptureModeSwitch(state, onMode, Modifier.widthIn(max = 168.dp))
                }
                Box(Modifier.width(52.dp), contentAlignment = Alignment.Center) { pro() }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 80.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.align(Alignment.CenterStart)) { review() }
                shutter()
                Box(Modifier.align(Alignment.CenterEnd)) { flip() }
            }
        }
    }
}

@Composable
private fun CaptureModeSwitch(state: CaptureState, select: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(true to "Photo", false to "Video").forEach { (photo, label) ->
            val selected = state.photoMode == photo
            Box(Modifier.weight(1f).heightIn(min = 48.dp).clip(InstrumentShape)
                .background(if (selected) Selected else Ink)
                .selectable(selected, enabled = !state.active, role = Role.RadioButton, onClick = { select(photo) })
                .padding(horizontal = 4.dp, vertical = 4.dp), contentAlignment = Alignment.Center) {
                val color = if (selected) Amber else if (state.active) Muted else Secondary
                Text(label, color = color, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
internal fun ProControls(state: CaptureState, remoteActive: Boolean, open: (Drawer) -> Unit, openLab: () -> Unit) {
    Column {
        listOf(Drawer.EXPOSURE, Drawer.FOCUS, Drawer.WB).forEach { item ->
            ProControlRow(item.label) { open(item) }
        }
        if (!state.active) {
            if (!state.photoMode) {
                ProControlRow(Drawer.LOOKS.label) { open(Drawer.LOOKS) }
                if (!state.profile.hdr) {
                    ProControlRow(Drawer.COLORIST.label) { open(Drawer.COLORIST) }
                    ProControlRow("Look Lab", openLab)
                }
            }
            ProControlRow(if (state.photoMode) "Photo format" else Drawer.OUTPUT.label) { open(Drawer.OUTPUT) }
            ProControlRow(Drawer.LENS.label) { open(Drawer.LENS) }
        }
        ProControlRow(Drawer.MONITOR.label) { open(Drawer.MONITOR) }
        ProControlRow(Drawer.AUDIO.label) { open(Drawer.AUDIO) }
        if (remoteActive) ProControlRow(Drawer.REMOTE.label) { open(Drawer.REMOTE) }
        if (!state.active) {
            ProControlRow(Drawer.SETTINGS.label) { open(Drawer.SETTINGS) }
            ProControlRow(Drawer.MEDIA.label) { open(Drawer.MEDIA) }
        }
    }
}

@Composable
private fun ProControlRow(label: String, action: () -> Unit) {
    Text(label, Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .clickable(role = Role.Button, onClick = action).wrapContentHeight(Alignment.CenterVertically)
        .padding(horizontal = 8.dp, vertical = 6.dp), style = MaterialTheme.typography.bodyLarge)
    HorizontalDivider(color = Rule)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CaptureReadouts(state: CaptureState, look: String, hidden: Set<String>) {
    val values = listOf(
        "RES" to if (state.photoMode) (if (state.rawPhoto) "DNG" else "JPEG") else state.format?.label,
        "FPS" to if (state.photoMode) "Still" else state.fps?.let { "$it target" } ?: "Auto",
        "CODEC" to if (state.photoMode) (if (state.rawPhoto) "RAW" else "JPEG") else state.profile.label,
        "LUT" to if (state.photoMode || state.pipeline == Pipeline.DIRECT) "Off" else look,
        "LENS" to state.lens?.label,
        "STAB" to if (state.stabilization && !state.photoMode) "On" else "Off",
        "ISO" to state.sensor.iso?.toString(),
        "SHUTTER" to state.sensor.shutter.shutterLabel(),
        "WB" to state.sensor.awb?.let(::wbLabel),
        "FOCUS" to state.sensor.focus?.let { "%.2f D".format(it) },
        "EV" to state.controls.ev?.let { "%+.1f".format(state.ev * state.controls.evStep) },
    ).filter { (label, value) -> label !in hidden && value != null }
    if (values.isNotEmpty()) {
        Section("Camera readouts")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            values.forEach { (label, value) -> Hint("$label $value", Secondary) }
        }
    }
}

@Composable
internal fun LibraryNav(panel: Drawer, onCamera: () -> Unit, onLab: () -> Unit, onLooks: () -> Unit, onMedia: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).clip(CardShape)
        .background(Panel).border(1.dp, Rule, CardShape).selectableGroup()) {
        LibraryTab("Camera", ToolIcon.CAMERA, false, Modifier.weight(1f), onCamera)
        LibraryTab("Look Lab", ToolIcon.TOOLS, false, Modifier.weight(1f), onLab)
        LibraryTab("Looks", ToolIcon.LOOK, panel == Drawer.LOOKS, Modifier.weight(1f), onLooks)
        LibraryTab("Media", ToolIcon.LIBRARY, panel == Drawer.MEDIA || panel == Drawer.VIDEO_REVIEW, Modifier.weight(1f), onMedia)
    }
}

@Composable
private fun LibraryTab(label: String, icon: ToolIcon, active: Boolean, modifier: Modifier, action: () -> Unit) {
    val tone = if (active) Amber else Secondary
    Column(modifier.heightIn(min = 56.dp).background(if (active) Selected else Panel)
        .selectable(active, role = Role.Tab, onClick = action).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally) {
        ToolGlyph(icon, tone)
        Hint(label, tone)
    }
}
