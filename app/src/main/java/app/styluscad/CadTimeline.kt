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

// The timeline: adding, rebuilding, editing and removing steps.
// Part of the main screen; see CadState.

internal suspend fun CadState.addStep(f: Feature, fit: Boolean = false): String {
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


internal suspend fun CadState.rebuild(list: List<Feature>, from: Int, startCheckpoint: Int, backToEnd: Boolean, remember: Boolean = true) {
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


internal suspend fun CadState.rollBackTo(index: Int): Boolean {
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


internal fun CadState.cancelEdit() {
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


internal fun CadState.replaceSketch(f: Feature, old: Sketch, new: Sketch): Feature = when {
    f is SketchFeature && f.sketch === old -> f.copy(sketch = new)
    f is ExtrudeFeature && f.sketch === old -> f.copy(sketch = new)
    f is RevolveFeature && f.sketch === old -> f.copy(sketch = new)
    f is SweepFeature && (f.sketch === old || f.path === old) ->
        f.copy(sketch = if (f.sketch === old) new else f.sketch, path = if (f.path === old) new else f.path).carry(f)
    f is LoftFeature && old in f.sections -> f.copy(sections = f.sections.map { if (it === old) new else it }).carry(f)
    else -> f
}


internal fun CadState.editStep(index: Int) {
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


internal fun CadState.rollBack(index: Int) {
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


internal fun CadState.rollForward() {
    val m = marker
    if (m < 0) return
    rememberDesign() // undo goes back to the rolled-back design
    marker = -1
    if (m >= features.size) { NativeCore.beginBatch(); NativeCore.endBatch(); return }
    scope.launch { rebuild(features, m, features[m].checkpoint, backToEnd = false, remember = false) }
}


internal fun CadState.toggleSuppress(index: Int) {
    stepMenu = -1
    val f = features.getOrNull(index) ?: return
    if (f is SketchFeature) { sketcher.message = tx(R.string.sketches_can_t_be_switched_off); return }
    val list = features.toMutableList().also { it[index] = f.suppressedCopy(!f.suppressed) }
    if (marker in 0..index) { rememberDesign(); features = list; return } // not applied anyway
    scope.launch { rebuild(list, index, f.checkpoint, backToEnd = false) }
}


internal fun CadState.deleteStep(index: Int) {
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

