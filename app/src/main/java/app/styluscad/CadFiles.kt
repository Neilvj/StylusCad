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

// Opening, saving, importing and exporting files.
// Part of the main screen; see CadState.

// Everything else saved in the project: units, grid, parameters, print setup, hidden sketches.
internal fun CadState.otherSettings(): List<Any> = listOf(app.styluscad.model.Design.unit, app.styluscad.model.Design.gridSnap,
    app.styluscad.model.Design.gridStep, app.styluscad.model.Design.parameters.toList(), printSettings,
    sketcher.hidden.toSet(), modelName)

internal fun CadState.isDirty() = features != savedFeatures || sketcher.finished.size != savedSketches ||
    (savedOther.isNotEmpty() && otherSettings() != savedOther)

internal fun CadState.markClean() {
    savedFeatures = features; savedSketches = sketcher.finished.size; savedOther = otherSettings()
    cleanTimelineFiles()
}

internal fun CadState.dropAutosave() { autosaveFile.delete(); autosaveInfo.delete() }

internal fun CadState.guardUnsaved(action: () -> Unit) {
    if (isDirty() && (features.isNotEmpty() || sketcher.finished.isNotEmpty())) unsavedAsk = action else action()
}


internal fun CadState.openProject(uri: Uri, name: String, restored: Boolean = false) {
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


internal fun CadState.projectData() = ProjectData(
        name = modelName, kind = designKind, timeline = features.map { it.label },
        sketches = sketcher.finished.toList(), hidden = sketcher.hidden.toSet(),
        owners = sketchOwner.toMap(), joints = joints, sketchCount = sketchCount, extrudeCount = extrudeCount,
        features = features, marker = marker, print = printSettings,
    )


internal fun CadState.saveProjectTo(uri: Uri, where: String? = null) {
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


internal fun CadState.saveProject(askWhere: Boolean) {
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


internal fun CadState.openUri(uri: Uri) {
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

internal fun CadState.meshToSolid() {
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

internal fun CadState.dxfSketch(): Sketch? = sketcher.sketch ?: sketcher.finished.lastOrNull { sketchVisible(it) }

internal fun CadState.exportTo(format: ExportFormat, uri: Uri, where: String? = null) {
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

internal fun CadState.startExport(format: ExportFormat? = null) {
    menuOpen = false
    saveAsMode = false
    exportAsk = format ?: ExportFormat.entries.firstOrNull { it.name == app.styluscad.model.LastValues.number("export:format", "") }
        ?: ExportFormat.Step
}

internal fun CadState.doExport(format: ExportFormat, name: String, choosePlace: Boolean) {
    exportAsk = null
    app.styluscad.model.LastValues.keepText("export:format", format.name)
    val file = "$name.${format.extension}"
    if (choosePlace) { exportFormat = format; saveFile.launch(file); return }
    scope.launch {
        val made = withContext(Dispatchers.IO) { app.styluscad.model.AppSettings.createFile(context, file) }
        if (made != null) exportTo(format, made, app.styluscad.model.AppSettings.saveLocationLabel()) else { exportFormat = format; saveFile.launch(file) }
    }
}

