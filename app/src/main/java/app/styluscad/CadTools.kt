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

// Sketching and the solid tools (extrude, move, joints, fillet and the rest).
// Part of the main screen; see CadState.

internal fun CadState.startSketch(plane: SketchPlane) {
    planeMenuOpen = false
    sketcher.start(plane, activeComponent?.placement ?: NativeCore.IDENTITY)
    viewer?.showView(plane.view)
    leftOpen = true; toolTab = "Sketch"
}


internal fun CadState.onFaceTap(x: Float, y: Float) {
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


internal fun CadState.finishSketch() {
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


internal fun CadState.previewExtrude(settings: ExtrudeSettings) {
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


internal fun CadState.startExtrude() {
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


internal fun CadState.cancelExtrude() {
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


internal fun CadState.commitExtrude() {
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


internal fun CadState.previewMove(settings: MoveSettings) {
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


internal fun CadState.cancelMove() {
    moveJob?.cancel()
    moveOpen = false
    if (moveEditing >= 0) { moveEditing = -1; cancelEdit(); return }
    scope.launch {
        val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
        viewer?.setModel(model, fit = false)
    }
}


internal fun CadState.commitMove() {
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


internal fun CadState.startMove() {
    rightOpen = false; leftOpen = false
    moveSettings = MoveSettings()
    moveError = null
    moveEditing = -1
    moveOpen = true
}


internal fun CadState.previewJoint(settings: JointSettings) {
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


internal fun CadState.onJointTap(x: Float, y: Float) {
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


internal fun CadState.startJoint() {
    rightOpen = false; leftOpen = false
    jointError = null
    jointSettings = JointSettings()
}


internal fun CadState.editJointStep(featureIndex: Int) {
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


internal fun CadState.editJoint(index: Int) {
    val featureIndex = features.withIndex().filter { it.value is JointFeature }.getOrNull(index)?.index ?: return
    editJointStep(featureIndex)
}


internal fun CadState.cancelJoint() {
    jointJob?.cancel()
    val settings = jointSettings
    jointSettings = null
    if (settings != null && settings.editing >= 0) { cancelEdit(); return }
    if (settings?.step == 3) scope.launch {
        val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
        viewer?.setModel(model, fit = false)
    }
}


internal fun CadState.commitJoint() {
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


internal fun CadState.toolFeature(t: ToolState): Feature? {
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


internal fun CadState.refreshHighlight(t: ToolState?) {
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


internal fun CadState.previewTool(t: ToolState) {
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


internal fun CadState.changeTool(t: ToolState) {
    val refsChanged = t.refs != toolState?.refs || t.target != toolState?.target
    toolState = t
    if (refsChanged) refreshHighlight(t)
    if (t.tool != SolidTool.Measure) previewTool(t)
}


internal fun CadState.startTool(tool: SolidTool) {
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


internal fun CadState.closeTool() {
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


internal fun CadState.commitTool() {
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


internal fun CadState.sketchPieceAt(x: Float, y: Float): Pair<Sketch, app.styluscad.sketch.SketchEntity>? {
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


internal fun CadState.sketchLineAt(s: Sketch, x: Float, y: Float): DoubleArray? {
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


internal fun CadState.onToolTap(x: Float, y: Float) {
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

