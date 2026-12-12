package app.styluscad.ui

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

/**
 * The design's steps, oldest first. Tap a step for its menu: change its
 * values (or open its sketch), or delete it; later steps are rebuilt.
 * Steps that failed in the last rebuild are red.
 */
@Composable
internal fun TimelineBar(
    p: Palette,
    steps: List<Feature>,
    open: Boolean,
    onToggle: () -> Unit,
    menuIndex: Int,
    onStep: (Int) -> Unit,
    onDismissMenu: () -> Unit,
    onEdit: (Int) -> Unit,
    onDelete: (Int) -> Unit,
    marker: Int,
    onRollBack: (Int) -> Unit,
    onRollForward: () -> Unit,
    onSuppress: (Int) -> Unit,
    onRename: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val failed = Color(0xFFE5534B)
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(if (open) 14.dp else 22.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = modifier,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = if (open) 8.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.clickable(onClickLabel = "Timeline", onClick = onToggle).padding(4.dp)) {
                Text(if (open) tx(R.string.timeline) else tx(R.string.timeline_2), color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            if (open) {
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    steps.forEachIndexed { i, step ->
                        // The rollback marker sits before the first step that's waiting.
                        if (i == marker) {
                            Box(Modifier.clip(RoundedCornerShape(8.dp)).background(p.accent).padding(horizontal = 6.dp, vertical = 8.dp)) {
                                Text("▌", color = Color.White, fontSize = 12.sp)
                            }
                        }
                        val last = i == steps.lastIndex
                        val bad = step.error != null
                        val waiting = marker in 0..i
                        val off = step.suppressed
                        Box {
                            Box(
                                Modifier.clip(RoundedCornerShape(8.dp))
                                    .background(if (last) p.selectedFill else p.background)
                                    .border(1.dp, if (bad) failed else if (last) p.accent else p.border, RoundedCornerShape(8.dp))
                                    .clickable { onStep(i) }
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    step.shownLabel, fontSize = 12.sp,
                                    color = when { bad && !waiting -> failed; waiting || off -> p.muted; else -> p.text },
                                    textDecoration = if (off) androidx.compose.ui.text.style.TextDecoration.LineThrough else null,
                                )
                            }
                            DropdownMenu(expanded = menuIndex == i, onDismissRequest = onDismissMenu) {
                                step.error?.let { DropdownMenuItem(text = { Text(engineText(it) ?: it, color = failed, fontSize = 13.sp) }, onClick = onDismissMenu) }
                                when {
                                    step is SketchFeature -> DropdownMenuItem(text = { Text(tx(R.string.edit_sketch)) }, onClick = { onEdit(i) })
                                    step.editable -> DropdownMenuItem(text = { Text(tx(R.string.edit_values)) }, onClick = { onEdit(i) })
                                }
                                DropdownMenuItem(text = { Text(if (off) tx(R.string.switch_back_on) else tx(R.string.switch_off_suppress)) }, onClick = { onSuppress(i) })
                                DropdownMenuItem(text = { Text(tx(R.string.roll_back_to_here)) }, onClick = { onRollBack(i) })
                                DropdownMenuItem(text = { Text(tx(R.string.rename_2)) }, onClick = { onRename(i) })
                                DropdownMenuItem(text = { Text(tx(R.string.delete_step)) }, onClick = { onDelete(i) })
                            }
                        }
                    }
                    if (marker >= 0) {
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp)).background(p.accent).clickable(onClick = onRollForward)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) { Text(tx(R.string.roll_forward), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                    }
                }
            } else {
                steps.takeLast(12).forEachIndexed { i, step ->
                    val last = i == steps.takeLast(12).lastIndex
                    Box(Modifier.size(8.dp).clip(CircleShape).background(
                        if (step.error != null) failed else if (last) p.accent else p.muted))
                }
                Text(if (steps.size == 1) tx(R.string.n_1_step) else "${steps.size} steps", color = p.muted, fontSize = 12.sp,
                    modifier = Modifier.clickable(onClick = onToggle))
            }
        }
    }
}
