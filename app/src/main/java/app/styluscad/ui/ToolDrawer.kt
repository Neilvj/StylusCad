package app.styluscad.ui

import app.styluscad.scaledWidth
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.system.Os
import android.system.OsConstants
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.styluscad.feature.PatchNotes
import app.styluscad.feature.PatchNotesDialog
import app.styluscad.feature.AddComponentFeature
import app.styluscad.feature.BrowserPanel
import app.styluscad.feature.DeleteComponentFeature
import app.styluscad.feature.EdgeFeature
import app.styluscad.feature.ExtrudeFeature
import app.styluscad.feature.Feature
import app.styluscad.feature.HoleFeature
import app.styluscad.feature.ImportFeature
import app.styluscad.feature.InsertFeature
import app.styluscad.feature.JointFeature
import app.styluscad.feature.MoveFeature
import app.styluscad.feature.PatternFeature
import app.styluscad.feature.RevolveFeature
import app.styluscad.feature.LoftFeature
import app.styluscad.feature.SweepFeature
import app.styluscad.feature.MirrorFeature
import app.styluscad.feature.Selection
import app.styluscad.feature.ShellFeature
import app.styluscad.feature.SketchFeature
import app.styluscad.feature.SolidTool
import app.styluscad.feature.TestPartFeature
import app.styluscad.feature.Timeline
import app.styluscad.feature.ToolField
import app.styluscad.feature.ToolPanel
import app.styluscad.feature.ToolState
import app.styluscad.feature.encode
import app.styluscad.feature.WithTip
import app.styluscad.feature.PrintPanel
import app.styluscad.feature.PrintPick
import app.styluscad.feature.PrintSettings
import app.styluscad.feature.CombineFeature
import app.styluscad.feature.DraftFeature
import app.styluscad.feature.Frames
import app.styluscad.feature.PlaneFeature
import app.styluscad.feature.PressPullFeature
import app.styluscad.feature.Ref
import app.styluscad.feature.SplitFeature
import app.styluscad.feature.SectionValueBox
import app.styluscad.feature.ParametersDialog
import app.styluscad.feature.SettingsDialog
import app.styluscad.model.Design
import app.styluscad.model.Values
import app.styluscad.sketch.SketchToolOptions
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import app.styluscad.feature.DesignKind
import app.styluscad.feature.ExportFormat
import app.styluscad.feature.allowedOperations
import app.styluscad.feature.ExtrudeOp
import app.styluscad.feature.ExtrudePanel
import app.styluscad.feature.JointKind
import app.styluscad.feature.JointMarkers
import app.styluscad.feature.JointPanel
import app.styluscad.feature.JointRecord
import app.styluscad.feature.JointSettings
import app.styluscad.feature.MovePanel
import app.styluscad.feature.PickHit
import app.styluscad.feature.MoveSettings
import app.styluscad.feature.ProjectData
import app.styluscad.feature.ProjectFile
import app.styluscad.feature.Exporter
import app.styluscad.feature.ExtrudeSettings
import app.styluscad.sketch.Sketch
import app.styluscad.sketch.SketchColors
import app.styluscad.sketch.padInput
import app.styluscad.sketch.profileData
import app.styluscad.sketch.SketchController
import app.styluscad.sketch.SketchOverlay
import app.styluscad.sketch.SketchPlane
import app.styluscad.sketch.SketchTool
import app.styluscad.viewport.CameraState
import app.styluscad.viewport.NavigatorColors
import app.styluscad.viewport.StandardView
import app.styluscad.viewport.ViewStep
import app.styluscad.viewport.ModelViewer
import app.styluscad.viewport.ViewNavigator
import com.google.android.filament.Filament
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlinx.coroutines.withContext
import app.styluscad.*

@Composable
internal fun EdgeHandle(p: Palette, arrow: String, description: String, leftEdge: Boolean, onClick: () -> Unit) {
    val shape = if (leftEdge) RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
    else RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 32.dp, height = 120.dp)
            .clip(shape)
            .background(p.panel)
            .border(1.dp, p.border, shape)
            .semantics { contentDescription = description }
            .clickable(onClickLabel = description, onClick = onClick),
    ) {
        Text(arrow, color = p.muted, fontSize = 20.sp)
    }
}

@Composable
internal fun ToolDrawer(
    p: Palette,
    tabs: List<String>,
    tab: String,
    onTab: (String) -> Unit,
    groups: List<Pair<String, List<String>>>,
    enabled: Set<String>,
    selected: String?,
    note: String,
    onSelect: (String) -> Unit,
    compact: Boolean = false,
    onClose: () -> Unit,
) {
    // One group open at a time; the one holding the current tool starts open.
    var open by remember(tab) { mutableStateOf(groups.firstOrNull { selected in it.second }?.first ?: groups.firstOrNull()?.first ?: "") }
    LaunchedEffect(selected) { groups.firstOrNull { selected in it.second }?.let { open = it.first } }
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
      Row(Modifier.height(IntrinsicSize.Min)) {
        // Tab rail: × on top, then Sketch, Solid, Print stacked vertically.
        Column(
            Modifier.scaledWidth(if (compact) 46.dp else 62.dp).fillMaxHeight().background(p.selectedFill.copy(alpha = 0.35f)).padding(if (compact) 2.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Close", onClick = onClose),
            ) { Text("×", color = p.muted, fontSize = 18.sp) }
            tabs.forEach { t ->
                val on = t == tab
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().heightIn(min = if (compact) 52.dp else 48.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (on) p.panel else Color.Transparent)
                        .then(if (on) Modifier.border(1.dp, p.accent, RoundedCornerShape(8.dp)) else Modifier)
                        .semantics { contentDescription = "$t tools" }
                        .clickable { onTab(t) },
                ) {
                    if (compact) {
                        // Phones: a symbol with a small name under it.
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(when (t) { "Sketch" -> "✎"; "Solid" -> "◼"; else -> "⎙" }, color = if (on) p.accent else p.muted, fontSize = 18.sp)
                            Text(shown(t), color = if (on) p.accent else p.muted, fontSize = 9.sp, maxLines = 1)
                        }
                    } else {
                        Text(shown(t), color = if (on) p.accent else p.muted, fontSize = 12.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(p.border))
        // Scrolls when the list is taller than the screen.
        Column(Modifier.scaledWidth(if (compact) 116.dp else 136.dp).verticalScroll(rememberScrollState()).padding(if (compact) 4.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            groups.forEach { (group, tools) ->
                val single = tools.size == 1
                val expanded = open == group && !single
                val current = tools.firstOrNull { it == selected }
                // Group header: ☰ name ▸ (a one-tool group is just the tool).
                if (single) {
                    ToolRow(p, tools[0], tools[0] in enabled, tools[0] == selected, indent = false) { onSelect(tools[0]) }
                } else {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (current != null && !expanded) p.selectedFill else Color.Transparent)
                            .clickable { open = if (expanded) "" else group }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("☰", color = p.muted, fontSize = 13.sp)
                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                            Text(shown(group), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            if (current != null && !expanded) Text(current, color = p.accent, fontSize = 10.sp)
                        }
                        Text(if (expanded) "▾" else "▸", color = p.muted, fontSize = 12.sp)
                    }
                }
                if (expanded) tools.forEach { tool ->
                    ToolRow(p, tool, tool in enabled, tool == selected, indent = true) { onSelect(tool) }
                }
            }
            Text(tx(R.string.long_press_a_tool_for_help, (note)), color = p.muted, fontSize = 10.sp, modifier = Modifier.padding(4.dp))
        }
        }
    }
}

/** One tool in a drawer; long-press (or hover the pen) for what it does. */
@Composable
internal fun ToolRow(p: Palette, tool: String, on: Boolean, isSelected: Boolean, indent: Boolean, onClick: () -> Unit) = WithTip(tool) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) p.selectedFill else Color.Transparent)
            .clickable(enabled = on, onClick = onClick)
            .padding(start = if (indent) 22.dp else 6.dp),
    ) {
        Text(shown(tool), color = if (on) p.text else p.muted.copy(alpha = 0.6f), fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
    }
}
