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

@Composable
internal fun TopBar(
    p: Palette,
    dark: Boolean,
    fingerDraw: Boolean,
    title: String,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    onMenuDismiss: () -> Unit,
    onOpenFile: () -> Unit,
    onOpenRecent: (String) -> Unit,
    onHelp: () -> Unit,
    onTestPart: () -> Unit,
    onEngineCheck: () -> Unit,
    onErrorLog: () -> Unit,
    onPatchNotes: () -> Unit,
    onExport: () -> Unit,
    onInsert: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onNewDesign: () -> Unit,
    printMode: Boolean,
    onPrintMode: (Boolean) -> Unit,
    sketching: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    planeMenuOpen: Boolean,
    onSketch: () -> Unit,
    onPlaneMenuDismiss: () -> Unit,
    onPlane: (SketchPlane) -> Unit,
    onFacePlane: () -> Unit,
    constructionPlanes: List<String>,
    onConstructionPlane: (String) -> Unit,
    onFinishSketch: () -> Unit,
    onFingerDraw: () -> Unit,
    onTheme: () -> Unit,
    onParameters: () -> Unit,
    onSettings: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var moreOpen by remember { mutableStateOf(false) }
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = modifier,
    ) {
        // Scrolls sideways if a narrow screen still can't fit it.
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                BarButton(p, "≡", enabled = true, onClick = onMenu)
                DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuDismiss) {
                    DropdownMenuItem(text = { Text(tx(R.string.new_design_2)) }, onClick = onNewDesign)
                    DropdownMenuItem(text = { Text(tx(R.string.open_project_step_stl)) }, onClick = onOpenFile)
                    // Recent files: the last few opened or saved, newest first.
                    app.styluscad.model.AppSettings.recent.take(5).forEach { (u, name) ->
                        DropdownMenuItem(text = { Text("   $name", maxLines = 1) }, onClick = { onOpenRecent(u) })
                    }
                    DropdownMenuItem(text = { Text(tx(R.string.insert_component_project_step)) }, onClick = onInsert)
                    DropdownMenuItem(text = { Text(tx(R.string.save_project)) }, onClick = onSave)
                    DropdownMenuItem(text = { Text(tx(R.string.save_as_2)) }, onClick = onSaveAs)
                    DropdownMenuItem(text = { Text(tx(R.string.export)) }, onClick = onExport)
                    DropdownMenuItem(text = { Text(tx(R.string.settings)) }, onClick = onSettings)
                    DropdownMenuItem(text = { Text(tx(R.string.show_test_bracket)) }, onClick = onTestPart)
                    DropdownMenuItem(text = { Text(tx(R.string.engine_check)) }, onClick = onEngineCheck)
                    DropdownMenuItem(text = { Text(tx(R.string.help)) }, onClick = onHelp)
                    DropdownMenuItem(text = { Text(tx(R.string.what_s_new)) }, onClick = onPatchNotes)
                    DropdownMenuItem(text = { Text(tx(R.string.error_log)) }, onClick = onErrorLog)
                }
            }
            // Our logo: the version made for the current background.
            if (!compact) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(if (dark) R.drawable.logo_dark else R.drawable.logo),
                    contentDescription = tx(R.string.stylus_cad),
                    modifier = Modifier.padding(start = 4.dp).size(32.dp),
                )
                Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1,
                    modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 220.dp))
                Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(p.border))
            }
            BarButton(p, "Undo", enabled = canUndo && !printMode, onClick = onUndo)
            BarButton(p, "Redo", enabled = canRedo, onClick = onRedo)
            Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(p.border))
            if (sketching) {
                BarButton(p, tx(R.string.finish_sketch), enabled = true, highlighted = true, onClick = onFinishSketch)
            } else {
                Box {
                    BarButton(p, "Sketch", enabled = true, onClick = onSketch)
                    DropdownMenu(expanded = planeMenuOpen, onDismissRequest = onPlaneMenuDismiss) {
                        SketchPlane.entries.forEach { plane ->
                            DropdownMenuItem(text = { Text(tx(R.string.sketch_on, (plane.label))) }, onClick = { onPlane(plane) })
                        }
                        DropdownMenuItem(text = { Text(tx(R.string.sketch_on_a_face_tap_it)) }, onClick = onFacePlane)
                        constructionPlanes.forEach { name ->
                            DropdownMenuItem(text = { Text(tx(R.string.sketch_on, (name))) }, onClick = { onConstructionPlane(name) })
                        }
                    }
                }
            }
            if (compact) {
                // Small screens: the rest goes in a "more" menu.
                Box {
                    BarButton(p, "⋯", enabled = true) { moreOpen = true }
                    DropdownMenu(expanded = moreOpen, onDismissRequest = { moreOpen = false }) {
                        DropdownMenuItem(text = { Text(tx(R.string.parameters)) }, onClick = { moreOpen = false; onParameters() })
                        DropdownMenuItem(text = { Text(if (fingerDraw) tx(R.string.finger_draw_on) else tx(R.string.finger_draw_off)) },
                            onClick = { moreOpen = false; onFingerDraw() })
                    }
                }
            } else {
                BarButton(p, tx(R.string.finger_draw), enabled = true, highlighted = fingerDraw, onClick = onFingerDraw)
                BarButton(p, "Parameters", enabled = true, onClick = onParameters)
            }
        }
    }
}

@Composable
internal fun BarButton(p: Palette, label: String, enabled: Boolean, highlighted: Boolean = false, onClick: () -> Unit) = WithTip(label) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .widthIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(if (highlighted) p.selectedFill else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
    ) {
        Text(shown(label), color = if (enabled) p.text else p.muted.copy(alpha = 0.5f), fontSize = 14.sp)
    }
}
