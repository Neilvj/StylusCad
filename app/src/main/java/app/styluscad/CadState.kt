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
    // Everything else saved in the project: units, grid, parameters, print setup, hidden sketches.
    fun otherSettings(): List<Any> = listOf(app.styluscad.model.Design.unit, app.styluscad.model.Design.gridSnap,
        app.styluscad.model.Design.gridStep, app.styluscad.model.Design.parameters.toList(), printSettings,
        sketcher.hidden.toSet(), modelName)
    var savedOther by mutableStateOf<List<Any>>(emptyList())
    fun isDirty() = features != savedFeatures || sketcher.finished.size != savedSketches ||
        (savedOther.isNotEmpty() && otherSettings() != savedOther)
    fun markClean() {
        savedFeatures = features; savedSketches = sketcher.finished.size; savedOther = otherSettings()
        cleanTimelineFiles()
    }
    val autosaveDir = File(context.filesDir, "autosave").apply { mkdirs() }
    val autosaveFile get() = File(autosaveDir, "autosave.${ProjectFile.EXTENSION}")
    val autosaveInfo get() = File(autosaveDir, "autosave.txt")
    fun dropAutosave() { autosaveFile.delete(); autosaveInfo.delete() }
    // A design left unsaved last time (crash or closed app): offered back on start.
    var restoreOffer by mutableStateOf(if (autosaveFile.exists() && autosaveInfo.exists()) autosaveInfo.readLines().let { (it.getOrNull(0) ?: "Untitled") to (it.getOrNull(1) ?: "") } else null)
    // Before New design / Open: what to do once the user has chosen about unsaved changes.
    var unsavedAsk by mutableStateOf<(() -> Unit)?>(null)
    var afterSave by mutableStateOf<(() -> Unit)?>(null)
    fun guardUnsaved(action: () -> Unit) {
        if (isDirty() && (features.isNotEmpty() || sketcher.finished.isNotEmpty())) unsavedAsk = action else action()
    }

    fun openProject(uri: Uri, name: String, restored: Boolean = false) {
        busy = tx(R.string.opening, (name))
        scope.launch {
            val (error, data) = withContext(Dispatchers.IO) { ProjectFile.load(context, uri) }
            val model = if (data != null) withContext(Dispatchers.Default) { NativeCore.currentModel() } else null
            busy = null
            if (data == null || model == null) { importError = error; return@launch }
            rememberDesign()
            sketcher.clearAll()
            sketcher.finished.addAll(data.sketches)
            sketcher.hidden.addAll(data.hidden)
            sketchOwner.clear(); sketchOwner.putAll(data.owners)
            designKind = data.kind
            modelName = name.substringBeforeLast('.')
            features = data.features
            marker = data.marker
            data.print?.let { printSettings = it }
            if (data.rebuildFailed) sketcher.message = tx(R.string.the_timeline_couldn_t_be_rebuilt)
            sketchCount = data.sketchCount
            extrudeCount = data.extrudeCount
            refreshComponents()
            viewer?.setModel(model)
            projectUri = uri
            if (restored) {
                // Back from the autosave: still unsaved, and Save asks where.
                projectUri = null
                savedFeatures = null
                sketcher.message = tx(R.string.your_unsaved_design_is_back_save)
            } else {
                markClean()
                dropAutosave()
            }
        }
    }

    fun projectData() = ProjectData(
            name = modelName, kind = designKind, timeline = features.map { it.label },
            sketches = sketcher.finished.toList(), hidden = sketcher.hidden.toSet(),
            owners = sketchOwner.toMap(), joints = joints, sketchCount = sketchCount, extrudeCount = extrudeCount,
            features = features, marker = marker, print = printSettings,
        )

    fun saveProjectTo(uri: Uri, where: String? = null) {
        val data = ProjectData(
            name = modelName, kind = designKind, timeline = features.map { it.label },
            sketches = sketcher.finished.toList(), hidden = sketcher.hidden.toSet(),
            owners = sketchOwner.toMap(), joints = joints, sketchCount = sketchCount, extrudeCount = extrudeCount,
            features = features, marker = marker, print = printSettings,
        )
        busy = tx(R.string.saving)
        scope.launch {
            val error = withContext(Dispatchers.IO) { ProjectFile.save(context, uri, data) }
            busy = null
            if (error.isEmpty()) {
                projectUri = uri
                displayName(context, uri)?.let { modelName = it.substringBeforeLast('.') }
                sketcher.message = where?.let { tx(R.string.saved_to, (it)) } ?: tx(R.string.saved)
                app.styluscad.model.AppSettings.addRecent(uri.toString(), displayName(context, uri) ?: "$modelName.${ProjectFile.EXTENSION}")
                if (data.features == features) markClean()
                dropAutosave()
                afterSave?.let { afterSave = null; it() }
            } else {
                afterSave = null
                importError = error
                // A file made just for this save is removed again, so no empty file is left behind.
                if (where != null) withContext(Dispatchers.IO) { app.styluscad.model.AppSettings.deleteFile(context, uri) }
            }
        }
    }

    lateinit var saveProjectAs: androidx.activity.compose.ManagedActivityResultLauncher<String, *>
    lateinit var pickFolder: androidx.activity.compose.ManagedActivityResultLauncher<Uri?, *>
    fun saveProject(askWhere: Boolean) {
        menuOpen = false
        if (sketcher.active) { afterSave = null; sketcher.message = tx(R.string.finish_the_sketch_before_saving); return }
        val target = projectUri
        val base = modelName.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Design" }
        if (target != null && !askWhere) saveProjectTo(target)
        else if (!askWhere) scope.launch {
            // First save: straight into the save location (Settings), or ask where if that isn't possible.
            val made = withContext(Dispatchers.IO) { app.styluscad.model.AppSettings.createFile(context, "$base.${ProjectFile.EXTENSION}") }
            if (made != null) saveProjectTo(made, app.styluscad.model.AppSettings.saveLocationLabel()) else saveProjectAs.launch("$base.${ProjectFile.EXTENSION}")
        }
        else saveProjectAs.launch("$base.${ProjectFile.EXTENSION}")
    }

    lateinit var insertFile: androidx.activity.compose.ManagedActivityResultLauncher<Array<String>, *>
    val openUriRef = mutableStateOf<((Uri) -> Unit)?>(null)
    lateinit var openFile: androidx.activity.compose.ManagedActivityResultLauncher<Array<String>, *>
    fun openUri(uri: Uri) {
        if (loadError != null) return
        val name = displayName(context, uri) ?: run { sketcher.message = tx(R.string.that_file_can_t_be_reached); app.styluscad.model.AppSettings.forgetRecent(uri.toString()); return }
        app.styluscad.model.AppSettings.addRecent(uri.toString(), name)
        val ext0 = name.substringAfterLast('.', "").lowercase()
        if (ext0 == "dxf") {
            // A 2D drawing goes into a sketch: the open one, or a new one on XY.
            val text = runCatching { context.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.ISO_8859_1) } }.getOrNull()
                ?: run { importError = tx(R.string.file_couldnt_be_opened); return }
            if (!sketcher.active) {
                sketcher.start(SketchPlane.XY, activeComponent?.placement ?: NativeCore.IDENTITY)
                viewer?.showView(SketchPlane.XY.view)
                leftOpen = true; toolTab = "Sketch"
            }
            sketcher.importDxf(text)
            viewer?.fitView()
            CrashLog.note("Import DXF: $name")
            return
        }
        // A project, by its ending or (if a file app renamed it) by what's inside: a zip with project.json.
        val looksLikeProject = ext0 == ProjectFile.EXTENSION || (ext0 !in setOf("step", "stp", "stl", "obj", "3mf", "brep", "iges", "igs") &&
            runCatching {
                context.contentResolver.openInputStream(uri)?.use { java.util.zip.ZipInputStream(it).use { z ->
                    generateSequence { z.nextEntry }.take(50).any { e -> e.name == "project.json" }
                } } == true
            }.getOrDefault(false))
        if (looksLikeProject) {
            CrashLog.note("Open project: $name")
            openProject(uri, name)
            return
        }
        busy = tx(R.string.opening, (name))
        scope.launch {
            var importedStep: ImportFeature? = null
            val result = withContext(Dispatchers.IO) {
                val ext = name.substringAfterLast('.', "").lowercase()
                val copy = File(context.cacheDir, "import.$ext")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    copy.outputStream().use { input.copyTo(it) }
                }
                val before = NativeCore.checkpoint()
                val error = NativeCore.loadModelFile(copy.absolutePath)
                copy.delete()
                if (error.isEmpty()) {
                    // Keep a copy of a solid import so the timeline can rebuild from it.
                    val kept = if (!NativeCore.designIsMeshOnly()) NativeCore.componentList().firstOrNull()?.let { keepBrep(it.id) } else null
                    importedStep = kept?.let { ImportFeature(name.substringBeforeLast('.'), it, before) }
                    null to NativeCore.currentModel()
                } else error to null
            }
            busy = null
            val model = result.second
            if (model != null) {
                rememberDesign()
                sketcher.clearAll(); sketchOwner.clear()
                refreshComponents()
                viewer?.setModel(model)
                modelName = name
                features = listOfNotNull(importedStep)
                marker = -1
                projectUri = null
                markClean()
                dropAutosave()
                if (NativeCore.designIsMeshOnly()) meshOffer = true
            } else {
                importError = result.first
            }
        }
    }
    fun meshToSolid() {
        meshOffer = false
        busy = tx(R.string.making_a_solid)
        scope.launch {
            val (error, step) = withContext(Dispatchers.Default) {
                val before = NativeCore.checkpoint()
                val e = NativeCore.meshToSolid()
                val kept = if (e.isEmpty()) NativeCore.componentList().firstOrNull()?.let { keepBrep(it.id) } else null
                e to kept?.let { ImportFeature(modelName.substringBeforeLast('.'), it, before) }
            }
            busy = null
            if (error.isEmpty()) {
                rememberDesign()
                features = listOfNotNull(step)
                refreshComponents()
                withContext(Dispatchers.Default) { NativeCore.currentModel() }?.let { viewer?.setModel(it, fit = false) }
                sketcher.message = tx(R.string.the_mesh_is_now_a_solid)
                CrashLog.note("Mesh to solid")
            } else importError = error
        }
    }
    // Export: the user picks where to save, then the core writes the file.
    var exportFormat by mutableStateOf<ExportFormat?>(null)
    // STL/OBJ: write inches instead of mm (set in the Export window).
    var exportInches by mutableStateOf(false)
    fun dxfSketch(): Sketch? = sketcher.sketch ?: sketcher.finished.lastOrNull { sketchVisible(it) }
    fun exportTo(format: ExportFormat, uri: Uri, where: String? = null) {
        busy = tx(R.string.exporting, (format.label))
        val dxf = if (format == ExportFormat.Dxf) dxfSketch()?.let { app.styluscad.sketch.Dxf.export(it) } else null
        val inches = exportInches
        scope.launch {
            val error = withContext(Dispatchers.IO) { Exporter.export(context, format, uri, inches, dxf) }
            busy = null
            if (error.isEmpty()) {
                sketcher.message = if (where != null) tx(R.string.exported_to, displayName(context, uri) ?: format.label, where)
                    else tx(R.string.exported, displayName(context, uri) ?: format.label)
            } else {
                importError = error
                if (where != null) withContext(Dispatchers.IO) { app.styluscad.model.AppSettings.deleteFile(context, uri) }
            }
        }
    }
    lateinit var saveFile: androidx.activity.compose.ManagedActivityResultLauncher<String, *>
    // Export: one dialog for format, name and place.
    var exportAsk by mutableStateOf<ExportFormat?>(null)
    // Save as: the same window, with the editable project format first.
    var saveAsMode by mutableStateOf(false)
    fun startExport(format: ExportFormat? = null) {
        menuOpen = false
        saveAsMode = false
        exportAsk = format ?: ExportFormat.entries.firstOrNull { it.name == app.styluscad.model.LastValues.number("export:format", "") }
            ?: ExportFormat.Step
    }
    fun doExport(format: ExportFormat, name: String, choosePlace: Boolean) {
        exportAsk = null
        app.styluscad.model.LastValues.keepText("export:format", format.name)
        val file = "$name.${format.extension}"
        if (choosePlace) { exportFormat = format; saveFile.launch(file); return }
        scope.launch {
            val made = withContext(Dispatchers.IO) { app.styluscad.model.AppSettings.createFile(context, file) }
            if (made != null) exportTo(format, made, app.styluscad.model.AppSettings.saveLocationLabel()) else { exportFormat = format; saveFile.launch(file) }
        }
    }

    // Big models get a coarse copy for smooth orbiting (made in the background).
    var coarseJob by mutableStateOf<Job?>(null)
    // The finished design while an earlier step is being changed (0 = not editing).
    var editEndCp by mutableStateOf(0)
    suspend fun addStep(f: Feature, fit: Boolean = false): String {
        val result = withContext(Dispatchers.Default) {
            val cp = NativeCore.checkpoint()
            val error = f.apply(true)
            Triple(error, cp, if (error.isEmpty()) NativeCore.currentModel() else null)
        }
        val model = result.third ?: return result.first
        rememberDesign()
        val added = f.withState(result.second, null)
        if (marker >= 0) {
            // Rolled back: the new step goes in at the marker; later steps wait to be rolled forward.
            features = features.take(marker) + added + features.drop(marker)
            marker += 1
        } else {
            features = features + added
        }
        refreshComponents()
        viewer?.clearCutTool()
        viewer?.setModel(model, fit = fit)
        if (modelName == "Untitled") modelName = "Design"
        return ""
    }

    suspend fun rebuild(list: List<Feature>, from: Int, startCheckpoint: Int, backToEnd: Boolean, remember: Boolean = true) {
        val keep = components
        val activeId = activeComponent?.id
        val endCp = editEndCp
        busy = tx(R.string.rebuilding_the_timeline)
        progress = 0f
        val until = if (marker >= 0) marker.coerceAtMost(list.size) else list.size
        val result = withContext(Dispatchers.Default) {
            if (backToEnd && endCp > 0) NativeCore.restoreCheckpoint(endCp)
            NativeCore.beginBatch()
            val rebuilt = try {
                Timeline.replay(list, from, startCheckpoint, until) { done, total ->
                    busy = tx(R.string.rebuilding_the_timeline_step_of, ((done + 1).coerceAtMost(total)), (total))
                    progress = if (total > 0) done.toFloat() / total else 1f
                }
            } finally { NativeCore.endBatch() }
            // Names, visibility and the active component aren't steps: keep them.
            val now = NativeCore.componentList()
            for (c in now) keep.firstOrNull { it.id == c.id }?.let { old ->
                if (old.name != c.name) NativeCore.renameComponent(c.id, old.name)
                if (old.visible != c.visible) NativeCore.setComponentVisible(c.id, old.visible)
            }
            if (activeId != null && now.any { it.id == activeId }) NativeCore.setActiveComponent(activeId)
            NativeCore.showCommittedDesign()
            rebuilt to NativeCore.currentModel()
        }
        busy = null
        progress = null
        editEndCp = 0
        if (remember) rememberDesign()
        features = result.first
        refreshComponents()
        viewer?.clearCutTool()
        viewer?.setModel(result.second, fit = false)
        val failed = result.first.count { it.error != null }
        sketcher.message = if (failed > 0) tx(R.string.step_s_failed_after_the_change, (failed)) else tx(R.string.timeline_updated)
    }

    suspend fun rollBackTo(index: Int): Boolean {
        val f = features.getOrNull(index) ?: return false
        val result = withContext(Dispatchers.Default) {
            val end = NativeCore.checkpoint()
            if (f.checkpoint > 0 && NativeCore.restoreCheckpoint(f.checkpoint)) end to NativeCore.currentModel() else null
        }
        if (result == null) {
            sketcher.message = tx(R.string.this_step_can_t_be_changed)
            return false
        }
        editEndCp = result.first
        refreshComponents()
        viewer?.setModel(result.second, fit = false)
        return true
    }

    fun cancelEdit() {
        val end = editEndCp
        editEndCp = 0
        scope.launch {
            val model = withContext(Dispatchers.Default) {
                if (end > 0) NativeCore.restoreCheckpoint(end)
                NativeCore.showCommittedDesign()
                NativeCore.currentModel()
            }
            viewer?.clearCutTool()
            viewer?.setModel(model, fit = false)
            refreshComponents()
        }
    }

    fun replaceSketch(f: Feature, old: Sketch, new: Sketch): Feature = when {
        f is SketchFeature && f.sketch === old -> f.copy(sketch = new)
        f is ExtrudeFeature && f.sketch === old -> f.copy(sketch = new)
        f is RevolveFeature && f.sketch === old -> f.copy(sketch = new)
        f is SweepFeature && (f.sketch === old || f.path === old) ->
            f.copy(sketch = if (f.sketch === old) new else f.sketch, path = if (f.path === old) new else f.path).carry(f)
        f is LoftFeature && old in f.sections -> f.copy(sections = f.sections.map { if (it === old) new else it }).carry(f)
        else -> f
    }

    fun startSketch(plane: SketchPlane) {
        planeMenuOpen = false
        sketcher.start(plane, activeComponent?.placement ?: NativeCore.IDENTITY)
        viewer?.showView(plane.view)
        leftOpen = true; toolTab = "Sketch"
    }

    // Sketch on a face: the next tap picks a flat face.
    var facePick by mutableStateOf(false)
    fun onFaceTap(x: Float, y: Float) {
        val cam = camera.value ?: return
        val (origin, dir) = cam.ray(x, y)
        scope.launch {
            val sel = Selection.from(withContext(Dispatchers.Default) {
                NativeCore.select(origin, dir, cam.mmPerPixelAt(cam.target) * 12, 1)
            })
            if (sel == null) { sketcher.message = tx(R.string.tap_a_flat_face_of_a); return@launch }
            if (!sel.planar) { sketcher.message = tx(R.string.that_face_is_curved_sketches_need); return@launch }
            facePick = false
            withContext(Dispatchers.Default) { NativeCore.setActiveComponent(sel.ref.componentId) }
            refreshComponents()
            val placement = components.firstOrNull { it.id == sel.ref.componentId }?.placement ?: NativeCore.IDENTITY
            sketcher.start(sel.frame, tx(R.string.a_face), placement)
            viewer?.lookFrom(app.styluscad.sketch.rotate(placement, sel.normal))
            leftOpen = true; toolTab = "Sketch"
        }
    }

    fun finishSketch() {
        CrashLog.note("Finish sketch")
        val original = sketcher.editOf
        val done = sketcher.finish()
        toolTab = "Solid"
        if (original != null) {
            // A changed sketch: swap it in and rebuild from it.
            val updated = done ?: return
            rememberDesign()
            val i = sketcher.finished.indexOf(original)
            if (i >= 0) sketcher.finished[i] = updated
            if (sketcher.hidden.remove(original)) sketcher.hidden += updated
            sketchOwner[original]?.let { sketchOwner.remove(original); sketchOwner[updated] = it }
            val list = features.map { replaceSketch(it, original, updated) }
            val index = list.indexOfFirst { it is SketchFeature && it.sketch === updated }
            if (index >= 0) scope.launch {
                NativeCore.beginBatch(); NativeCore.endBatch() // pairs with the snapshot above
                rebuild(list, index, list[index].checkpoint, backToEnd = false, remember = false)
            } else {
                features = list
            }
            return
        }
        if (done != null) {
            val owner = activeComponent?.id ?: 1
            sketchOwner[done] = owner
            sketchCount += 1
            val cp = NativeCore.checkpoint()
            NativeCore.beginBatch(); NativeCore.endBatch() // a sketch is one undo step too
            rememberDesign()
            features = features + SketchFeature(done, owner, sketchCount, cp)
        }
    }

    var extrudeEditing by mutableStateOf(-1)
    fun previewExtrude(settings: ExtrudeSettings) {
        val sketch = extrudeSketch ?: return
        previewJob?.cancel()
        previewJob = scope.launch {
            delay(150) // wait for typing to pause
            val distance = settings.absoluteDistance
            val (profile, _) = sketch.profileData()
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.extrudeOn(sketch.frame, profile, distance, settings.offset, settings.symmetric,
                    settings.effectiveFlip, settings.operation.code, false)
                val tool = if (error.isEmpty() && settings.operation == ExtrudeOp.Cut) {
                    NativeCore.cutToolVertices() to NativeCore.cutToolIndices()
                } else null
                Triple(error, if (error.isEmpty()) NativeCore.currentModel() else null, tool)
            }
            extrudeError = result.first.ifEmpty { null }
            result.second?.let { viewer?.setModel(it, fit = false) }
            // Cut: show the removed volume see-through orange.
            val tool = result.third
            if (tool != null) viewer?.setCutTool(tool.first, tool.second) else viewer?.clearCutTool()
        }
    }

    fun startExtrude() {
        // The newest usable sketch of the active component.
        val sketch = sketcher.finished.lastOrNull { sketchVisible(it) && sketchOwner[it] == activeComponent?.id } ?: run {
            sketcher.message = tx(R.string.the_active_component_has_no_sketch)
            return
        }
        if (sketch.profileData().second == 0) {
            sketcher.message = tx(R.string.this_sketch_has_no_closed_shapes)
            return
        }
        rightOpen = false; leftOpen = false
        extrudeSketch = sketch
        extrudeEditing = -1
        val ops = allowedOperations(designKind, bodyCount)
        extrudeSettings = ExtrudeSettings(operation = if (ExtrudeOp.Join in ops) ExtrudeOp.Join else ops.first(),
            distanceText = app.styluscad.model.LastValues.length("extrude:distance", "10"))
        extrudeError = null
        previewExtrude(extrudeSettings)
    }

    fun cancelExtrude() {
        previewJob?.cancel()
        viewer?.clearCutTool()
        extrudeSketch = null
        if (extrudeEditing >= 0) { extrudeEditing = -1; cancelEdit(); return }
        scope.launch {
            val model = withContext(Dispatchers.Default) {
                NativeCore.showCommittedDesign()
                NativeCore.currentModel()
            }
            viewer?.setModel(model, fit = false)
        }
    }

    fun commitExtrude() {
        val sketch = extrudeSketch ?: return
        val settings = extrudeSettings
        if (settings.distance == null || settings.absoluteDistance == 0.0) { extrudeError = tx(R.string.type_a_distance_other_than_zero); return }
        if (!settings.offsetValid) {
            extrudeError = tx(R.string.the_start_offset_isn_t_a); return
        }
        previewJob?.cancel()
        val editing = extrudeEditing
        scope.launch {
            if (editing >= 0) {
                val old = features[editing] as ExtrudeFeature
                rebuild(features.toMutableList().also { it[editing] = old.copy(settings = settings.stored()).carry(old) }, editing, old.checkpoint, backToEnd = true)
            } else {
                val owner = sketchOwner[sketch] ?: activeComponent?.id ?: 1
                val error = addStep(ExtrudeFeature(sketch, owner, settings.stored(), extrudeCount + 1))
                if (error.isNotEmpty()) { extrudeError = error; return@launch }
                app.styluscad.model.LastValues.keepLength("extrude:distance", settings.distanceText)
                extrudeCount += 1
                sketcher.hidden += sketch
            }
            extrudeEditing = -1
            extrudeSketch = null
        }
    }

    var moveOpen by mutableStateOf(false)
    var moveSettings by mutableStateOf(MoveSettings())
    var moveError by mutableStateOf<String?>(null)
    var moveJob by mutableStateOf<Job?>(null)
    var moveEditing by mutableStateOf(-1)
    val moveTargetId get() = (features.getOrNull(moveEditing) as? MoveFeature)?.componentId ?: activeComponent?.id
    fun previewMove(settings: MoveSettings) {
        val id = moveTargetId ?: return
        moveJob?.cancel()
        moveJob = scope.launch {
            delay(150)
            if (!settings.valid) return@launch
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.moveComponent(id, settings.dx, settings.dy, settings.dz, settings.axis, settings.angle, false)
                error to (if (error.isEmpty()) NativeCore.currentModel() else null)
            }
            moveError = result.first.ifEmpty { null }
            result.second?.let { viewer?.setModel(it, fit = false) }
        }
    }

    fun cancelMove() {
        moveJob?.cancel()
        moveOpen = false
        if (moveEditing >= 0) { moveEditing = -1; cancelEdit(); return }
        scope.launch {
            val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
            viewer?.setModel(model, fit = false)
        }
    }

    fun commitMove() {
        val id = moveTargetId ?: return
        val settings = moveSettings
        if (!settings.valid) { moveError = tx(R.string.one_of_the_values_isn_t); return }
        moveJob?.cancel()
        val editing = moveEditing
        scope.launch {
            if (editing >= 0) {
                val old = features[editing] as MoveFeature
                rebuild(features.toMutableList().also { it[editing] = old.copy(settings = settings.stored()).carry(old) }, editing, old.checkpoint, backToEnd = true)
            } else {
                val error = addStep(MoveFeature(id, componentName(id), settings.stored()))
                if (error.isNotEmpty()) { moveError = error; return@launch }
            }
            moveEditing = -1
            moveOpen = false
        }
    }

    fun startMove() {
        rightOpen = false; leftOpen = false
        moveSettings = MoveSettings()
        moveError = null
        moveEditing = -1
        moveOpen = true
    }

    var jointJob by mutableStateOf<Job?>(null)
    fun previewJoint(settings: JointSettings) {
        val moving = settings.moving ?: return
        val fixed = settings.fixed ?: return
        jointJob?.cancel()
        jointJob = scope.launch {
            delay(120)
            val value = settings.value ?: return@launch
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.joint(moving.componentId, moving.local, fixed.componentId, fixed.local,
                    settings.kind.code, settings.flip, value, false)
                error to (if (error.isEmpty()) NativeCore.currentModel() else null)
            }
            jointError = result.first.ifEmpty { null }
            result.second?.let { viewer?.setModel(it, fit = false) }
        }
    }

    fun onJointTap(x: Float, y: Float) {
        val settings = jointSettings ?: return
        val cam = camera.value ?: return
        val (origin, dir) = cam.ray(x, y)
        val tolerance = cam.mmPerPixelAt(cam.target) * 24
        scope.launch {
            val hit = PickHit.from(withContext(Dispatchers.Default) { NativeCore.pick(origin, dir, tolerance) })
            if (hit == null) { jointError = tx(R.string.tap_on_a_part); return@launch }
            jointError = null
            when (settings.step) {
                1 -> jointSettings = settings.copy(moving = hit, step = 2)
                2 -> if (hit.componentId == settings.moving?.componentId) {
                    jointError = tx(R.string.tap_a_spot_on_a_different)
                } else {
                    val next = settings.copy(fixed = hit, step = 3)
                    jointSettings = next
                    previewJoint(next)
                }
            }
        }
    }

    fun startJoint() {
        rightOpen = false; leftOpen = false
        jointError = null
        jointSettings = JointSettings()
    }

    fun editJointStep(featureIndex: Int) {
        val j = (features.getOrNull(featureIndex) as? JointFeature)?.record ?: return
        scope.launch {
            if (!rollBackTo(featureIndex)) return@launch
            jointError = null
            val settings = JointSettings(
                step = 3,
                moving = PickHit(j.movingId, 0, applyPlacementFrame(j.movingId, j.movingFrame), j.movingFrame),
                fixed = PickHit(j.fixedId, 0, applyPlacementFrame(j.fixedId, j.fixedFrame), j.fixedFrame),
                kind = j.kind, flip = j.flip, editing = featureIndex,
                valueText = if (j.kind.unit == "mm") Values.fmtLength(j.value) else app.styluscad.sketch.formatValue(j.value),
            )
            jointSettings = settings
            previewJoint(settings)
        }
    }

    fun editJoint(index: Int) {
        val featureIndex = features.withIndex().filter { it.value is JointFeature }.getOrNull(index)?.index ?: return
        editJointStep(featureIndex)
    }

    fun cancelJoint() {
        jointJob?.cancel()
        val settings = jointSettings
        jointSettings = null
        if (settings != null && settings.editing >= 0) { cancelEdit(); return }
        if (settings?.step == 3) scope.launch {
            val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
            viewer?.setModel(model, fit = false)
        }
    }

    fun commitJoint() {
        val settings = jointSettings ?: return
        val moving = settings.moving ?: return
        val fixed = settings.fixed ?: return
        val value = settings.value ?: run { jointError = tx(R.string.the_value_isn_t_a_number); return }
        jointJob?.cancel()
        scope.launch {
            val record = JointRecord(settings.kind, moving.componentId, moving.local, fixed.componentId, fixed.local, settings.flip, value)
            val editing = settings.editing
            if (editing >= 0 && features.getOrNull(editing) is JointFeature) {
                val old = features[editing] as JointFeature
                rebuild(features.toMutableList().also { it[editing] = old.copy(record = record).carry(old) }, editing, old.checkpoint, backToEnd = true)
            } else {
                val error = addStep(JointFeature(record, componentName(moving.componentId)))
                if (error.isNotEmpty()) { jointError = error; return@launch }
            }
            jointSettings = null
        }
    }

    var toolState by mutableStateOf<ToolState?>(null)
    var toolError by mutableStateOf<String?>(null)
    var toolJob by mutableStateOf<Job?>(null)
    var revolveSketch by mutableStateOf<Sketch?>(null)
    var highlight by mutableStateOf<List<FloatArray>>(emptyList())
    var measureLine by mutableStateOf<DoubleArray?>(null)
    fun toolFeature(t: ToolState): Feature? {
        val old = features.getOrNull(t.editing)
        fun number(kind: Class<out Feature>) = when (old) {
            is RevolveFeature -> old.number; is EdgeFeature -> old.number; is ShellFeature -> old.number
            is HoleFeature -> old.number; is PatternFeature -> old.number; else -> nextNumber(kind)
        }
        return when (t.tool) {
            SolidTool.Revolve -> {
                val sketch = revolveSketch ?: return null
                RevolveFeature(sketch, sketchOwner[sketch] ?: t.componentId, t.revolve.copy(angleText = t.fields[0].text),
                    number(RevolveFeature::class.java))
            }
            SolidTool.Fillet, SolidTool.Chamfer -> {
                if (t.refs.isEmpty()) return null
                t.value(0) ?: return null
                EdgeFeature(t.tool == SolidTool.Chamfer, t.componentId, t.refs, t.stored(0), number(EdgeFeature::class.java))
            }
            SolidTool.Shell -> {
                if (t.componentId == 0) return null
                t.value(0) ?: return null
                ShellFeature(t.componentId, t.refs, t.stored(0), number(ShellFeature::class.java))
            }
            SolidTool.Hole -> {
                val frame = t.holeFrame ?: return null
                val through = t.option("Depth") == tx(R.string.through_all)
                val bore = t.option("Type") == "Counterbore"
                for (i in listOfNotNull(0, if (through) null else 1, if (bore) 2 else null, if (bore) 3 else null)) t.value(i) ?: return null
                HoleFeature(t.componentId, frame, t.stored(0), if (through) "" else t.stored(1),
                    if (bore) t.stored(2) else "", if (bore) t.stored(3) else "", number(HoleFeature::class.java))
            }
            SolidTool.Pattern -> {
                val body = t.refs.firstOrNull() ?: return null
                PatternFeature(t.componentId, body, t.option("Type") == "Round", listOf("X", "Y", "Z").indexOf(t.option("Axis")).coerceAtLeast(0),
                    t.also { it.value(0) ?: return null; it.value(1) ?: return null }.stored(0), t.stored(1), t.option("Result") == "Join", number(PatternFeature::class.java))
            }
            SolidTool.Measure -> null
            SolidTool.Combine -> {
                val target = t.target ?: return null
                if (t.refs.isEmpty()) return null
                CombineFeature(target.componentId, target.point, t.refs, listOf("Join", "Cut", "Intersect").indexOf(t.option("Operation")).coerceAtLeast(0),
                    t.option("Tools") == "Keep", (old as? CombineFeature)?.number ?: nextNumber(CombineFeature::class.java))
            }
            SolidTool.PressPull -> {
                val face = t.refs.firstOrNull() ?: return null
                t.value(0) ?: return null
                PressPullFeature(t.componentId, face, t.stored(0), (old as? PressPullFeature)?.number ?: nextNumber(PressPullFeature::class.java))
            }
            SolidTool.Draft -> {
                if (t.refs.isEmpty()) return null
                t.value(0) ?: return null
                DraftFeature(t.componentId, t.refs, listOf("X", "Y", "Z").indexOf(t.option("Pull")).coerceAtLeast(0), t.stored(0),
                    (old as? DraftFeature)?.number ?: nextNumber(DraftFeature::class.java))
            }
            SolidTool.Split -> {
                val body = t.refs.firstOrNull() ?: return null
                val base = t.option("Plane")
                val number = (old as? SplitFeature)?.number ?: nextNumber(SplitFeature::class.java)
                if (base in listOf("XY", "XZ", "YZ")) {
                    t.value(0) ?: return null
                    SplitFeature(t.componentId, body, base, t.stored(0), null, number)
                } else {
                    val plane = features.filterIsInstance<PlaneFeature>().firstOrNull { it.label == base } ?: return null
                    val f = plane.frame() ?: return null
                    val from = components.firstOrNull { it.id == plane.componentId }?.placement ?: NativeCore.IDENTITY
                    val to = components.firstOrNull { it.id == t.componentId }?.placement ?: NativeCore.IDENTITY
                    SplitFeature(t.componentId, body, base, "0", Frames.moved(f, from, to), number)
                }
            }
            SolidTool.Mirror -> {
                val body = t.refs.firstOrNull() ?: return null
                val base = t.option("Plane")
                val join = t.option("Result") == "Join"
                val number = (old as? MirrorFeature)?.number ?: nextNumber(MirrorFeature::class.java)
                if (base in listOf("XY", "XZ", "YZ")) {
                    t.value(0) ?: return null
                    MirrorFeature(t.componentId, body, base, t.stored(0), null, join, number)
                } else {
                    val plane = features.filterIsInstance<PlaneFeature>().firstOrNull { it.label == base } ?: return null
                    val f = plane.frame() ?: return null
                    val from = components.firstOrNull { it.id == plane.componentId }?.placement ?: NativeCore.IDENTITY
                    val to = components.firstOrNull { it.id == t.componentId }?.placement ?: NativeCore.IDENTITY
                    MirrorFeature(t.componentId, body, base, "0", Frames.moved(f, from, to), join, number)
                }
            }
            SolidTool.Sweep -> {
                if (t.sketches.size < 2 || t.pathPiece < 0) return null
                val op = ExtrudeOp.entries.firstOrNull { it.label == t.option("Result") } ?: ExtrudeOp.NewBody
                SweepFeature(t.sketches[0], t.sketches[1], t.pathPiece, sketchOwner[t.sketches[0]] ?: t.componentId, op,
                    (old as? SweepFeature)?.number ?: nextNumber(SweepFeature::class.java))
            }
            SolidTool.Loft -> {
                if (t.sketches.size < 2) return null
                val op = ExtrudeOp.entries.firstOrNull { it.label == t.option("Result") } ?: ExtrudeOp.NewBody
                LoftFeature(t.sketches, sketchOwner[t.sketches[0]] ?: t.componentId, op,
                    (old as? LoftFeature)?.number ?: nextNumber(LoftFeature::class.java))
            }
            SolidTool.Plane -> {
                val base = t.option("Base")
                val frame = if (base == "Face") t.planeBase ?: return null else Frames.standard(base) ?: return null
                t.value(0) ?: return null; t.value(1) ?: return null
                PlaneFeature(t.componentId, base, frame, t.stored(0), t.stored(1), (old as? PlaneFeature)?.number ?: nextNumber(PlaneFeature::class.java))
            }
        }
    }

    fun refreshHighlight(t: ToolState?) {
        scope.launch {
            val refs = t?.refs.orEmpty() + listOfNotNull(t?.target)
            val outlines = withContext(Dispatchers.Default) { refs.map { NativeCore.refOutline(it.encode()) } }
            highlight = outlines
            if (t?.tool == SolidTool.Measure && refs.isNotEmpty()) {
                val data = refs.encode()
                val (text, line) = withContext(Dispatchers.Default) { NativeCore.measureText(data) to NativeCore.measureLine(data) }
                measureLine = if (line[0] != 0.0) line.copyOfRange(1, 7) else null
                toolState = toolState?.copy(measureText = Values.convertText(text))
            } else {
                measureLine = null
            }
        }
    }

    fun previewTool(t: ToolState) {
        toolJob?.cancel()
        toolJob = scope.launch {
            delay(150)
            val f = toolFeature(t)
            val result = withContext(Dispatchers.Default) {
                if (f == null) { NativeCore.showCommittedDesign(); "" to NativeCore.currentModel() } else {
                    val error = f.apply(false)
                    error to (if (error.isEmpty()) NativeCore.currentModel() else null)
                }
            }
            toolError = result.first.ifEmpty { null }
            result.second?.let { viewer?.setModel(it, fit = false) }
            if (f is RevolveFeature && f.settings.operation == ExtrudeOp.Cut && result.first.isEmpty()) {
                val tool = withContext(Dispatchers.Default) { NativeCore.cutToolVertices() to NativeCore.cutToolIndices() }
                viewer?.setCutTool(tool.first, tool.second)
            } else viewer?.clearCutTool()
        }
    }

    fun changeTool(t: ToolState) {
        val refsChanged = t.refs != toolState?.refs || t.target != toolState?.target
        toolState = t
        if (refsChanged) refreshHighlight(t)
        if (t.tool != SolidTool.Measure) previewTool(t)
    }

    fun startTool(tool: SolidTool) {
        CrashLog.note("Solid tool: ${tool.label}")
        rightOpen = false; leftOpen = false
        toolError = null
        val id = activeComponent?.id ?: 1
        if (tool == SolidTool.Revolve) {
            val sketch = sketcher.finished.lastOrNull { sketchVisible(it) && sketchOwner[it] == id } ?: run {
                sketcher.message = tx(R.string.the_active_component_has_no_sketch_2)
                return
            }
            if (sketch.profileData().second == 0) { sketcher.message = tx(R.string.this_sketch_has_no_closed_shapes_2); return }
            revolveSketch = sketch
            val ops = allowedOperations(designKind, bodyCount)
            val t = ToolState.start(tool, id)
            changeTool(t.copy(revolve = t.revolve.copy(operation = if (ExtrudeOp.Join in ops) ExtrudeOp.Join else ops.first())))
            return
        }
        // Shell works on the active component straight away (no taps = closed hollow).
        val t = ToolState.start(tool, if (tool == SolidTool.Shell || tool == SolidTool.Plane) id else 0)
            .copy(planeNames = features.filterIsInstance<PlaneFeature>().map { it.label })
        highlight = emptyList(); measureLine = null
        if (tool == SolidTool.Shell || tool == SolidTool.Plane) changeTool(t) else toolState = t
    }

    fun closeTool() {
        val t = toolState
        toolJob?.cancel()
        toolState = null
        highlight = emptyList(); measureLine = null
        viewer?.clearCutTool()
        if (t != null && t.editing >= 0) { cancelEdit(); return }
        scope.launch {
            val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
            viewer?.setModel(model, fit = false)
        }
    }

    fun commitTool() {
        val t = toolState ?: return
        val f = toolFeature(t) ?: run { toolError = t.prompt ?: tx(R.string.something_is_missing); return }
        toolJob?.cancel()
        scope.launch {
            if (t.editing >= 0) {
                rebuild(features.toMutableList().also { it[t.editing] = f.carry(features[t.editing]) }, t.editing, features[t.editing].checkpoint, backToEnd = true)
            } else {
                val error = addStep(f)
                if (error.isNotEmpty()) { toolError = error; return@launch }
                ToolState.remember(t)
                if (f is RevolveFeature) sketcher.hidden += f.sketch
                if (f is SweepFeature) { sketcher.hidden += f.sketch; sketcher.hidden += f.path }
                if (f is LoftFeature) sketcher.hidden += f.sections
            }
            toolState = null
            highlight = emptyList()
        }
    }

    fun sketchPieceAt(x: Float, y: Float): Pair<Sketch, app.styluscad.sketch.SketchEntity>? {
        val cam = camera.value ?: return null
        var best: Pair<Sketch, app.styluscad.sketch.SketchEntity>? = null
        var bestDist = 30f
        for (s in sketcher.finished.filter { sketchVisible(it) }) for (e in s.entities) {
            val pts = when (e) {
                is app.styluscad.sketch.SketchEntity.Line -> listOf(doubleArrayOf(e.start.x, e.start.y), doubleArrayOf(e.end.x, e.end.y))
                is app.styluscad.sketch.SketchEntity.Circle -> (0..24).map { k -> val a = 2 * Math.PI * k / 24
                    doubleArrayOf(e.center.x + e.radius * kotlin.math.cos(a), e.center.y + e.radius * kotlin.math.sin(a)) }
                is app.styluscad.sketch.SketchEntity.Arc -> (0..16).map { e.pointAt(it / 16.0) }
                is app.styluscad.sketch.SketchEntity.Spline -> e.sample(4)
            }.mapNotNull { cam.project(s.toWorld(it[0], it[1])) }
            for (k in 0 until pts.size - 1) {
                val a = pts[k]; val b = pts[k + 1]
                val dx = b[0] - a[0]; val dy = b[1] - a[1]
                val len2 = (dx * dx + dy * dy).coerceAtLeast(1f)
                val tt = (((x - a[0]) * dx + (y - a[1]) * dy) / len2).coerceIn(0f, 1f)
                val d = kotlin.math.hypot(x - (a[0] + dx * tt), y - (a[1] + dy * tt))
                if (d < bestDist) { bestDist = d; best = s to e }
            }
        }
        return best
    }

    fun sketchLineAt(s: Sketch, x: Float, y: Float): DoubleArray? {
        val cam = camera.value ?: return null
        var best: app.styluscad.sketch.SketchEntity.Line? = null
        var bestDist = 30f
        for (e in s.entities.filterIsInstance<app.styluscad.sketch.SketchEntity.Line>()) {
            val a = cam.project(s.toWorld(e.start.x, e.start.y)) ?: continue
            val b = cam.project(s.toWorld(e.end.x, e.end.y)) ?: continue
            val dx = b[0] - a[0]; val dy = b[1] - a[1]
            val len2 = (dx * dx + dy * dy).coerceAtLeast(1f)
            val t = (((x - a[0]) * dx + (y - a[1]) * dy) / len2).coerceIn(0f, 1f)
            val d = kotlin.math.hypot(x - (a[0] + dx * t), y - (a[1] + dy * t))
            if (d < bestDist) { bestDist = d; best = e }
        }
        return best?.let { doubleArrayOf(it.start.x, it.start.y, it.end.x, it.end.y) }
    }

    fun onToolTap(x: Float, y: Float) {
        val t = toolState ?: return
        val cam = camera.value ?: return
        if (t.tool == SolidTool.Revolve) {
            val s = revolveSketch ?: return
            val line = sketchLineAt(s, x, y) ?: run { toolError = tx(R.string.tap_closer_to_a_line_of); return }
            changeTool(t.copy(revolve = t.revolve.copy(axis = 2, line = line)))
            return
        }
        if (t.tool == SolidTool.Sweep || t.tool == SolidTool.Loft) {
            val (s, piece) = sketchPieceAt(x, y) ?: run { toolError = tx(R.string.tap_on_a_sketch_s_lines); return }
            toolError = null
            if (t.tool == SolidTool.Loft) {
                if (s.profileData().second == 0) { toolError = tx(R.string.has_no_closed_shape_to_loft, (s.label)); return }
                val list = if (s in t.sketches) t.sketches - s else t.sketches + s
                changeTool(t.copy(sketches = list))
            } else when {
                t.sketches.isEmpty() || t.sketches.size >= 2 -> {
                    if (s.profileData().second == 0) { toolError = tx(R.string.has_no_closed_shape_tap_the, (s.label)); return }
                    changeTool(t.copy(sketches = listOf(s), pathPiece = -1))
                }
                s === t.sketches[0] -> toolError = tx(R.string.the_path_has_to_be_in)
                piece is app.styluscad.sketch.SketchEntity.Circle -> toolError = tx(R.string.a_circle_can_t_be_a)
                else -> changeTool(t.copy(sketches = t.sketches + s, pathPiece = s.entities.indexOf(piece)))
            }
            return
        }
        val (origin, dir) = cam.ray(x, y)
        scope.launch {
            val sel = Selection.from(withContext(Dispatchers.Default) {
                NativeCore.select(origin, dir, cam.mmPerPixelAt(cam.target) * 16, t.tool.selectKinds)
            }) ?: run { toolError = tx(R.string.tap_on_a_part); return@launch }
            toolError = null
            val current = toolState ?: return@launch
            val sameComponent = current.componentId == 0 || current.componentId == sel.ref.componentId
            when (t.tool) {
                SolidTool.Fillet, SolidTool.Chamfer, SolidTool.Shell -> {
                    if (!sameComponent && current.refs.isNotEmpty()) { toolError = tx(R.string.pick_on_one_component_at_a); return@launch }
                    // Tapping the same edge/face again drops it.
                    val outline = withContext(Dispatchers.Default) { NativeCore.refOutline(sel.ref.encode()) }
                    val existing = current.refs.indexOfFirst { r ->
                        r.componentId == sel.ref.componentId &&
                            withContext(Dispatchers.Default) { NativeCore.refOutline(r.encode()) }.contentEquals(outline)
                    }
                    val refs = if (existing >= 0) current.refs.filterIndexed { i, _ -> i != existing } else current.refs + sel.ref
                    changeTool(current.copy(refs = refs, componentId = sel.ref.componentId))
                }
                SolidTool.Hole -> changeTool(current.copy(componentId = sel.ref.componentId,
                    holeFrame = sel.ref.point + sel.normal))
                SolidTool.Pattern -> changeTool(current.copy(componentId = sel.ref.componentId, refs = listOf(sel.ref)))
                SolidTool.Measure -> {
                    val refs = if (current.refs.size >= 2) listOf(sel.ref) else current.refs + sel.ref
                    changeTool(current.copy(refs = refs, measureText = null))
                }
                SolidTool.Revolve -> {}
                SolidTool.Combine -> {
                    if (current.target == null) {
                        changeTool(current.copy(target = sel.ref, componentId = sel.ref.componentId))
                    } else {
                        val existing = current.refs.indexOfFirst { it.componentId == sel.ref.componentId && it.sameAs(sel.ref) }
                        changeTool(current.copy(refs = if (existing >= 0) current.refs.filterIndexed { i, _ -> i != existing } else current.refs + sel.ref))
                    }
                }
                SolidTool.Draft -> {
                    if (!sameComponent && current.refs.isNotEmpty()) { toolError = tx(R.string.pick_on_one_component_at_a); return@launch }
                    val outline = withContext(Dispatchers.Default) { NativeCore.refOutline(sel.ref.encode()) }
                    val existing = current.refs.indexOfFirst { r ->
                        r.componentId == sel.ref.componentId &&
                            withContext(Dispatchers.Default) { NativeCore.refOutline(r.encode()) }.contentEquals(outline)
                    }
                    val refs = if (existing >= 0) current.refs.filterIndexed { i, _ -> i != existing } else current.refs + sel.ref
                    changeTool(current.copy(refs = refs, componentId = sel.ref.componentId))
                }
                SolidTool.PressPull -> {
                    if (!sel.planar) { toolError = tx(R.string.press_pull_works_on_flat_faces); return@launch }
                    changeTool(current.copy(refs = listOf(sel.ref), componentId = sel.ref.componentId))
                }
                SolidTool.Split, SolidTool.Mirror -> changeTool(current.copy(refs = listOf(sel.ref), componentId = sel.ref.componentId))
                SolidTool.Sweep, SolidTool.Loft -> {}
                SolidTool.Plane -> {
                    if (current.option("Base") != "Face") { toolError = tx(R.string.choose_face_as_the_base_to); return@launch }
                    if (!sel.planar) { toolError = tx(R.string.tap_a_flat_face); return@launch }
                    changeTool(current.copy(planeBase = sel.frame, componentId = sel.ref.componentId))
                }
            }
        }
    }

    // Parameters changed: sketches and steps that use them are worked out again.
    var seenParams by mutableStateOf(Design.version)
    var stepMenu by mutableStateOf(-1)
    // Timeline: the step waiting for a delete confirmation, and the one being renamed.
    var confirmDelete by mutableStateOf(-1)
    var renaming by mutableStateOf(-1)
    fun editStep(index: Int) {
        CrashLog.note("Edit step ${features.getOrNull(index)?.label}")
        stepMenu = -1
        if (marker in 0..index) { sketcher.message = tx(R.string.that_step_is_rolled_back_roll); return }
        if (sketcher.active || extrudeSketch != null || moveOpen || jointSettings != null || toolState != null) {
            sketcher.message = tx(R.string.finish_what_s_open_first)
            return
        }
        when (val f = features.getOrNull(index) ?: return) {
            is SketchFeature -> {
                sketcher.edit(f.sketch)
                f.sketch.placement.let { viewer?.lookFrom(app.styluscad.sketch.rotate(it, f.sketch.normal)) }
                leftOpen = true; toolTab = "Sketch"
            }
            is JointFeature -> editJointStep(index)
            else -> scope.launch {
                if (!rollBackTo(index)) return@launch
                when (f) {
                    is ExtrudeFeature -> {
                        extrudeEditing = index
                        extrudeSketch = f.sketch
                        extrudeSettings = f.settings.shown().copy(fresh = true)
                        extrudeError = null
                        previewExtrude(extrudeSettings)
                    }
                    is RevolveFeature -> {
                        revolveSketch = f.sketch
                        val t = ToolState.start(SolidTool.Revolve, f.componentId)
                        changeTool(t.copy(revolve = f.settings, fields = listOf(t.fields[0].copy(text = f.settings.angleText)), editing = index))
                    }
                    is EdgeFeature -> {
                        val t = ToolState.start(if (f.chamfer) SolidTool.Chamfer else SolidTool.Fillet, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = Values.showLength(f.sizeText))), refs = f.edges, editing = index))
                    }
                    is ShellFeature -> {
                        val t = ToolState.start(SolidTool.Shell, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = Values.showLength(f.thicknessText))), refs = f.faces, editing = index))
                    }
                    is HoleFeature -> {
                        val t = ToolState.start(SolidTool.Hole, f.componentId)
                        fun shown(text: String, default: String) = if (text.isBlank()) default else Values.showLength(text)
                        val fields = listOf(
                            t.fields[0].copy(text = shown(f.diameterText, "5")), t.fields[1].copy(text = shown(f.depthText, "10")),
                            t.fields[2].copy(text = shown(f.counterboreDiameterText, "9")), t.fields[3].copy(text = shown(f.counterboreDepthText, "3")),
                        )
                        changeTool(t.copy(fields = fields, holeFrame = f.frame, editing = index, options = mapOf(
                            "Depth" to (if (f.depthText.isNotBlank()) "Distance" else tx(R.string.through_all)),
                            "Type" to (if (f.counterboreDiameterText.isNotBlank()) "Counterbore" else "Plain"))))
                    }
                    is PatternFeature -> {
                        val t = ToolState.start(SolidTool.Pattern, f.componentId)
                        val fields = listOf(
                            t.fields[0].copy(text = f.countText),
                            if (f.round) ToolField(tx(R.string.total_angle), f.spacingText, "°")
                            else t.fields[1].copy(text = Values.showLength(f.spacingText)),
                        )
                        changeTool(t.copy(fields = fields, refs = listOf(f.body), editing = index, options = mapOf(
                            "Type" to (if (f.round) "Round" else "Row"), "Axis" to listOf("X", "Y", "Z")[f.axis],
                            "Result" to (if (f.join) "Join" else tx(R.string.new_bodies)))))
                    }
                    is MoveFeature -> {
                        moveEditing = index
                        moveSettings = f.settings.shown().copy(fresh = true)
                        moveError = null
                        moveOpen = true
                        previewMove(moveSettings)
                    }
                    is CombineFeature -> {
                        val t = ToolState.start(SolidTool.Combine, f.targetId)
                        changeTool(t.copy(target = Ref(f.targetId, 0, f.targetPoint), refs = f.tools, editing = index, options = mapOf(
                            "Operation" to listOf("Join", "Cut", "Intersect")[f.operation], "Tools" to (if (f.keepTools) "Keep" else tx(R.string.use_up)))))
                    }
                    is PressPullFeature -> {
                        val t = ToolState.start(SolidTool.PressPull, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = Values.showLength(f.distanceText))), refs = listOf(f.face), editing = index))
                    }
                    is DraftFeature -> {
                        val t = ToolState.start(SolidTool.Draft, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = f.angleText)), refs = f.faces, editing = index,
                            options = mapOf("Pull" to listOf("X", "Y", "Z")[f.axis])))
                    }
                    is SplitFeature -> {
                        val t = ToolState.start(SolidTool.Split, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = Values.showLength(f.offsetText))), refs = listOf(f.body), editing = index,
                            options = mapOf("Plane" to f.base), planeNames = features.take(index).filterIsInstance<PlaneFeature>().map { it.label }))
                    }
                    is MirrorFeature -> {
                        val t = ToolState.start(SolidTool.Mirror, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = Values.showLength(f.offsetText))), refs = listOf(f.body), editing = index,
                            options = mapOf("Plane" to f.base, "Result" to (if (f.join) "Join" else tx(R.string.new_body))),
                            planeNames = features.take(index).filterIsInstance<PlaneFeature>().map { it.label }))
                    }
                    is SweepFeature -> {
                        val t = ToolState.start(SolidTool.Sweep, f.componentId)
                        changeTool(t.copy(sketches = listOf(f.sketch, f.path), pathPiece = f.pathPiece, editing = index,
                            options = mapOf("Result" to f.operation.label)))
                    }
                    is LoftFeature -> {
                        val t = ToolState.start(SolidTool.Loft, f.componentId)
                        changeTool(t.copy(sketches = f.sections, editing = index, options = mapOf("Result" to f.operation.label)))
                    }
                    is PlaneFeature -> {
                        val t = ToolState.start(SolidTool.Plane, f.componentId)
                        changeTool(t.copy(fields = listOf(t.fields[0].copy(text = Values.showLength(f.offsetText)), t.fields[1].copy(text = f.angleText)),
                            options = mapOf("Base" to f.base), planeBase = if (f.base == "Face") f.baseFrame else null, editing = index))
                    }
                    else -> { cancelEdit(); sketcher.message = tx(R.string.this_step_has_no_values_to) }
                }
            }
        }
    }

    fun rollBack(index: Int) {
        stepMenu = -1
        val f = features.getOrNull(index) ?: return
        if (sketcher.active || extrudeSketch != null || moveOpen || jointSettings != null || toolState != null) {
            sketcher.message = tx(R.string.finish_what_s_open_first)
            return
        }
        scope.launch {
            val model = withContext(Dispatchers.Default) {
                if (f.checkpoint > 0 && NativeCore.restoreCheckpoint(f.checkpoint)) NativeCore.currentModel() else null
            }
            if (model == null) { sketcher.message = tx(R.string.can_t_roll_back_to_there); return@launch }
            marker = index
            refreshComponents()
            viewer?.setModel(model, fit = false)
            sketcher.message = tx(R.string.rolled_back_new_steps_go_in)
        }
    }

    fun rollForward() {
        val m = marker
        if (m < 0) return
        rememberDesign() // undo goes back to the rolled-back design
        marker = -1
        if (m >= features.size) { NativeCore.beginBatch(); NativeCore.endBatch(); return }
        scope.launch { rebuild(features, m, features[m].checkpoint, backToEnd = false, remember = false) }
    }

    fun toggleSuppress(index: Int) {
        stepMenu = -1
        val f = features.getOrNull(index) ?: return
        if (f is SketchFeature) { sketcher.message = tx(R.string.sketches_can_t_be_switched_off); return }
        val list = features.toMutableList().also { it[index] = f.suppressedCopy(!f.suppressed) }
        if (marker in 0..index) { rememberDesign(); features = list; return } // not applied anyway
        scope.launch { rebuild(list, index, f.checkpoint, backToEnd = false) }
    }

    fun deleteStep(index: Int) {
        stepMenu = -1
        val f = features.getOrNull(index) ?: return
        if (f is SketchFeature && features.drop(index + 1).any { it.sketch === f.sketch }) {
            sketcher.message = tx(R.string.a_later_step_uses_this_sketch)
            return
        }
        if (sketcher.active || extrudeSketch != null || moveOpen || jointSettings != null || toolState != null) {
            sketcher.message = tx(R.string.finish_what_s_open_first)
            return
        }
        if (marker in 0..index) {
            // Not applied anyway: just take it out.
            rememberDesign()
            features = features.filterIndexed { i, _ -> i != index }
            return
        }
        scope.launch {
            rememberDesign()
            if (marker > index) marker -= 1
            if (f is SketchFeature) {
                sketcher.finished.remove(f.sketch); sketcher.hidden.remove(f.sketch); sketchOwner.remove(f.sketch)
            }
            // A sketch used up by this step can be used again.
            f.sketch?.let { s -> if (f !is SketchFeature) sketcher.hidden.remove(s) }
            rebuild(features.filterIndexed { i, _ -> i != index }, index, f.checkpoint, backToEnd = false, remember = false)
        }
    }

    fun checkFit() {
        scope.launch {
            val raw = withContext(Dispatchers.Default) { NativeCore.checkFit() }
            val lines = raw.lines().filter { it.isNotBlank() }.map { line ->
                val f = line.split('\t')
                Values.convertText(tx(R.string.and_overlap_by_mm, (f[0]), (f[1]), (app.styluscad.sketch.formatValue(f[2].toDouble()))))
            }
            fitResult = if (lines.isEmpty()) tx(R.string.no_components_overlap) else lines.joinToString("\n")
        }
    }

    var printMode by mutableStateOf(false)
    var printInfo by mutableStateOf<DoubleArray?>(null)
    var printError by mutableStateOf<String?>(null)
    var printPick by mutableStateOf(PrintPick.None)
    var printJob by mutableStateOf<Job?>(null)
    fun refreshPrint(settings: PrintSettings, fit: Boolean = false) {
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

    fun enterPrint() {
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

    fun exitPrint() {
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

    fun onPrintTap(x: Float, y: Float) {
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

    val tapMode get() = when {
        printMode && printPick != PrintPick.None -> "print"
        facePick -> "face"
        (jointSettings?.step ?: 0) in 1..2 -> "joint"
        toolState != null && (toolState?.tool != SolidTool.Revolve || toolState?.revolve?.axis == 2) -> "tool"
        else -> ""
    }
}
