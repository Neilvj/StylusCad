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

/**
 * The main screen's state and what it does: tools, timeline, files, printing.
 * The screen (CadScreen) draws from this and calls into it; Compose redraws
 * when any of its state changes. Split out of the screen so each area can
 * be read and changed on its own.
 */
internal class CadState(val context: android.content.Context, val scope: kotlinx.coroutines.CoroutineScope, val loadError: String?) {
    val notesContext get() = context
    val dark get() = app.styluscad.model.AppSettings.dark
    var fingerDraw by mutableStateOf(false)
    var leftOpen by mutableStateOf(false)
    var rightOpen by mutableStateOf(false) // (one toolbox now; kept for older call sites)
    // The toolbox tab: Sketch, Solid or Print.
    var toolTab by mutableStateOf("Solid")
    var timelineOpen by mutableStateOf(false)
    var showChecks by mutableStateOf(false)
    // Error log: opens by itself after a crash, or from the ≡ menu.
    var logText by mutableStateOf(CrashLog.pendingReport()?.let { "CRASH" to it })
    var notes by mutableStateOf(if (PatchNotes.shouldShow(notesContext)) PatchNotes.load(notesContext).take(1).takeIf { it.isNotEmpty() }?.let { it to true } else null)
    var viewer by mutableStateOf<ModelViewer?>(null)
    var menuOpen by mutableStateOf(false)
    var modelName by mutableStateOf("Untitled")
    // The design's history; every step can be rebuilt (see feature/Timeline.kt).
    var features by mutableStateOf(emptyList<Feature>())
    // Print setup (orientation, fin settings), saved with the project.
    var printSettings by mutableStateOf(PrintSettings())
    // Rolled back: only steps before this index are applied (-1 = all of them).
    var marker by mutableStateOf(-1)
    // Timeline rebuild progress (0..1), shown with the busy message.
    var progress by mutableStateOf<Float?>(null)
    var busy by mutableStateOf<String?>(null)
    // After opening an STL: offer to make it an editable solid.
    var meshOffer by mutableStateOf(false)
    var importError by mutableStateOf<String?>(null)
    val camera = mutableStateOf<CameraState?>(null)
    val camYaw get() = camera.value?.yawDeg ?: -45.0
    val camPitch get() = camera.value?.pitchDeg ?: 35.26
    val sketcher = SketchController()
    var planeMenuOpen by mutableStateOf(false)
    var sketchCount by mutableStateOf(0)
    var extrudeCount by mutableStateOf(0)
    var designKind by mutableStateOf(DesignKind.Part)
    var bodyCount by mutableStateOf(0) // bodies in the active component
    var newDesignOpen by mutableStateOf(false)
    var parametersOpen by mutableStateOf(false)
    var helpOpen by mutableStateOf(false)
    var settingsOpen by mutableStateOf(false)
    // Components (from the C++ core) and which component each sketch belongs to.
    var components by mutableStateOf(listOf(NativeCore.ComponentInfo(1, tx(R.string.component_1), 0, true, true)))
    val sketchOwner = mutableStateMapOf<Sketch, Int>()
    var browserOpen by mutableStateOf(true)
    val joints get() = features.filterIsInstance<JointFeature>().map { it.record }
    var jointSettings by mutableStateOf<JointSettings?>(null)
    var jointError by mutableStateOf<String?>(null)
    var fitResult by mutableStateOf<String?>(null)
    val activeComponent get() = components.firstOrNull { it.active }
    suspend fun refreshComponents() {
        val list = withContext(Dispatchers.Default) { NativeCore.componentList() }
        components = list
        bodyCount = list.firstOrNull { it.active }?.bodies ?: 0
        // Sketches move with their component.
        for (s in sketcher.finished) {
            list.firstOrNull { it.id == sketchOwner[s] }?.let { s.placement = it.placement }
        }
    }
    fun componentName(id: Int) = components.firstOrNull { it.id == id }?.name ?: "?"

    fun applyPlacementFrame(componentId: Int, local: DoubleArray): DoubleArray {
        val m = components.firstOrNull { it.id == componentId }?.placement ?: NativeCore.IDENTITY
        val o = app.styluscad.sketch.applyPlacement(m, local.copyOfRange(0, 3))
        val zero = app.styluscad.sketch.applyPlacement(m, doubleArrayOf(0.0, 0.0, 0.0))
        val a = app.styluscad.sketch.applyPlacement(m, local.copyOfRange(3, 6))
        return doubleArrayOf(o[0], o[1], o[2], a[0] - zero[0], a[1] - zero[1], a[2] - zero[2])
    }

    fun sketchVisible(s: Sketch): Boolean =
        s !in sketcher.hidden && components.firstOrNull { it.id == sketchOwner[s] }?.visible != false

    // Extrude panel state: the sketch being extruded, options, preview error.
    var extrudeSketch by mutableStateOf<Sketch?>(null)
    var extrudeSettings by mutableStateOf(ExtrudeSettings())
    var extrudeError by mutableStateOf<String?>(null)
    var previewJob by mutableStateOf<Job?>(null)
    // Design undo: what the screen looked like before each design change,
    // one entry per change the C++ core can step back.
    data class DesignSnapshot(
        val name: String, val features: List<Feature>, val finished: List<Sketch>,
        val hidden: List<Sketch>, val sketches: Int, val extrudes: Int,
        val kind: DesignKind, val owners: Map<Sketch, Int>, val marker: Int,
        // Where the engine's undo history was when this was taken; undo goes back exactly there.
        val engineMark: Long,
    )
    val designHistory = mutableStateListOf<DesignSnapshot>()
    fun rememberDesign() {
        designHistory += DesignSnapshot(modelName, features, sketcher.finished.toList(),
            sketcher.hidden.toList(), sketchCount, extrudeCount, designKind, sketchOwner.toMap(), marker,
            runCatching { NativeCore.undoMark() }.getOrDefault(-1L))
        // The engine keeps 30 steps; older app snapshots couldn't be matched anyway.
        while (designHistory.size > 30) designHistory.removeAt(0)
    }
    fun nextNumber(kind: Class<out Feature>) = features.count { kind.isInstance(it) } + 1

    // Copies of imported/inserted geometry, so the timeline can rebuild them.
    val timelineDir = File(context.filesDir, "timeline").apply { mkdirs() }
    fun cleanTimelineFiles() {
        fun paths(list: List<Feature>) = list.mapNotNull { (it as? ImportFeature)?.brepPath ?: (it as? InsertFeature)?.brepPath }
        val keep = (paths(features) + designHistory.flatMap { paths(it.features) }).map { File(it).absolutePath }.toSet()
        scope.launch(Dispatchers.IO) {
            // Only files older than a minute, so one being written right now is never touched.
            val old = System.currentTimeMillis() - 60_000
            val removed = timelineDir.listFiles()?.count { f -> f.isFile && f.absolutePath !in keep && f.lastModified() < old && f.delete() } ?: 0
            if (removed > 0) CrashLog.note("Cleaned $removed unused geometry copies")
        }
    }
    fun keepBrep(componentId: Int): String? {
        val file = File(timelineDir, "g${System.nanoTime()}.brep")
        return if (NativeCore.saveComponentBrep(componentId, file.absolutePath).isEmpty()) file.absolutePath else null
    }
    var viewsMenuOpen by mutableStateOf(false)
    // Section view: display only; the design isn't changed.
    data class SectionState(val on: Boolean = false, val axis: Int = 1, val offsetText: String = "0", val flip: Boolean = false, val fresh: Boolean = true)
    var section by mutableStateOf(SectionState())
    var sectionOpen by mutableStateOf(false)
    fun applySection(s: SectionState) {
        section = s
        val offset = Values.length(s.offsetText) ?: return
        scope.launch {
            val model = withContext(Dispatchers.Default) {
                NativeCore.setSection(s.on, s.axis, offset, s.flip)
                NativeCore.currentModel()
            }
            viewer?.setModel(model, fit = false)
        }
    }

    var projectUri by mutableStateOf<Uri?>(null)
    // What the design looked like when last saved or opened; anything else is unsaved.
    var savedFeatures by mutableStateOf<List<Feature>?>(emptyList())
    var savedSketches by mutableStateOf(0)
    var savedOther by mutableStateOf<List<Any>>(emptyList())
    val autosaveDir = File(context.filesDir, "autosave").apply { mkdirs() }
    val autosaveFile get() = File(autosaveDir, "autosave.${ProjectFile.EXTENSION}")
    val autosaveInfo get() = File(autosaveDir, "autosave.txt")
    // A design left unsaved last time (crash or closed app): offered back on start.
    var restoreOffer by mutableStateOf(if (autosaveFile.exists() && autosaveInfo.exists()) autosaveInfo.readLines().let { (it.getOrNull(0) ?: "Untitled") to (it.getOrNull(1) ?: "") } else null)
    // Before New design / Open: what to do once the user has chosen about unsaved changes.
    var unsavedAsk by mutableStateOf<(() -> Unit)?>(null)
    var afterSave by mutableStateOf<(() -> Unit)?>(null)
    lateinit var saveProjectAs: androidx.activity.compose.ManagedActivityResultLauncher<String, *>
    lateinit var pickFolder: androidx.activity.compose.ManagedActivityResultLauncher<Uri?, *>
    lateinit var insertFile: androidx.activity.compose.ManagedActivityResultLauncher<Array<String>, *>
    val openUriRef = mutableStateOf<((Uri) -> Unit)?>(null)
    lateinit var openFile: androidx.activity.compose.ManagedActivityResultLauncher<Array<String>, *>
    // Export: the user picks where to save, then the core writes the file.
    var exportFormat by mutableStateOf<ExportFormat?>(null)
    // STL/OBJ: write inches instead of mm (set in the Export window).
    var exportInches by mutableStateOf(false)
    lateinit var saveFile: androidx.activity.compose.ManagedActivityResultLauncher<String, *>
    // Export: one dialog for format, name and place.
    var exportAsk by mutableStateOf<ExportFormat?>(null)
    // Save as: the same window, with the editable project format first.
    var saveAsMode by mutableStateOf(false)
    // Big models get a coarse copy for smooth orbiting (made in the background).
    var coarseJob by mutableStateOf<Job?>(null)
    // The finished design while an earlier step is being changed (0 = not editing).
    var editEndCp by mutableStateOf(0)
    // Sketch on a face: the next tap picks a flat face.
    var facePick by mutableStateOf(false)
    var extrudeEditing by mutableStateOf(-1)
    var moveOpen by mutableStateOf(false)
    var moveSettings by mutableStateOf(MoveSettings())
    var moveError by mutableStateOf<String?>(null)
    var moveJob by mutableStateOf<Job?>(null)
    var moveEditing by mutableStateOf(-1)
    val moveTargetId get() = (features.getOrNull(moveEditing) as? MoveFeature)?.componentId ?: activeComponent?.id
    var jointJob by mutableStateOf<Job?>(null)
    var toolState by mutableStateOf<ToolState?>(null)
    var toolError by mutableStateOf<String?>(null)
    var toolJob by mutableStateOf<Job?>(null)
    var revolveSketch by mutableStateOf<Sketch?>(null)
    var highlight by mutableStateOf<List<FloatArray>>(emptyList())
    var measureLine by mutableStateOf<DoubleArray?>(null)
    // Parameters changed: sketches and steps that use them are worked out again.
    var seenParams by mutableStateOf(Design.version)
    var stepMenu by mutableStateOf(-1)
    // Timeline: the step waiting for a delete confirmation, and the one being renamed.
    var confirmDelete by mutableStateOf(-1)
    var renaming by mutableStateOf(-1)
    var printMode by mutableStateOf(false)
    var printInfo by mutableStateOf<DoubleArray?>(null)
    var printError by mutableStateOf<String?>(null)
    var printPick by mutableStateOf(PrintPick.None)
    var printJob by mutableStateOf<Job?>(null)
    val tapMode get() = when {
        printMode && printPick != PrintPick.None -> "print"
        facePick -> "face"
        (jointSettings?.step ?: 0) in 1..2 -> "joint"
        toolState != null && (toolState?.tool != SolidTool.Revolve || toolState?.revolve?.axis == 2) -> "tool"
        else -> ""
    }
}
