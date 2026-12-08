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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.styluscad.feature.BrowserPanel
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Filament.init()
        val loadError = NativeCore.load()
        setContent { CadScreen(loadError) }
    }
}

/** Colours from the mockup, one set per theme. */
private data class Palette(
    val background: Color,
    val panel: Color,
    val border: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val selectedFill: Color,
)

private val Dark = Palette(
    background = Color(0xFF101317), panel = Color(0xFF1B2027), border = Color(0xFF2A313B),
    text = Color(0xFFE6EBF1), muted = Color(0xFFA9B4C2), accent = Color(0xFF4FB3FF),
    selectedFill = Color(0xFF2E5878),
)
private val Light = Palette(
    background = Color(0xFFF4F6F8), panel = Color(0xFFFFFFFF), border = Color(0xFFD3D9E0),
    text = Color(0xFF101317), muted = Color(0xFF5B6672), accent = Color(0xFF1F6FB2),
    selectedFill = Color(0xFFCFE3F5),
)

private val SketchTools = listOf("Line", "Arc", "Circle", "Rectangle", "Dimension", "Constraint", "Trim", "Offset")
private val SolidTools = listOf("Extrude", "Move", "Joint", "Revolve", "Fillet", "Chamfer", "Shell", "Hole", "Pattern", "Combine")

@Composable
private fun CadScreen(loadError: String?) {
    var dark by remember { mutableStateOf(true) }
    var fingerDraw by remember { mutableStateOf(false) }
    var leftOpen by remember { mutableStateOf(false) }
    var rightOpen by remember { mutableStateOf(false) }
    var timelineOpen by remember { mutableStateOf(false) }
    var showChecks by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<ModelViewer?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var modelName by remember { mutableStateOf("Untitled") }
    var timelineSteps by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf<String?>(null) }
    var importError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camera = remember { mutableStateOf<CameraState?>(null) }
    val camYaw = camera.value?.yawDeg ?: -45.0
    val camPitch = camera.value?.pitchDeg ?: 35.26
    val sketcher = remember { SketchController() }
    var planeMenuOpen by remember { mutableStateOf(false) }
    var sketchCount by remember { mutableStateOf(0) }
    var extrudeCount by remember { mutableStateOf(0) }
    var designKind by remember { mutableStateOf(DesignKind.Part) }
    var bodyCount by remember { mutableStateOf(0) } // bodies in the active component
    var newDesignOpen by remember { mutableStateOf(false) }

    // Components (from the C++ core) and which component each sketch belongs to.
    var components by remember { mutableStateOf(listOf(NativeCore.ComponentInfo(1, "Component 1", 0, true, true))) }
    val sketchOwner = remember { mutableStateMapOf<Sketch, Int>() }
    var browserOpen by remember { mutableStateOf(true) }
    val joints = remember { mutableStateListOf<JointRecord>() }
    var jointSettings by remember { mutableStateOf<JointSettings?>(null) }
    var jointError by remember { mutableStateOf<String?>(null) }
    var fitResult by remember { mutableStateOf<String?>(null) }
    val activeComponent = components.firstOrNull { it.active }
    suspend fun refreshComponents() {
        val list = withContext(Dispatchers.Default) { NativeCore.componentList() }
        components = list
        bodyCount = list.firstOrNull { it.active }?.bodies ?: 0
        // Sketches move with their component.
        for (s in sketcher.finished) {
            list.firstOrNull { it.id == sketchOwner[s] }?.let { s.placement = it.placement }
        }
    }
    /** A frame in component coordinates, placed in the world (for markers). */
    fun applyPlacementFrame(componentId: Int, local: DoubleArray): DoubleArray {
        val m = components.firstOrNull { it.id == componentId }?.placement ?: NativeCore.IDENTITY
        val o = app.styluscad.sketch.applyPlacement(m, local.copyOfRange(0, 3))
        val zero = app.styluscad.sketch.applyPlacement(m, doubleArrayOf(0.0, 0.0, 0.0))
        val a = app.styluscad.sketch.applyPlacement(m, local.copyOfRange(3, 6))
        return doubleArrayOf(o[0], o[1], o[2], a[0] - zero[0], a[1] - zero[1], a[2] - zero[2])
    }

    /** Sketches drawn and usable: their component is visible and they aren't used up. */
    fun sketchVisible(s: Sketch): Boolean =
        s !in sketcher.hidden && components.firstOrNull { it.id == sketchOwner[s] }?.visible != false

    // Extrude panel state: the sketch being extruded, options, preview error.
    var extrudeSketch by remember { mutableStateOf<Sketch?>(null) }
    var extrudeSettings by remember { mutableStateOf(ExtrudeSettings()) }
    var extrudeError by remember { mutableStateOf<String?>(null) }
    var previewJob by remember { mutableStateOf<Job?>(null) }

    // Design undo: what the screen looked like before each design change,
    // one entry per change the C++ core can step back.
    data class DesignSnapshot(
        val name: String, val timeline: List<String>, val finished: List<Sketch>,
        val hidden: List<Sketch>, val sketches: Int, val extrudes: Int,
        val kind: DesignKind, val owners: Map<Sketch, Int>, val joints: List<JointRecord>,
    )
    val designHistory = remember { mutableStateListOf<DesignSnapshot>() }
    fun rememberDesign() {
        designHistory += DesignSnapshot(modelName, timelineSteps, sketcher.finished.toList(),
            sketcher.hidden.toList(), sketchCount, extrudeCount, designKind, sketchOwner.toMap(), joints.toList())
    }
    @Suppress("UNUSED_VARIABLE") val sketchVersion = sketcher.version
    val p = if (dark) Dark else Light
    val navigatorColors = if (dark) {
        NavigatorColors(Color(0xCC1B2027), Color(0xFF2A313B), Color(0xFFE6EBF1))
    } else {
        NavigatorColors(Color(0xCCFFFFFF), Color(0xFFD3D9E0), Color(0xFF101317))
    }
    var viewsMenuOpen by remember { mutableStateOf(false) }

    // Start with an empty design; the test bracket is in the menu.
    LaunchedEffect(viewer) { viewer?.clearModel() }

    // Opening a file: copy it into the app's cache (Android hands us a
    // content link, not a path), then let the C++ core read it.
    // ---- Projects (.stcad) ----
    var projectUri by remember { mutableStateOf<Uri?>(null) }

    fun openProject(uri: Uri, name: String) {
        busy = "Opening $name…"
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
            joints.clear(); joints.addAll(data.joints)
            designKind = data.kind
            modelName = name.substringBeforeLast('.')
            timelineSteps = data.timeline
            sketchCount = data.sketchCount
            extrudeCount = data.extrudeCount
            refreshComponents()
            viewer?.setModel(model)
            projectUri = uri
        }
    }

    fun saveProjectTo(uri: Uri) {
        val data = ProjectData(
            name = modelName, kind = designKind, timeline = timelineSteps,
            sketches = sketcher.finished.toList(), hidden = sketcher.hidden.toSet(),
            owners = sketchOwner.toMap(), joints = joints.toList(), sketchCount = sketchCount, extrudeCount = extrudeCount,
        )
        busy = "Saving…"
        scope.launch {
            val error = withContext(Dispatchers.IO) { ProjectFile.save(context, uri, data) }
            busy = null
            if (error.isEmpty()) {
                projectUri = uri
                displayName(context, uri)?.let { modelName = it.substringBeforeLast('.') }
                sketcher.message = "Saved."
            } else {
                importError = error
            }
        }
    }

    val saveProjectAs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? -> if (uri != null) saveProjectTo(uri) }

    fun saveProject(askWhere: Boolean) {
        menuOpen = false
        if (sketcher.active) { sketcher.message = "Finish the sketch before saving."; return }
        val target = projectUri
        if (target != null && !askWhere) saveProjectTo(target)
        else {
            val base = modelName.replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Design" }
            saveProjectAs.launch("$base.${ProjectFile.EXTENSION}")
        }
    }

    // Insert another project or a STEP file as a new component (assemblies).
    val insertFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || loadError != null) return@rememberLauncherForActivityResult
        val name = displayName(context, uri) ?: "Part"
        val ext = name.substringAfterLast('.', "").lowercase()
        val componentName = name.substringBeforeLast('.')
        busy = "Inserting $componentName…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val error = when (ext) {
                    ProjectFile.EXTENSION -> ProjectFile.insertAsComponent(context, uri, componentName)
                    "step", "stp" -> {
                        val copy = File(context.cacheDir, "insert.$ext")
                        context.contentResolver.openInputStream(uri)?.use { input -> copy.outputStream().use { input.copyTo(it) } }
                        NativeCore.insertStepComponent(copy.absolutePath, componentName).also { copy.delete() }
                    }
                    else -> "Only Stylus CAD projects (.${ProjectFile.EXTENSION}) and STEP files can be inserted as components."
                }
                error to (if (error.isEmpty()) NativeCore.currentModel() else null)
            }
            busy = null
            val model = result.second
            if (model == null) { importError = result.first; return@launch }
            rememberDesign()
            refreshComponents()
            viewer?.setModel(model, fit = false)
            timelineSteps = timelineSteps + "Insert $componentName"
            browserOpen = true
        }
    }

    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || loadError != null) return@rememberLauncherForActivityResult
        val name = displayName(context, uri) ?: "model"
        if (name.substringAfterLast('.', "").lowercase() == ProjectFile.EXTENSION) {
            openProject(uri, name)
            return@rememberLauncherForActivityResult
        }
        busy = "Opening $name…"
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val ext = name.substringAfterLast('.', "").lowercase()
                val copy = File(context.cacheDir, "import.$ext")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    copy.outputStream().use { input.copyTo(it) }
                }
                val error = NativeCore.loadModelFile(copy.absolutePath)
                copy.delete()
                if (error.isEmpty()) null to NativeCore.currentModel() else error to null
            }
            busy = null
            val model = result.second
            if (model != null) {
                rememberDesign()
                sketcher.clearAll(); sketchOwner.clear(); joints.clear()
                refreshComponents()
                viewer?.setModel(model)
                modelName = name
                timelineSteps = listOf("Imported")
                projectUri = null
            } else {
                importError = result.first
            }
        }
    }
    // Export: the user picks where to save, then the core writes the file.
    var exportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    val saveFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val format = exportFormat ?: return@rememberLauncherForActivityResult
        exportFormat = null
        if (uri == null) return@rememberLauncherForActivityResult
        busy = "Exporting ${format.label}…"
        scope.launch {
            val error = withContext(Dispatchers.IO) { Exporter.export(context, format, uri) }
            busy = null
            if (error.isEmpty()) {
                sketcher.message = "Exported ${displayName(context, uri) ?: format.label}."
            } else {
                importError = error
            }
        }
    }
    fun startExport(format: ExportFormat) {
        menuOpen = false
        exportFormat = format
        val base = modelName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9 _-]"), "").ifBlank { "Design" }
        saveFile.launch("$base.${format.extension}")
    }

    LaunchedEffect(dark, viewer) { viewer?.setDarkTheme(dark) }

    // While a sketch is open, the pen (and one finger, if switched on) draws.
    LaunchedEffect(sketcher.active, viewer) {
        viewer?.drawInput = if (sketcher.active) {
            { action, x, y -> camera.value?.let { sketcher.onDraw(action, x, y, it) } }
        } else null
    }
    LaunchedEffect(fingerDraw, viewer) { viewer?.fingerDraws = fingerDraw }
    // Messages fade after a few seconds.
    LaunchedEffect(sketcher.message) {
        if (sketcher.message != null) { delay(4000); sketcher.message = null }
    }

    fun startSketch(plane: SketchPlane) {
        planeMenuOpen = false
        sketcher.start(plane, activeComponent?.placement ?: NativeCore.IDENTITY)
        viewer?.showView(plane.view)
        leftOpen = true
    }

    fun finishSketch() {
        val done = sketcher.finish()
        if (done != null) {
            sketchOwner[done] = activeComponent?.id ?: 1
            sketchCount += 1
            timelineSteps = timelineSteps + "Sketch $sketchCount"
        }
    }

    fun previewExtrude(settings: ExtrudeSettings) {
        val sketch = extrudeSketch ?: return
        previewJob?.cancel()
        previewJob = scope.launch {
            delay(150) // wait for typing to pause
            val distance = settings.absoluteDistance
            val (profile, _) = sketch.profileData()
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.extrude(sketch.plane.ordinal, profile, distance, settings.offset, settings.symmetric,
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
            sketcher.message = "The active component has no sketch to extrude. Make a sketch, or activate its component."
            return
        }
        if (sketch.profileData().second == 0) {
            sketcher.message = "This sketch has no closed shapes to extrude. Close the outline, or draw a rectangle or circle."
            return
        }
        rightOpen = false
        extrudeSketch = sketch
        val ops = allowedOperations(designKind, bodyCount)
        extrudeSettings = ExtrudeSettings(operation = if (ExtrudeOp.Join in ops) ExtrudeOp.Join else ops.first())
        extrudeError = null
        previewExtrude(extrudeSettings)
    }

    fun cancelExtrude() {
        previewJob?.cancel()
        viewer?.clearCutTool()
        extrudeSketch = null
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
        if (settings.distance == null || settings.absoluteDistance == 0.0) { extrudeError = "Type a distance other than zero."; return }
        val distance = settings.absoluteDistance
        if (settings.offsetText.isNotEmpty() && settings.offsetText != "-" && settings.offsetText.toDoubleOrNull() == null) {
            extrudeError = "The start offset isn't a number."; return
        }
        previewJob?.cancel()
        scope.launch {
            val (profile, _) = sketch.profileData()
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.extrude(sketch.plane.ordinal, profile, distance, settings.offset, settings.symmetric,
                    settings.effectiveFlip, settings.operation.code, true)
                error to (if (error.isEmpty()) NativeCore.currentModel() else null)
            }
            val model = result.second
            if (model == null) { extrudeError = result.first; return@launch }
            rememberDesign()
            refreshComponents()
            viewer?.clearCutTool()
            viewer?.setModel(model, fit = false)
            extrudeCount += 1
            timelineSteps = timelineSteps + "Extrude $extrudeCount"
            sketcher.hidden += sketch
            if (modelName == "Untitled") modelName = "Design"
            extrudeSketch = null
        }
    }

    // ---- Move panel ----
    var moveOpen by remember { mutableStateOf(false) }
    var moveSettings by remember { mutableStateOf(MoveSettings()) }
    var moveError by remember { mutableStateOf<String?>(null) }
    var moveJob by remember { mutableStateOf<Job?>(null) }

    fun previewMove(settings: MoveSettings) {
        val id = activeComponent?.id ?: return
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
        scope.launch {
            val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
            viewer?.setModel(model, fit = false)
        }
    }

    fun commitMove() {
        val id = activeComponent?.id ?: return
        val settings = moveSettings
        if (!settings.valid) { moveError = "One of the values isn't a number."; return }
        moveJob?.cancel()
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.moveComponent(id, settings.dx, settings.dy, settings.dz, settings.axis, settings.angle, true)
                error to (if (error.isEmpty()) NativeCore.currentModel() else null)
            }
            val model = result.second
            if (model == null) { moveError = result.first; return@launch }
            rememberDesign()
            refreshComponents()
            viewer?.setModel(model, fit = false)
            timelineSteps = timelineSteps + "Move ${activeComponent?.name ?: ""}".trim()
            moveOpen = false
        }
    }

    fun startMove() {
        rightOpen = false
        moveSettings = MoveSettings()
        moveError = null
        moveOpen = true
    }

    // ---- Joints ----
    var jointJob by remember { mutableStateOf<Job?>(null) }
    fun componentName(id: Int) = components.firstOrNull { it.id == id }?.name ?: "?"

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
            if (hit == null) { jointError = "Tap on a part."; return@launch }
            jointError = null
            when (settings.step) {
                1 -> jointSettings = settings.copy(moving = hit, step = 2)
                2 -> if (hit.componentId == settings.moving?.componentId) {
                    jointError = "Tap a spot on a different component."
                } else {
                    val next = settings.copy(fixed = hit, step = 3)
                    jointSettings = next
                    previewJoint(next)
                }
            }
        }
    }

    fun startJoint() {
        rightOpen = false
        jointError = null
        jointSettings = JointSettings()
    }

    fun editJoint(index: Int) {
        val j = joints.getOrNull(index) ?: return
        jointError = null
        val settings = JointSettings(
            step = 3,
            moving = PickHit(j.movingId, 0, applyPlacementFrame(j.movingId, j.movingFrame), j.movingFrame),
            fixed = PickHit(j.fixedId, 0, applyPlacementFrame(j.fixedId, j.fixedFrame), j.fixedFrame),
            kind = j.kind, flip = j.flip, valueText = app.styluscad.sketch.formatValue(j.value), editing = index,
        )
        jointSettings = settings
    }

    fun cancelJoint() {
        jointJob?.cancel()
        val wasPreviewing = jointSettings?.step == 3
        jointSettings = null
        if (wasPreviewing) scope.launch {
            val model = withContext(Dispatchers.Default) { NativeCore.showCommittedDesign(); NativeCore.currentModel() }
            viewer?.setModel(model, fit = false)
        }
    }

    fun commitJoint() {
        val settings = jointSettings ?: return
        val moving = settings.moving ?: return
        val fixed = settings.fixed ?: return
        val value = settings.value ?: run { jointError = "The value isn't a number."; return }
        jointJob?.cancel()
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                val error = NativeCore.joint(moving.componentId, moving.local, fixed.componentId, fixed.local,
                    settings.kind.code, settings.flip, value, true)
                error to (if (error.isEmpty()) NativeCore.currentModel() else null)
            }
            val model = result.second
            if (model == null) { jointError = result.first; return@launch }
            rememberDesign()
            val record = JointRecord(settings.kind, moving.componentId, moving.local, fixed.componentId, fixed.local, settings.flip, value)
            if (settings.editing >= 0 && settings.editing < joints.size) joints[settings.editing] = record else joints += record
            refreshComponents()
            viewer?.setModel(model, fit = false)
            timelineSteps = timelineSteps + "${settings.kind.label}: ${componentName(moving.componentId)}"
            jointSettings = null
        }
    }

    fun checkFit() {
        scope.launch {
            val raw = withContext(Dispatchers.Default) { NativeCore.checkFit() }
            val lines = raw.lines().filter { it.isNotBlank() }.map { line ->
                val f = line.split('\t')
                "${f[0]} and ${f[1]} overlap by ${app.styluscad.sketch.formatValue(f[2].toDouble())} mm³"
            }
            fitResult = if (lines.isEmpty()) "No components overlap." else lines.joinToString("\n")
        }
    }

    // Taps pick joint spots while the joint panel is waiting for them.
    LaunchedEffect(jointSettings?.step, viewer) {
        viewer?.tapInput = if ((jointSettings?.step ?: 0) in 1..2) { x, y -> onJointTap(x, y) } else null
    }

    val sketchColors = SketchColors(
        line = p.accent,
        constrained = Color(0xFF3FB950),
        finished = p.muted,
        text = p.text,
        muted = p.muted,
        panel = p.panel,
        border = p.border,
    )
    DisposableEffect(Unit) { onDispose { viewer?.destroy() } }

    Box(Modifier.fillMaxSize().background(p.background)) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).also { surface ->
                    viewer = ModelViewer(surface).apply {
                        onCameraChanged = { camera.value = it }
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // Sketches are drawn over the 3D view, in the same pixel space.
        SketchOverlay(sketcher, camera.value, sketchColors,
            alsoHidden = sketcher.finished.filter { !sketchVisible(it) }.toSet())
        // Joint spots, in the same pixel space as the 3D view.
        jointSettings?.let { js ->
            JointMarkers(camera.value, listOfNotNull(js.moving, js.fixed).map {
                it.copy(world = applyPlacementFrame(it.componentId, it.local))
            }, sketchColors)
        }

        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar(
                p = p,
                dark = dark,
                fingerDraw = fingerDraw,
                title = modelName,
                menuOpen = menuOpen,
                onMenu = { menuOpen = true },
                onMenuDismiss = { menuOpen = false },
                onOpenFile = { menuOpen = false; openFile.launch(arrayOf("*/*")) },
                onTestPart = {
                    menuOpen = false
                    scope.launch {
                        val model = withContext(Dispatchers.Default) {
                            NativeCore.loadTestPart()
                            NativeCore.currentModel()
                        }
                        rememberDesign()
                        sketcher.clearAll(); sketchOwner.clear(); joints.clear()
                        refreshComponents()
                        viewer?.setModel(model)
                        modelName = "Test bracket"
                        timelineSteps = listOf("Box", "Cylinder", "Cut")
                    }
                },
                onEngineCheck = { menuOpen = false; showChecks = true },
                onExport = { startExport(it) },
                onInsert = {
                    menuOpen = false
                    when {
                        designKind != DesignKind.Assembly ->
                            sketcher.message = "Inserting components needs an Assembly design: ≡ › New design… › Assembly."
                        sketcher.active -> sketcher.message = "Finish the sketch first."
                        else -> insertFile.launch(arrayOf("*/*"))
                    }
                },
                onSave = { saveProject(askWhere = false) },
                onSaveAs = { saveProject(askWhere = true) },
                onNewDesign = { menuOpen = false; newDesignOpen = true },
                sketching = sketcher.active,
                canUndo = if (sketcher.active) sketcher.canUndo else designHistory.isNotEmpty() && extrudeSketch == null && !moveOpen && jointSettings == null,
                canRedo = sketcher.active && sketcher.canRedo,
                onUndo = {
                    if (sketcher.active) sketcher.undo()
                    else scope.launch {
                        val model = withContext(Dispatchers.Default) {
                            if (NativeCore.undoDesign()) NativeCore.currentModel() else null
                        } ?: return@launch
                        viewer?.setModel(model, fit = false)
                        designHistory.removeLastOrNull()?.let { snap ->
                            modelName = snap.name
                            timelineSteps = snap.timeline
                            sketcher.finished.clear(); sketcher.finished.addAll(snap.finished)
                            sketcher.hidden.clear(); sketcher.hidden.addAll(snap.hidden)
                            sketchCount = snap.sketches
                            extrudeCount = snap.extrudes
                            designKind = snap.kind
                            sketchOwner.clear(); sketchOwner.putAll(snap.owners)
                            joints.clear(); joints.addAll(snap.joints)
                        }
                        refreshComponents()
                    }
                },
                onRedo = { sketcher.redo() },
                planeMenuOpen = planeMenuOpen,
                onSketch = { planeMenuOpen = true },
                onPlaneMenuDismiss = { planeMenuOpen = false },
                onPlane = { startSketch(it) },
                onFinishSketch = { finishSketch() },
                onFingerDraw = { fingerDraw = !fingerDraw },
                onTheme = { dark = !dark },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )

            // Own design: axis navigator plus a Views menu (named views, home, 90° turns).
            Column(Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 8.dp), horizontalAlignment = Alignment.End) {
                ViewNavigator(
                    yawDeg = camYaw,
                    pitchDeg = camPitch,
                    colors = navigatorColors,
                    onView = { viewer?.showView(it) },
                    onOrbit = { dx, dy -> viewer?.orbitBy(dx, dy) },
                )
                Box {
                    BarButton(p, "Views ▾", enabled = true) { viewsMenuOpen = true }
                    DropdownMenu(expanded = viewsMenuOpen, onDismissRequest = { viewsMenuOpen = false }) {
                        val views = listOf(
                            "Home" to StandardView.Home, "Front" to StandardView.Front, "Back" to StandardView.Back,
                            "Left" to StandardView.Left, "Right" to StandardView.Right,
                            "Top" to StandardView.Top, "Bottom" to StandardView.Bottom,
                        )
                        views.forEach { (label, view) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { viewsMenuOpen = false; viewer?.showView(view) })
                        }
                        val steps = listOf(
                            "Turn 90° left" to ViewStep.Left, "Turn 90° right" to ViewStep.Right,
                            "Turn 90° up" to ViewStep.Up, "Turn 90° down" to ViewStep.Down,
                        )
                        steps.forEach { (label, step) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { viewsMenuOpen = false; viewer?.stepView(step) })
                        }
                        DropdownMenuItem(text = { Text("Fit to screen") }, onClick = { viewsMenuOpen = false; viewer?.fitView() })
                    }
                }
            }

            if (!sketcher.active) {
                BrowserPanel(
                    kind = designKind,
                    components = components,
                    sketchCounts = sketcher.finished.groupingBy { sketchOwner[it] ?: 0 }.eachCount(),
                    open = browserOpen,
                    colors = sketchColors,
                    onToggleOpen = { browserOpen = !browserOpen },
                    onActivate = { id ->
                        scope.launch {
                            withContext(Dispatchers.Default) { NativeCore.setActiveComponent(id) }
                            refreshComponents()
                        }
                    },
                    onToggleVisible = { id ->
                        val show = components.firstOrNull { it.id == id }?.visible == false
                        scope.launch {
                            val model = withContext(Dispatchers.Default) {
                                NativeCore.setComponentVisible(id, show)
                                NativeCore.currentModel()
                            }
                            viewer?.setModel(model, fit = false)
                            refreshComponents()
                        }
                    },
                    onAdd = {
                        scope.launch {
                            rememberDesign()
                            val model = withContext(Dispatchers.Default) {
                                NativeCore.addComponent("Component ${components.size + 1}")
                                NativeCore.currentModel()
                            }
                            viewer?.setModel(model, fit = false)
                            refreshComponents()
                        }
                    },
                    onRename = { id, name ->
                        scope.launch {
                            withContext(Dispatchers.Default) { NativeCore.renameComponent(id, name) }
                            refreshComponents()
                        }
                    },
                    onDelete = { id ->
                        scope.launch {
                            rememberDesign()
                            val model = withContext(Dispatchers.Default) {
                                if (NativeCore.deleteComponent(id)) NativeCore.currentModel() else null
                            }
                            if (model == null) { designHistory.removeLastOrNull(); return@launch }
                            viewer?.setModel(model, fit = false)
                            refreshComponents()
                        }
                    },
                    joints = joints.map { j -> "${j.kind.label}: ${componentName(j.movingId)} → ${componentName(j.fixedId)}" },
                    onEditJoint = { editJoint(it) },
                    onCheckFit = { checkFit() },
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp),
                )
            }


            // Left: sketch tools
            Box(Modifier.align(Alignment.CenterStart)) {
                if (!leftOpen) EdgeHandle(p, "›", "Open sketch tools", leftEdge = true) { leftOpen = true }
                AnimatedVisibility(leftOpen, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
                    ToolDrawer(
                        p, "SKETCH", SketchTools,
                        enabled = if (sketcher.active) SketchTool.entries.map { it.label }.toSet() else emptySet(),
                        selected = if (sketcher.active) sketcher.tool.label else null,
                        note = if (sketcher.active) "More tools coming" else "Start a sketch first",
                        onSelect = { label -> SketchTool.entries.firstOrNull { it.label == label }?.let { sketcher.tool = it } },
                    ) { leftOpen = false }
                }
            }
            // Right: solid features
            Box(Modifier.align(Alignment.CenterEnd)) {
                if (!rightOpen) EdgeHandle(p, "‹", "Open solid features", leftEdge = false) { rightOpen = true }
                AnimatedVisibility(rightOpen, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
                    val canExtrude = !sketcher.active &&
                        sketcher.finished.any { sketchVisible(it) && sketchOwner[it] == activeComponent?.id }
                    val canMove = !sketcher.active && extrudeSketch == null && activeComponent != null
                    ToolDrawer(
                        p, "SOLID", SolidTools,
                        enabled = buildSet {
                            if (canExtrude && !moveOpen) add("Extrude")
                            if (canMove && !moveOpen) add("Move")
                            if (canMove && components.count { it.bodies > 0 } >= 2) add("Joint")
                        },
                        selected = when {
                            extrudeSketch != null -> "Extrude"; moveOpen -> "Move"; jointSettings != null -> "Joint"; else -> null
                        },
                        note = if (canExtrude) "More features coming" else "Finish a sketch first",
                        onSelect = {
                            when (it) { "Extrude" -> startExtrude(); "Move" -> startMove(); "Joint" -> startJoint() }
                        },
                    ) { rightOpen = false }
                }
            }

            // Design kind and body count under the top bar (outside sketches).
            if (sketcher.sketch == null) {
                Text(
                    "${designKind.label} · active: ${activeComponent?.name ?: "-"} · " +
                        when (bodyCount) { 0 -> "no bodies yet"; 1 -> "1 body"; else -> "$bodyCount bodies" },
                    color = p.muted, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp),
                )
            }

            // Sketch status under the top bar.
            sketcher.sketch?.let { sk ->
                val dof = sk.degreesOfFreedom
                val done = dof == 0 && sk.entities.isNotEmpty()
                val status = when {
                    sk.entities.isEmpty() -> "Sketch on ${sk.plane.label} · draw with the pen"
                    done -> "Sketch on ${sk.plane.label} · fully constrained"
                    else -> "Sketch on ${sk.plane.label} · ${sketcher.tool.label} · $dof degrees of freedom left"
                }
                Surface(
                    color = p.panel, shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (done) sketchColors.constrained else p.border),
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 76.dp),
                ) {
                    Text(status, color = if (done) sketchColors.constrained else p.text, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            sketcher.message?.let {
                Surface(
                    color = p.panel, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Color(0xFFFF9F43)),
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 72.dp),
                ) {
                    Text(it, color = p.text, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }

            if (timelineSteps.isNotEmpty()) Timeline(p, timelineSteps, timelineOpen, { timelineOpen = !timelineOpen }, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))

            Text(
                if (sketcher.active) "Pen: draw · tap a dimension box to type a value · 2 fingers: pan and zoom"
                else "1 finger: orbit · 2 fingers: pan and zoom · double-tap: fit",
                color = p.muted, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            )

            jointSettings?.let { js ->
                JointPanel(
                    settings = js,
                    movingName = js.moving?.let { componentName(it.componentId) },
                    fixedName = js.fixed?.let { componentName(it.componentId) },
                    error = jointError,
                    colors = sketchColors,
                    onChange = { jointSettings = it; previewJoint(it) },
                    onKey = { key ->
                        val next = js.copy(valueText = padInput(js.valueText, js.fresh, key), fresh = false)
                        jointSettings = next
                        previewJoint(next)
                    },
                    onCancel = { cancelJoint() },
                    onOk = { commitJoint() },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 16.dp),
                )
            }

            if (moveOpen) {
                MovePanel(
                    title = "Move · ${activeComponent?.name ?: ""}",
                    settings = moveSettings,
                    error = moveError,
                    colors = sketchColors,
                    onChange = { moveSettings = it; previewMove(it) },
                    onKey = { key ->
                        val next = moveSettings.withKey(key, ::padInput)
                        moveSettings = next
                        previewMove(next)
                    },
                    onCancel = { cancelMove() },
                    onOk = { commitMove() },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 16.dp),
                )
            }

            extrudeSketch?.let { sk ->
                val number = sketcher.finished.indexOf(sk) + 1
                ExtrudePanel(
                    title = "Extrude · Sketch $number (${sk.plane.name})",
                    operations = allowedOperations(designKind, bodyCount),
                    settings = extrudeSettings,
                    error = extrudeError,
                    colors = sketchColors,
                    onChange = { extrudeSettings = it; previewExtrude(it) },
                    onKey = { key ->
                        val next = extrudeSettings.withKey(key, ::padInput)
                        extrudeSettings = next
                        previewExtrude(next)
                    },
                    onCancel = { cancelExtrude() },
                    onOk = { commitExtrude() },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 16.dp),
                )
            }

            busy?.let {
                Surface(color = p.panel, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.align(Alignment.Center)) {
                    Text(it, color = p.text, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp))
                }
            }

            if (loadError != null) {
                Text(
                    "Native core failed to load:\n$loadError",
                    color = Color(0xFFFF9F43), fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }
        }

        if (showChecks) EngineChecksDialog(loadError) { showChecks = false }
        fitResult?.let { text ->
            AlertDialog(
                onDismissRequest = { fitResult = null },
                confirmButton = { TextButton(onClick = { fitResult = null }) { Text("OK") } },
                title = { Text("Fit check") },
                text = { Text(text) },
            )
        }
        if (newDesignOpen) {
            AlertDialog(
                onDismissRequest = { newDesignOpen = false },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { newDesignOpen = false }) { Text("Cancel") } },
                title = { Text("New design") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        DesignKind.entries.forEach { kind ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, p.border),
                                modifier = Modifier.fillMaxWidth().clickable {
                                    newDesignOpen = false
                                    scope.launch {
                                        withContext(Dispatchers.Default) { NativeCore.newDesign() }
                                        rememberDesign()
                                        sketcher.clearAll()
                                        viewer?.clearModel()
                                        designKind = kind
                                        sketchOwner.clear()
                                        joints.clear()
                                        refreshComponents()
                                        projectUri = null
                                        modelName = "Untitled"
                                        timelineSteps = emptyList()
                                        sketchCount = 0
                                        extrudeCount = 0
                                    }
                                },
                            ) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(kind.label, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                                    Text(kind.description, fontSize = 13.sp)
                                }
                            }
                        }
                    }
                },
            )
        }
        importError?.let { message ->
            AlertDialog(
                onDismissRequest = { importError = null },
                confirmButton = { TextButton(onClick = { importError = null }) { Text("OK") } },
                title = { Text("That didn't work") },
                text = { Text(message) },
            )
        }
    }
}

@Composable
private fun TopBar(
    p: Palette,
    dark: Boolean,
    fingerDraw: Boolean,
    title: String,
    menuOpen: Boolean,
    onMenu: () -> Unit,
    onMenuDismiss: () -> Unit,
    onOpenFile: () -> Unit,
    onTestPart: () -> Unit,
    onEngineCheck: () -> Unit,
    onExport: (ExportFormat) -> Unit,
    onInsert: () -> Unit,
    onSave: () -> Unit,
    onSaveAs: () -> Unit,
    onNewDesign: () -> Unit,
    sketching: Boolean,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    planeMenuOpen: Boolean,
    onSketch: () -> Unit,
    onPlaneMenuDismiss: () -> Unit,
    onPlane: (SketchPlane) -> Unit,
    onFinishSketch: () -> Unit,
    onFingerDraw: () -> Unit,
    onTheme: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = modifier,
    ) {
        Row(Modifier.padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box {
                BarButton(p, "≡", enabled = true, onClick = onMenu)
                DropdownMenu(expanded = menuOpen, onDismissRequest = onMenuDismiss) {
                    DropdownMenuItem(text = { Text("New design…") }, onClick = onNewDesign)
                    DropdownMenuItem(text = { Text("Open… (project, STEP, STL)") }, onClick = onOpenFile)
                    DropdownMenuItem(text = { Text("Insert component… (project, STEP)") }, onClick = onInsert)
                    DropdownMenuItem(text = { Text("Save project") }, onClick = onSave)
                    DropdownMenuItem(text = { Text("Save project as…") }, onClick = onSaveAs)
                    ExportFormat.entries.forEach { format ->
                        DropdownMenuItem(text = { Text("Export ${format.label}…") }, onClick = { onExport(format) })
                    }
                    DropdownMenuItem(text = { Text("Show test bracket") }, onClick = onTestPart)
                    DropdownMenuItem(text = { Text("Engine check") }, onClick = onEngineCheck)
                }
            }
            Text(title, color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1,
                modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 220.dp))
            BarButton(p, "Undo", enabled = canUndo, onClick = onUndo)
            BarButton(p, "Redo", enabled = canRedo, onClick = onRedo)
            Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(p.border))
            if (sketching) {
                BarButton(p, "Finish sketch", enabled = true, highlighted = true, onClick = onFinishSketch)
            } else {
                Box {
                    BarButton(p, "Sketch", enabled = true, onClick = onSketch)
                    DropdownMenu(expanded = planeMenuOpen, onDismissRequest = onPlaneMenuDismiss) {
                        SketchPlane.entries.forEach { plane ->
                            DropdownMenuItem(text = { Text("Sketch on ${plane.label}") }, onClick = { onPlane(plane) })
                        }
                    }
                }
            }
            BarButton(p, "Finger draw", enabled = true, highlighted = fingerDraw, onClick = onFingerDraw)
            BarButton(p, if (dark) "Light" else "Dark", enabled = true, onClick = onTheme)
            BarButton(p, "Parameters", enabled = false) {}
        }
    }
}

@Composable
private fun BarButton(p: Palette, label: String, enabled: Boolean, highlighted: Boolean = false, onClick: () -> Unit) {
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
        Text(label, color = if (enabled) p.text else p.muted.copy(alpha = 0.5f), fontSize = 14.sp)
    }
}

@Composable
private fun EdgeHandle(p: Palette, arrow: String, description: String, leftEdge: Boolean, onClick: () -> Unit) {
    val shape = if (leftEdge) RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
    else RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 28.dp, height = 120.dp)
            .clip(shape)
            .background(p.panel)
            .border(1.dp, p.border, shape)
            .clickable(onClickLabel = description, onClick = onClick),
    ) {
        Text(arrow, color = p.muted, fontSize = 20.sp)
    }
}

@Composable
private fun ToolDrawer(
    p: Palette,
    title: String,
    tools: List<String>,
    enabled: Set<String>,
    selected: String?,
    note: String,
    onSelect: (String) -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = Modifier.padding(horizontal = 12.dp).width(112.dp),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(title, color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f).padding(start = 4.dp))
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(44.dp).clip(CircleShape).clickable(onClickLabel = "Close", onClick = onClose),
                ) { Text("×", color = p.muted, fontSize = 20.sp) }
            }
            tools.forEach { tool ->
                val on = tool in enabled
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
                        .background(if (tool == selected) p.selectedFill else Color.Transparent)
                        .clickable(enabled = on) { onSelect(tool) },
                ) {
                    Text(tool, color = if (on) p.text else p.muted.copy(alpha = 0.6f), fontSize = 13.sp,
                        fontWeight = if (tool == selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
            Text(note, color = p.muted, fontSize = 11.sp, modifier = Modifier.padding(4.dp))
        }
    }
}

@Composable
private fun Timeline(p: Palette, steps: List<String>, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(if (open) 14.dp else 22.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = modifier.clickable(onClickLabel = "Timeline", onClick = onToggle),
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = if (open) 12.dp else 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (open) {
                Text("TIMELINE", color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(4.dp))
                steps.forEachIndexed { i, step ->
                    val last = i == steps.lastIndex
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (last) p.selectedFill else p.background)
                            .border(1.dp, if (last) p.accent else p.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text(step, color = p.text, fontSize = 12.sp) }
                }
            } else {
                repeat(steps.size) { i ->
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == steps.lastIndex) p.accent else p.muted))
                }
                Text(if (steps.size == 1) "1 step" else "${steps.size} steps", color = p.muted, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun EngineChecksDialog(loadError: String?, onDismiss: () -> Unit) {
    var lines by remember { mutableStateOf(listOf("Running…")) }
    LaunchedEffect(Unit) {
        lines = withContext(Dispatchers.Default) {
            val page = Os.sysconf(OsConstants._SC_PAGESIZE) / 1024
            if (loadError != null) listOf("FAIL  Native core: $loadError")
            else listOf("Open CASCADE ${NativeCore.occtVersion()} · page size $page KB") +
                NativeCore.runChecks().map { "${if (it.passed) "PASS" else "FAIL"}  ${it.name}: ${it.message}" }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text("Engine check") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { lines.forEach { Text(it, fontSize = 14.sp) } } },
    )
}

/** The file name the user sees, e.g. "bracket.step". */
private fun displayName(context: android.content.Context, uri: Uri): String? =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
