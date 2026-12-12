package app.styluscad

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
import app.styluscad.ui.*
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
import app.styluscad.ui.*
import app.styluscad.CadState.DesignSnapshot
import app.styluscad.CadState.SectionState

// Print mode: fit checks, preview and print suggestions.
// Part of the main screen; see CadState.

internal fun CadState.checkFit() {
    scope.launch {
        val raw = withContext(Dispatchers.Default) { NativeCore.checkFit() }
        val lines = raw.lines().filter { it.isNotBlank() }.map { line ->
            val f = line.split('\t')
            Values.convertText(tx(R.string.and_overlap_by_mm, (f[0]), (f[1]), (app.styluscad.sketch.formatValue(f[2].toDouble()))))
        }
        fitResult = if (lines.isEmpty()) tx(R.string.no_components_overlap) else lines.joinToString("\n")
    }
}


internal fun CadState.refreshPrint(settings: PrintSettings, fit: Boolean = false) {
    printSettings = settings
    printJob?.cancel()
    printJob = scope.launch {
        delay(60)
        val wantFins = settings.supports
        val values = settings.supportValues()
        if (wantFins) busy = tx(R.string.building_support_fins)
        val result = withContext(Dispatchers.Default) {
            val info = NativeCore.printView(true, settings.rot, settings.threshold)
            val model = NativeCore.currentModel()
            val over = NativeCore.overhangVertices() to NativeCore.overhangIndices()
            var error: String? = null
            if (wantFins) {
                error = if (values == null) tx(R.string.one_of_the_fin_values_isn)
                else NativeCore.printSupports(values, settings.only.flatMap { it.toList() }.toDoubleArray()).ifEmpty { null }
            } else NativeCore.printClearSupports()
            val fins = NativeCore.supportVertices() to NativeCore.supportIndices()
            Triple(info to model, over, Triple(fins.first, fins.second, error))
        }
        busy = null
        printInfo = result.first.first
        viewer?.setModel(result.first.second, fit = fit)
        viewer?.setOverhangs(result.second.first, result.second.second)
        viewer?.setSupports(result.third.first, result.third.second)
        printError = result.third.third
    }
}


internal fun CadState.enterPrint() {
    CrashLog.note("Print section")
    if (sketcher.active || extrudeSketch != null || moveOpen || jointSettings != null || toolState != null || editEndCp != 0) {
        sketcher.message = tx(R.string.finish_what_s_open_first)
        return
    }
    if (components.none { it.bodies > 0 }) { sketcher.message = tx(R.string.there_s_no_part_to_print); return }
    toolTab = "Print"
    printMode = true
    printPick = PrintPick.None
    refreshPrint(printSettings, fit = true)
}


internal fun CadState.exitPrint() {
    printJob?.cancel()
    printMode = false
    printPick = PrintPick.None
    scope.launch {
        val model = withContext(Dispatchers.Default) {
            NativeCore.printView(false, printSettings.rot, printSettings.threshold)
            NativeCore.currentModel()
        }
        viewer?.clearPrintMeshes()
        viewer?.setModel(model, fit = true)
    }
}


internal fun CadState.onPrintTap(x: Float, y: Float) {
    val cam = camera.value ?: return
    val (origin, dir) = cam.ray(x, y)
    scope.launch {
        val sel = Selection.from(withContext(Dispatchers.Default) {
            NativeCore.select(origin, dir, cam.mmPerPixelAt(cam.target) * 12, 1)
        })
        if (sel == null || sel.ref.componentId < 0) { printError = tx(R.string.tap_the_part); return@launch }
        printError = null
        when (printPick) {
            PrintPick.FaceDown -> {
                val placement = components.firstOrNull { it.id == sel.ref.componentId }?.placement ?: NativeCore.IDENTITY
                printPick = PrintPick.None
                refreshPrint(printSettings.faceDown(app.styluscad.sketch.rotate(placement, sel.normal)), fit = true)
            }
            PrintPick.Overhangs -> refreshPrint(printSettings.copy(only = printSettings.only + sel.world, supports = true))
            PrintPick.None -> {}
        }
    }
}

