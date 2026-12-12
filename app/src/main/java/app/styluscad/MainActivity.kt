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

/** A file handed to the app from outside (file manager "Open with"), waiting to be opened. */
object IncomingFile {
    var uri by androidx.compose.runtime.mutableStateOf<Uri?>(null)
}

/** Keyboard shortcuts: the screen sets the handler; the activity passes key presses to it. */
object Shortcuts {
    var handler: ((android.view.KeyEvent) -> Boolean)? = null
}

class MainActivity : ComponentActivity() {
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (intent.action == android.content.Intent.ACTION_VIEW) intent.data?.let { IncomingFile.uri = it }
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        if (event.action == android.view.KeyEvent.ACTION_DOWN && Shortcuts.handler?.invoke(event) == true) return true
        return super.dispatchKeyEvent(event)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        Strings.init(applicationContext) // all text comes from res/values/strings.xml
        super.onCreate(savedInstanceState)
        CrashLog.init(applicationContext)
        app.styluscad.model.LastValues.init(applicationContext)
        app.styluscad.model.AppSettings.init(applicationContext)
        app.styluscad.model.Design.unit = app.styluscad.model.AppSettings.unit
        enableEdgeToEdge()
        Filament.init()
        val loadError = NativeCore.load()
        if (loadError == null) runCatching { NativeCore.installCrashMarker(CrashLog.nativeMarkerPath()) }
            .onFailure { CrashLog.error("crash marker", it) }
        intent?.takeIf { it.action == android.content.Intent.ACTION_VIEW }?.data?.let { IncomingFile.uri = it }
        setContent {
            // Dialogs and menus follow the app's own theme (Settings), so text stays readable.
            val dark = app.styluscad.model.AppSettings.dark
            androidx.compose.material3.MaterialTheme(colorScheme = if (dark) AppDarkScheme else AppLightScheme) {
                WithTextSize(app.styluscad.model.AppSettings.textScale) { CadScreen(loadError) }
            }
        }
    }
}

@Composable
private fun CadScreen(loadError: String?) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val st = remember { CadState(context, scope, loadError) }
    with(st) {
    // Patch notes: the newest update once after installing a new build; all of them from the menu.
    val notesContext = LocalContext.current
    // Trail for the error log: messages shown, tools picked, steps that fail.
    LaunchedEffect(sketcher) {
        androidx.compose.runtime.snapshotFlow { sketcher.message }.collect { m -> if (m != null) CrashLog.note("Message: $m") }
    }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { features.filter { it.error != null }.map { "${it.label}: ${it.error}" } }
            .collect { failed -> failed.forEach { CrashLog.note("Step failed: $it") } }
    }
    LaunchedEffect(sketcher) {
        androidx.compose.runtime.snapshotFlow { if (sketcher.active) sketcher.tool.label else null }
            .collect { t -> if (t != null) CrashLog.note("Sketch tool: $t") }
    }
    /** A frame in component coordinates, placed in the world (for markers). */
    /** Sketches drawn and usable: their component is visible and they aren't used up. */
    /** Next number for a step's label, e.g. Fillet 3. */
    /**
     * Deletes copies of imported geometry that nothing uses any more: not the
     * open design, nor anything undo could bring back. (Saved projects carry
     * their own copies, so they don't depend on these files.)
     */
    // At start nothing is open yet, so leftovers from earlier sessions go.
    LaunchedEffect(Unit) { cleanTimelineFiles() }

    @Suppress("UNUSED_VARIABLE") val sketchVersion = sketcher.version
    val p = if (dark) Dark else Light
    val navigatorColors = if (dark) {
        NavigatorColors(Color(0xCC1B2027), Color(0xFF2A313B), Color(0xFFE6EBF1))
    } else {
        NavigatorColors(Color(0xCCFFFFFF), Color(0xFFD3D9E0), Color(0xFF101317))
    }
    // Start with an empty design; the test bracket is in the menu.
    LaunchedEffect(viewer) { viewer?.clearModel() }

    // Opening a file: copy it into the app's cache (Android hands us a
    // content link, not a path), then let the C++ core read it.
    // ---- Projects (.stcad) ----
    // ---- Unsaved changes and autosave ----
    // The fresh, empty design counts as saved.
    LaunchedEffect(Unit) { if (savedOther.isEmpty()) savedOther = otherSettings() }
    saveProjectAs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? -> if (uri != null) saveProjectTo(uri) else afterSave = null }

    // Settings: a folder to save in (phone or SD card); access is kept after restarts.
    pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) {
            app.styluscad.model.AppSettings.updateFolder(context, tree)
            sketcher.message = tx(R.string.files_will_be_saved_in, (app.styluscad.model.AppSettings.saveLocationLabel()))
        }
    }

    // Insert another project or a STEP file as a new component (assemblies).
    insertFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null || loadError != null) return@rememberLauncherForActivityResult
        val name = displayName(context, uri) ?: "Part"
        val ext = name.substringAfterLast('.', "").lowercase()
        val componentName = name.substringBeforeLast('.')
        busy = tx(R.string.inserting, (componentName))
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                val before = NativeCore.checkpoint()
                val error = when (ext) {
                    ProjectFile.EXTENSION -> ProjectFile.insertAsComponent(context, uri, componentName)
                    "step", "stp" -> {
                        val copy = File(context.cacheDir, "insert.$ext")
                        context.contentResolver.openInputStream(uri)?.use { input -> copy.outputStream().use { input.copyTo(it) } }
                        NativeCore.insertStepComponent(copy.absolutePath, componentName).also { copy.delete() }
                    }
                    else -> tx(R.string.only_stylus_cad_projects_and_step, (ProjectFile.EXTENSION))
                }
                val kept = if (error.isEmpty()) NativeCore.componentList().lastOrNull()?.let { keepBrep(it.id) } else null
                Triple(error, if (error.isEmpty()) NativeCore.currentModel() else null, kept?.let { InsertFeature(componentName, it, before) })
            }
            busy = null
            val model = result.second
            if (model == null) { importError = result.first; return@launch }
            rememberDesign()
            refreshComponents()
            viewer?.setModel(model, fit = false)
            result.third?.let { features = features + it }
            browserOpen = true
        }
    }

    openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            // Keep access, so it can be opened again from Recent files.
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            openUriRef.value?.invoke(uri)
        }
    }
    SideEffect { openUriRef.value = { u -> openUri(u) } }
    // Opened from a file manager ("Open with Stylus CAD").
    val incoming = IncomingFile.uri
    LaunchedEffect(incoming) {
        if (incoming != null) {
            IncomingFile.uri = null
            CrashLog.note("Opened from outside")
            if (loadError == null) guardUnsaved { openUri(incoming) }
        }
    }

    /** STL → editable solid: the result becomes the design's first step, like a STEP import. */
    /** The sketch a DXF export draws: the open one, or the newest visible one. */
    // Used only when the save location can't be written (then the user picks a place).
    saveFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val format = exportFormat ?: return@rememberLauncherForActivityResult
        exportFormat = null
        if (uri != null) exportTo(format, uri)
    }
    LaunchedEffect(dark, viewer) { viewer?.setDarkTheme(dark) }

    // First start: point out the tool tips.
    LaunchedEffect(Unit) {
        val prefs = context.getSharedPreferences("styluscad", android.content.Context.MODE_PRIVATE)
        if (!prefs.getBoolean("tipsShown", false)) {
            delay(800)
            sketcher.message = tx(R.string.tip_long_press_any_tool_or)
            prefs.edit().putBoolean("tipsShown", true).apply()
        }
    }

    LaunchedEffect(viewer) {
        viewer?.onModelSet = { triangles ->
            coarseJob?.cancel()
            if (triangles > 120_000) coarseJob = scope.launch {
                delay(400) // wait for previews to settle
                val mesh = withContext(Dispatchers.Default) {
                    NativeCore.computeCoarse()
                    NativeCore.coarseVertices() to NativeCore.coarseIndices()
                }
                viewer?.setCoarse(mesh.first, mesh.second)
            }
        }
    }

    // While a sketch is open, the pen (and one finger, if switched on) draws.
    LaunchedEffect(sketcher.active, viewer) {
        viewer?.drawInput = if (sketcher.active) {
            { action, x, y -> camera.value?.let { sketcher.onDraw(action, x, y, it) } }
        } else null
    }
    LaunchedEffect(fingerDraw, viewer) { viewer?.fingerDraws = fingerDraw }
    // A hovering pen previews Trim before it touches.
    LaunchedEffect(sketcher.active, viewer) {
        viewer?.hoverInput = if (sketcher.active) {
            { x, y -> val cam = camera.value; if (x == null || y == null || cam == null) sketcher.endHover() else sketcher.hover(x, y, cam) }
        } else null
    }
    // Messages fade after a few seconds.
    LaunchedEffect(sketcher.message) {
        if (sketcher.message != null) { delay(4000); sketcher.message = null }
    }

    // ---- Timeline: add steps, change or delete earlier ones ----

    /** Applies a new step and adds it to the timeline. Returns "" or an error (nothing changed then). */
    /** Rebuilds the design from step [from] using [list]; one undo step. */
    /** Shows the design as it was just before step [index], to change that step. */
    /** Leaves a step unchanged and shows the finished design again. */
    // Project tool: a tap on the model copies that edge/face/corner into the sketch.
    sketcher.projectHandler = { x, y ->
        val cam = camera.value
        val sk = sketcher.sketch
        if (cam != null && sk != null) {
            val (origin, dir) = cam.ray(x, y)
            val owner = sketcher.editOf?.let { sketchOwner[it] } ?: activeComponent?.id ?: 1
            scope.launch {
                val items = try {
                    withContext(Dispatchers.Default) {
                        val sel = Selection.from(NativeCore.select(origin, dir, cam.mmPerPixelAt(cam.target) * 16, 7))
                        sel?.let { NativeCore.project(owner, sk.frame, it.ref.encode()) }
                    }
                } catch (t: Throwable) { CrashLog.error("project", t); null }
                if (items == null) sketcher.message = tx(R.string.tap_an_edge_face_or_corner) else sketcher.addProjected(items)
            }
        }
    }

    // ---- Extrude ----
    // ---- Move panel ----
    // ---- Joints ----
    /** Opens a joint step (by its feature index) for changes. */
    // ---- Revolve, fillet, chamfer, shell, hole, pattern, measure ----
    /** Outlines of what's been tapped, and the measuring line. */
    /** A sketch line near a screen point (for the revolve axis): u0, v0, u1, v1. */
    /** The visible finished sketch, and its piece, nearest a tap (within 30 px). */
    LaunchedEffect(Design.version) {
        if (Design.version == seenParams) return@LaunchedEffect
        seenParams = Design.version
        val broken = (sketcher.finished + listOfNotNull(sketcher.sketch)).count { !it.reevaluate() }
        if (features.isNotEmpty()) rebuild(features, 0, features[0].checkpoint, backToEnd = false)
        if (broken > 0) sketcher.message = tx(R.string.sketch_es_couldn_t_follow_the, (broken))
    }

    // ---- Timeline step menu: change, open sketch, delete ----
    /** Rolls the design back to just before step [index]; later steps wait. */
    /** Applies the steps after the marker again. */
    /** Switches a step off (or back on) and rebuilds from it. */
    // Taps on the model: joint spots, tool selections, or the face to sketch on.
    // ---- Print section: orientation, overhangs, support fins ----
    /** Shows the part turned for printing, its overhangs, and fins if wanted. */
    LaunchedEffect(tapMode, viewer) {
        viewer?.tapInput = when (tapMode) {
            "face" -> { x, y -> onFaceTap(x, y) }
            "joint" -> { x, y -> onJointTap(x, y) }
            "tool" -> { x, y -> onToolTap(x, y) }
            "print" -> { x, y -> onPrintTap(x, y) }
            else -> null
        }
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
            modifier = Modifier.fillMaxSize().semantics { contentDescription = tx(R.string.n_3d_view_one_finger_turns_two) },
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

        // Selected edges/faces and the measuring line, over the 3D view.
        camera.value?.let { cam ->
            val mark = Color(0xFFFF9F43)
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                for (segs in highlight) {
                    var k = 0
                    while (k + 5 < segs.size) {
                        val a = cam.project(doubleArrayOf(segs[k].toDouble(), segs[k + 1].toDouble(), segs[k + 2].toDouble()))
                        val b = cam.project(doubleArrayOf(segs[k + 3].toDouble(), segs[k + 4].toDouble(), segs[k + 5].toDouble()))
                        if (a != null && b != null) drawLine(mark, androidx.compose.ui.geometry.Offset(a[0], a[1]),
                            androidx.compose.ui.geometry.Offset(b[0], b[1]), strokeWidth = 5f)
                        k += 6
                    }
                }
                measureLine?.let { m ->
                    val a = cam.project(m.copyOfRange(0, 3)); val b = cam.project(m.copyOfRange(3, 6))
                    if (a != null && b != null) {
                        val pa = androidx.compose.ui.geometry.Offset(a[0], a[1]); val pb = androidx.compose.ui.geometry.Offset(b[0], b[1])
                        drawLine(mark, pa, pb, strokeWidth = 3f,
                            pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                        drawCircle(mark, 6f, pa); drawCircle(mark, 6f, pb)
                    }
                }
                // Construction planes: a see-through square with its name.
                for (pf in features.filterIsInstance<PlaneFeature>()) {
                    val f = pf.frame() ?: continue
                    val m = components.firstOrNull { it.id == pf.componentId }?.placement ?: NativeCore.IDENTITY
                    val half = 30.0
                    val corners = listOf(-1.0 to -1.0, 1.0 to -1.0, 1.0 to 1.0, -1.0 to 1.0).mapNotNull { (a, b) ->
                        val local = doubleArrayOf(f[0] + (f[3] * a + f[6] * b) * half, f[1] + (f[4] * a + f[7] * b) * half, f[2] + (f[5] * a + f[8] * b) * half)
                        cam.project(app.styluscad.sketch.applyPlacement(m, local))?.let { androidx.compose.ui.geometry.Offset(it[0], it[1]) }
                    }
                    if (corners.size == 4) {
                        val path = androidx.compose.ui.graphics.Path().apply {
                            moveTo(corners[0].x, corners[0].y); corners.drop(1).forEach { lineTo(it.x, it.y) }; close()
                        }
                        drawPath(path, Color(0xFFE3B341).copy(alpha = 0.10f))
                        drawPath(path, Color(0xFFE3B341), style = androidx.compose.ui.graphics.drawscope.Stroke(2f))
                    }
                }
                // Where a hole goes.
                val t = toolState
                if (t?.tool == SolidTool.Hole && t.holeFrame != null) {
                    val m = components.firstOrNull { it.id == t.componentId }?.placement ?: NativeCore.IDENTITY
                    cam.project(app.styluscad.sketch.applyPlacement(m, t.holeFrame.copyOfRange(0, 3)))?.let {
                        drawCircle(mark, 10f, androidx.compose.ui.geometry.Offset(it[0], it[1]), style = androidx.compose.ui.graphics.drawscope.Stroke(3f))
                    }
                }
            }
        }

        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
            // The layout adapts to the screen, like a website: phones (narrow)
            // get a compact bar and full-width panels; short screens scroll panels.
            val compact = maxWidth < 600.dp
            val short = maxHeight < 560.dp
            val screenHeight = maxHeight
            LaunchedEffect(compact) { if (compact) browserOpen = false }
            // Where bottom panels sit: right-hand card on big screens, full width on phones.
            @Composable fun panelSpot(scrolls: Boolean = true): Modifier {
                val place = if (compact) Modifier.align(Alignment.BottomCenter).padding(start = 8.dp, end = 8.dp, bottom = 64.dp).fillMaxWidth()
                else Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 72.dp)
                val maxH = if (compact) screenHeight * 0.55f else if (short) screenHeight - 96.dp else screenHeight - 160.dp
                val limited = place.heightIn(max = maxH)
                return if (scrolls) limited.verticalScroll(androidx.compose.foundation.rememberScrollState()) else limited
            }
            // A tool or panel open: undo cancels it (what it was about to change), then works as usual.
            fun panelOpen() = extrudeSketch != null || moveOpen || jointSettings != null || toolState != null
            fun canUndoNow() = if (sketcher.active) sketcher.canUndo else panelOpen() ||
                (designHistory.isNotEmpty() && editEndCp == 0 && marker < 0)
            fun undoAction() {
                if (!sketcher.active && panelOpen()) {
                    when {
                        toolState != null -> closeTool()
                        extrudeSketch != null -> cancelExtrude()
                        jointSettings != null -> cancelJoint()
                        moveOpen -> cancelMove()
                    }
                    sketcher.message = tx(R.string.cancelled_undo_again_to_undo_the)
                    return
                }
                if (sketcher.active) sketcher.undo()
                else scope.launch {
                    val snap0 = designHistory.lastOrNull() ?: return@launch
                    // Back to exactly where the engine was when the snapshot was taken.
                    val result = withContext(Dispatchers.Default) { NativeCore.undoTo(snap0.engineMark) }
                    if (result < 0) {
                        designHistory.clear()
                        sketcher.message = tx(R.string.can_t_undo_further_back_than)
                        return@launch
                    }
                    if (result == 1) withContext(Dispatchers.Default) { NativeCore.currentModel() }?.let { viewer?.setModel(it, fit = false) }
                    CrashLog.note("Undo")
                    designHistory.removeLastOrNull()?.let { snap ->
                        modelName = snap.name
                        features = snap.features
                        marker = snap.marker
                        sketcher.finished.clear(); sketcher.finished.addAll(snap.finished)
                        sketcher.hidden.clear(); sketcher.hidden.addAll(snap.hidden)
                        sketchCount = snap.sketches
                        extrudeCount = snap.extrudes
                        designKind = snap.kind
                        sketchOwner.clear(); sketchOwner.putAll(snap.owners)
                    }
                    refreshComponents()
                }
            
            }
            // Keyboard shortcuts (see Help → Pen, keys and shortcuts).
            DisposableEffect(Unit) {
                Shortcuts.handler = handler@{ e ->
                    if (e.isCtrlPressed) {
                        when (e.keyCode) {
                            android.view.KeyEvent.KEYCODE_Z -> { if (canUndoNow()) undoAction(); true }
                            android.view.KeyEvent.KEYCODE_S -> {
                                if (e.isShiftPressed) { saveAsMode = true; exportAsk = ExportFormat.Step } else saveProject(askWhere = false); true
                            }
                            android.view.KeyEvent.KEYCODE_O -> { guardUnsaved { openFile.launch(arrayOf("*/*")) }; true }
                            android.view.KeyEvent.KEYCODE_E -> { startExport(); true }
                            android.view.KeyEvent.KEYCODE_N -> { guardUnsaved { newDesignOpen = true }; true }
                            else -> false
                        }
                    } else when (e.keyCode) {
                        android.view.KeyEvent.KEYCODE_ESCAPE -> {
                            when {
                                toolState != null -> closeTool()
                                sketcher.active && sketcher.selection.isNotEmpty() -> { sketcher.selection.clear(); sketcher.selected = null }
                                sketcher.active -> { sketcher.cancelPicks(); sketcher.tool = SketchTool.Select }
                            }
                            true
                        }
                        android.view.KeyEvent.KEYCODE_FORWARD_DEL, android.view.KeyEvent.KEYCODE_DEL ->
                            if (sketcher.active && sketcher.selection.isNotEmpty()) { sketcher.deleteSelected(); true } else false
                        android.view.KeyEvent.KEYCODE_F -> { viewer?.fitView(); true }
                        android.view.KeyEvent.KEYCODE_F1 -> { helpOpen = true; true }
                        else -> {
                            if (e.unicodeChar.toChar() == '?') { helpOpen = true; return@handler true }
                            if (!sketcher.active) return@handler false
                            val tool = when (e.keyCode) {
                                android.view.KeyEvent.KEYCODE_L -> SketchTool.Line
                                android.view.KeyEvent.KEYCODE_A -> SketchTool.Arc
                                android.view.KeyEvent.KEYCODE_C -> SketchTool.Circle
                                android.view.KeyEvent.KEYCODE_R -> SketchTool.Rectangle
                                android.view.KeyEvent.KEYCODE_G -> SketchTool.Polygon
                                android.view.KeyEvent.KEYCODE_B -> SketchTool.Spline
                                android.view.KeyEvent.KEYCODE_S -> SketchTool.Select
                                android.view.KeyEvent.KEYCODE_D -> SketchTool.Dimension
                                android.view.KeyEvent.KEYCODE_T -> SketchTool.Trim
                                android.view.KeyEvent.KEYCODE_O -> SketchTool.Offset
                                android.view.KeyEvent.KEYCODE_K -> SketchTool.Constraint
                                else -> null
                            } ?: return@handler false
                            sketcher.tool = tool; sketcher.cancelPicks(); sketcher.selected = null
                            true
                        }
                    }
                }
                onDispose { Shortcuts.handler = null }
            }
            // The pen's side button: undo (Settings can switch this off).
            LaunchedEffect(viewer) {
                viewer?.onStylusButton = {
                    if (app.styluscad.model.AppSettings.penButtonUndo && !printMode) {
                        if (canUndoNow()) { CrashLog.note("Pen button: undo"); undoAction() } else sketcher.message = tx(R.string.nothing_to_undo_right_now)
                    }
                }
            }
            TopBar(
                p = p,
                dark = dark,
                fingerDraw = fingerDraw,
                title = if (isDirty()) "$modelName •" else modelName,
                menuOpen = menuOpen,
                onMenu = { menuOpen = true },
                onMenuDismiss = { menuOpen = false },
                onOpenFile = { menuOpen = false; if (printMode) exitPrint(); guardUnsaved { openFile.launch(arrayOf("*/*")) } },
                onOpenRecent = { u -> menuOpen = false; if (printMode) exitPrint(); guardUnsaved { openUri(Uri.parse(u)) } },
                onHelp = { menuOpen = false; helpOpen = true },
                onTestPart = {
                    menuOpen = false
                    if (printMode) exitPrint()
                    scope.launch {
                        val (cp, model) = withContext(Dispatchers.Default) {
                            val cp = NativeCore.checkpoint()
                            NativeCore.loadTestPart()
                            cp to NativeCore.currentModel()
                        }
                        rememberDesign()
                        sketcher.clearAll(); sketchOwner.clear()
                        refreshComponents()
                        viewer?.setModel(model)
                        modelName = tx(R.string.test_bracket)
                        features = listOf(TestPartFeature(cp))
                        marker = -1
                    }
                },
                onEngineCheck = { menuOpen = false; showChecks = true },
                onErrorLog = { menuOpen = false; logText = "LOG" to CrashLog.fullLog() },
                onPatchNotes = { menuOpen = false; notes = PatchNotes.load(context) to false },
                onExport = { startExport() },
                onInsert = {
                    menuOpen = false
                    if (printMode) exitPrint()
                    when {
                        designKind != DesignKind.Assembly ->
                            sketcher.message = tx(R.string.inserting_components_needs_an_assembly_d)
                        sketcher.active -> sketcher.message = tx(R.string.finish_the_sketch_first)
                        else -> insertFile.launch(arrayOf("*/*"))
                    }
                },
                onSave = { saveProject(askWhere = false) },
                onSaveAs = { menuOpen = false; if (sketcher.active) sketcher.message = tx(R.string.finish_the_sketch_before_saving) else { saveAsMode = true; exportAsk = ExportFormat.Step } },
                onNewDesign = { menuOpen = false; if (printMode) exitPrint(); guardUnsaved { newDesignOpen = true } },
                printMode = printMode,
                onPrintMode = { on -> if (on && !printMode) enterPrint() else if (!on && printMode) exitPrint() },
                sketching = sketcher.active,
                canUndo = canUndoNow(),
                canRedo = sketcher.active && sketcher.canRedo,
                onUndo = { undoAction() },
                onRedo = { sketcher.redo() },
                planeMenuOpen = planeMenuOpen,
                onSketch = { if (printMode) sketcher.message = tx(R.string.switch_to_design_to_sketch) else planeMenuOpen = true },
                onPlaneMenuDismiss = { planeMenuOpen = false },
                onPlane = { startSketch(it) },
                constructionPlanes = features.filterIsInstance<PlaneFeature>().map { it.label },
                onConstructionPlane = { name ->
                    planeMenuOpen = false
                    val pf = features.filterIsInstance<PlaneFeature>().firstOrNull { it.label == name }
                    val frame = pf?.frame()
                    if (pf == null || frame == null) sketcher.message = tx(R.string.that_plane_s_values_don_t)
                    else scope.launch {
                        withContext(Dispatchers.Default) { NativeCore.setActiveComponent(pf.componentId) }
                        refreshComponents()
                        val placement = components.firstOrNull { it.id == pf.componentId }?.placement ?: NativeCore.IDENTITY
                        sketcher.start(frame, name, placement)
                        viewer?.lookFrom(app.styluscad.sketch.rotate(placement, Frames.normal(frame)))
                        leftOpen = true; toolTab = "Sketch"
                    }
                },
                onFacePlane = {
                    planeMenuOpen = false
                    if (components.none { it.bodies > 0 }) sketcher.message = tx(R.string.there_s_no_part_to_sketch)
                    else { facePick = true; sketcher.message = tx(R.string.tap_a_flat_face_to_sketch) }
                },
                onFinishSketch = { finishSketch() },
                onFingerDraw = { fingerDraw = !fingerDraw },
                onTheme = { app.styluscad.model.AppSettings.updateDark(!dark) },
                onParameters = { parametersOpen = true },
                onSettings = { menuOpen = false; settingsOpen = true },
                compact = compact,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = if (compact) 6.dp else 12.dp, start = 6.dp, end = 6.dp),
            )

            // Own design: axis navigator plus a Views menu (named views, home, 90° turns).
            // Always below the top bar, so it never covers its buttons.
            Column(Modifier.align(Alignment.TopEnd).padding(top = if (compact) 68.dp else 80.dp, end = 8.dp), horizontalAlignment = Alignment.End) {
                ViewNavigator(
                    yawDeg = camYaw,
                    pitchDeg = camPitch,
                    colors = navigatorColors,
                    onView = { viewer?.showView(it) },
                    onOrbit = { dx, dy -> viewer?.orbitBy(dx, dy) },
                )
                Box {
                    BarButton(p, tx(R.string.views), enabled = true) { viewsMenuOpen = true }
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
                            tx(R.string.turn_90_left) to ViewStep.Left, tx(R.string.turn_90_right) to ViewStep.Right,
                            tx(R.string.turn_90_up) to ViewStep.Up, tx(R.string.turn_90_down) to ViewStep.Down,
                        )
                        steps.forEach { (label, step) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { viewsMenuOpen = false; viewer?.stepView(step) })
                        }
                        DropdownMenuItem(text = { Text(tx(R.string.fit_to_screen)) }, onClick = { viewsMenuOpen = false; viewer?.fitView() })
                        DropdownMenuItem(text = { Text(if (section.on) tx(R.string.section_view_on) else tx(R.string.section_view)) },
                            onClick = { viewsMenuOpen = false; sectionOpen = true; applySection(section.copy(on = true)) })
                    }
                }
            }

            if (!sketcher.active && !printMode) {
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
                        scope.launch { addStep(AddComponentFeature("Component ${components.size + 1}")) }
                    },
                    onRename = { id, name ->
                        scope.launch {
                            withContext(Dispatchers.Default) { NativeCore.renameComponent(id, name) }
                            refreshComponents()
                        }
                    },
                    onDelete = { id ->
                        scope.launch {
                            val error = addStep(DeleteComponentFeature(id, componentName(id)))
                            if (error.isNotEmpty()) sketcher.message = tx(R.string.the_last_component_can_t_be)
                        }
                    },
                    joints = joints.map { j -> "${j.kind.label}: ${componentName(j.movingId)} → ${componentName(j.fixedId)}" },
                    onEditJoint = { editJoint(it) },
                    onCheckFit = { checkFit() },
                    // Below the top bar, so it never covers its buttons.
                    modifier = Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 84.dp),
                )
            }


            // Left: sketch tools
            // The toolbox: Sketch, Solid and Print tabs in one fold-open panel.
            Box(Modifier.align(Alignment.CenterStart)) {
                if (!leftOpen) EdgeHandle(p, "›", tx(R.string.open_the_toolbox), leftEdge = true) { leftOpen = true }
                AnimatedVisibility(leftOpen, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
                    val idle = !sketcher.active && extrudeSketch == null && !moveOpen && jointSettings == null &&
                        toolState == null && editEndCp == 0
                    val canExtrude = idle && sketcher.finished.any { sketchVisible(it) && sketchOwner[it] == activeComponent?.id }
                    val hasBodies = components.any { it.bodies > 0 }
                    val tab = if (printMode) "Print" else toolTab
                    ToolDrawer(
                        p,
                        tabs = listOf("Sketch", "Solid", "Print"),
                        tab = tab,
                        onTab = { t ->
                            if (t == "Print") { if (!printMode) enterPrint() }
                            else { if (printMode) exitPrint(); toolTab = t }
                        },
                        groups = when (tab) { "Sketch" -> SketchGroups; "Solid" -> SolidGroups; else -> emptyList() },
                        enabled = when (tab) {
                            "Sketch" -> if (sketcher.active) SketchTool.entries.map { it.label }.toSet() else emptySet()
                            else -> buildSet {
                                if (canExtrude) { add("Extrude"); add("Revolve") }
                                if (idle && sketcher.finished.count { sketchVisible(it) } >= 2) { add("Sweep"); add("Loft") }
                                if (idle && hasBodies) {
                                    add("Fillet"); add("Chamfer"); add("Shell"); add("Hole"); add("Pattern"); add("Measure")
                                    add("Combine"); add("Press/pull"); add("Draft"); add("Split"); add("Mirror")
                                }
                                if (idle) add("Plane")
                                if (idle && activeComponent != null) add("Move")
                                if (idle && components.count { it.bodies > 0 } >= 2) add("Joint")
                            }
                        },
                        selected = when (tab) {
                            "Sketch" -> if (sketcher.active) sketcher.tool.label else null
                            else -> when {
                                extrudeSketch != null -> "Extrude"; moveOpen -> "Move"; jointSettings != null -> "Joint"
                                else -> toolState?.tool?.label
                            }
                        },
                        note = when (tab) {
                            "Sketch" -> if (sketcher.active) tx(R.string.pen_draws_the_rest_work_by) else tx(R.string.start_a_sketch_top_bar_first)
                            "Print" -> tx(R.string.turn_the_part_see_overhangs_add)
                            else -> if (hasBodies || canExtrude) tx(R.string.tap_a_tool_then_the_model) else tx(R.string.finish_a_sketch_first)
                        },
                        onSelect = { label ->
                            if (tab == "Sketch") {
                                SketchTool.entries.firstOrNull { it.label == label }?.let { sketcher.tool = it; sketcher.cancelPicks(); sketcher.selected = null }
                            } else when (label) {
                                "Extrude" -> startExtrude(); "Move" -> startMove(); "Joint" -> startJoint()
                                else -> SolidTool.entries.firstOrNull { t -> t.label == label }?.let { t -> startTool(t) }
                            }
                        },
                        compact = compact,
                    ) { leftOpen = false }
                }
            }

            // Design kind and body count under the top bar (outside sketches).
            if (sketcher.sketch == null) {
                Text(
                    tx(R.string.status_line, designKind.label, activeComponent?.name ?: "-",
                        when (bodyCount) { 0 -> tx(R.string.no_bodies_yet); 1 -> tx(R.string.n_1_body); else -> tx(R.string.n_bodies, bodyCount) }),
                    color = p.muted, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 80.dp),
                )
            }

            // Sketch status under the top bar.
            sketcher.sketch?.let { sk ->
                val dof = sk.degreesOfFreedom
                val done = dof == 0 && sk.entities.isNotEmpty()
                val what = if (sketcher.editOf != null) tx(R.string.editing_sketch_on, (sk.label)) else tx(R.string.sketch_on, (sk.label))
                val status = when {
                    sk.entities.isEmpty() -> tx(R.string.draw_with_the_pen, (what))
                    done -> tx(R.string.fully_constrained, (what))
                    else -> tx(R.string.degrees_of_freedom_left, (what), (sketcher.tool.label), (dof))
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
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 124.dp),
                ) {
                    Text(engineText(it) ?: it, color = p.text, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                }
            }

            if (sketcher.active) {
                SketchToolOptions(sketcher, sketchColors, panelSpot().widthIn(max = 520.dp))
            }

            if (printMode) {
                PrintPanel(
                    settings = printSettings, info = printInfo, pick = printPick, error = printError, colors = sketchColors,
                    onChange = { next ->
                        // Values apply when the keypad closes (Apply); other changes at once.
                        val typedDone = printSettings.field >= 0 && next.field < 0
                        if (typedDone || next.only != printSettings.only || next.triangle != printSettings.triangle) refreshPrint(next)
                        else printSettings = next
                    },
                    onKey = { key -> printSettings = printSettings.withKey(key, ::padInput) },
                    onPick = { printPick = it },
                    onTurn = { axis, deg -> refreshPrint(printSettings.turned(axis, deg), fit = true) },
                    onReset = { refreshPrint(PrintSettings(fields = printSettings.fields), fit = true) },
                    onSuggest = {
                        scope.launch {
                            busy = tx(R.string.finding_the_best_way_to_print)
                            val r = withContext(Dispatchers.Default) { NativeCore.printSuggest(printSettings.threshold) }
                            busy = null
                            if (r.size < 10) { printError = tx(R.string.nothing_to_turn); return@launch }
                            refreshPrint(printSettings.copy(rot = r.copyOf(9), supports = false), fit = true)
                            sketcher.message = if (r[9] < 1) tx(R.string.suggested_no_supports)
                                else tx(R.string.suggested_with_supports, Math.round(r[9]))
                        }
                    },
                    onSupports = { on -> refreshPrint(printSettings.copy(supports = on)) },
                    onExport = { label -> ExportFormat.entries.firstOrNull { it.label == label }?.let { startExport(it) } },
                    modifier = panelSpot(scrolls = false).then(if (compact) Modifier else Modifier.padding(bottom = 0.dp)),
                )
            }

            if (features.isNotEmpty() && !printMode) TimelineBar(
                p, features, timelineOpen, { timelineOpen = !timelineOpen },
                menuIndex = stepMenu, onStep = { stepMenu = it }, onDismissMenu = { stepMenu = -1 },
                onEdit = { editStep(it) }, onDelete = { stepMenu = -1; confirmDelete = it },
                onRename = { stepMenu = -1; renaming = it },
                marker = marker, onRollBack = { rollBack(it) }, onRollForward = { rollForward() }, onSuppress = { toggleSuppress(it) },
                modifier = Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp, start = if (compact) 8.dp else 140.dp, end = if (compact) 8.dp else 140.dp),
            )

            if (sectionOpen) {
                val shape = RoundedCornerShape(14.dp)
                Column(
                    panelSpot().then(if (compact) Modifier else Modifier.scaledWidth(280.dp))
                        .background(p.panel, shape).border(1.5.dp, p.accent, shape).padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(tx(R.string.section_view_2), color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(tx(R.string.shows_the_model_cut_open_nothing), color = p.muted, fontSize = 12.sp)
                    app.styluscad.feature.SectionOptions(section.axis, section.flip, sketchColors,
                        onAxis = { applySection(section.copy(axis = it)) }, onFlip = { applySection(section.copy(flip = it)) })
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SectionValueBox(section.offsetText, sketchColors)
                    }
                    app.styluscad.sketch.Keypad(true, sketchColors,
                        onKey = { key -> applySection(section.copy(offsetText = padInput(section.offsetText, section.fresh, key), fresh = false)) },
                        onCancel = { sectionOpen = false; applySection(section.copy(on = false)) },
                        onDone = { sectionOpen = false }, doneLabel = "Keep")
                    Text(tx(R.string.cancel_turns_the_section_off), color = p.muted, fontSize = 11.sp)
                }
            }

            toolState?.let { t ->
                val number = (features.getOrNull(t.editing)?.label)
                ToolPanel(
                    state = t,
                    title = number?.let { "Change $it" } ?: t.tool.label,
                    operations = allowedOperations(designKind, bodyCount),
                    error = toolError,
                    colors = sketchColors,
                    onChange = { changeTool(it) },
                    onKey = { key -> changeTool(t.withKey(key, ::padInput)) },
                    onCancel = { closeTool() },
                    onOk = { commitTool() },
                    modifier = panelSpot(),
                )
            }

            if (!compact) Text(
                if (sketcher.active) tx(R.string.pen_draw_tap_a_dimension_box)
                else tx(R.string.n_1_finger_orbit_2_fingers_pan),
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
                    modifier = panelSpot(),
                )
            }

            if (moveOpen) {
                MovePanel(
                    title = (if (moveEditing >= 0) tx(R.string.change_move) else tx(R.string.move)) + componentName(moveTargetId ?: 0),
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
                    modifier = panelSpot(),
                )
            }

            extrudeSketch?.let { sk ->
                val number = sketcher.finished.indexOf(sk) + 1
                ExtrudePanel(
                    title = (if (extrudeEditing >= 0) "Change " else "") + tx(R.string.extrude_sketch, (number), (sk.shortName)),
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
                    modifier = panelSpot(),
                )
            }

            busy?.let {
                Surface(color = p.panel, shape = RoundedCornerShape(12.dp), border = BorderStroke(1.dp, p.border),
                    modifier = Modifier.align(Alignment.Center)) {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(it, color = p.text, fontSize = 15.sp)
                        progress?.let { f ->
                            androidx.compose.material3.LinearProgressIndicator(progress = { f }, modifier = Modifier.width(240.dp))
                        }
                    }
                }
            }

            if (loadError != null) {
                Text(
                    tx(R.string.native_core_failed_to_load, (loadError)),
                    color = Color(0xFFFF9F43), fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }
        }

        if (showChecks) EngineChecksDialog(loadError) { showChecks = false }
        // Autosave: about every 30 s while there are unsaved changes and nothing is open.
        var autosaved by remember { mutableStateOf<Pair<List<Feature>, List<Any>>?>(null) }
        LaunchedEffect(Unit) {
            var lastTry = android.os.SystemClock.uptimeMillis()
            while (true) {
                delay(5_000)
                val minutes = app.styluscad.model.AppSettings.autosaveMinutes
                if (minutes == 0) { lastTry = android.os.SystemClock.uptimeMillis(); continue }
                if (android.os.SystemClock.uptimeMillis() - lastTry < minutes * 60_000L) continue
                val idle = busy == null && !sketcher.active && extrudeSketch == null && !moveOpen && jointSettings == null &&
                    toolState == null && editEndCp == 0 && !printMode && restoreOffer == null
                if (!idle || !isDirty() || (features to otherSettings()) == autosaved || (features.isEmpty() && sketcher.finished.isEmpty())) continue
                lastTry = android.os.SystemClock.uptimeMillis()
                val data = projectData()
                val error = try {
                    withContext(Dispatchers.IO) {
                        if (NativeCore.designIsMeshOnly()) "mesh" else ProjectFile.save(context, Uri.fromFile(autosaveFile), data)
                    }
                } catch (t: Throwable) { CrashLog.error("autosave", t); "failed" }
                if (error.isEmpty()) {
                    autosaveInfo.writeText("$modelName\n${java.text.SimpleDateFormat("HH:mm, d MMM", java.util.Locale.getDefault()).format(java.util.Date())}")
                    autosaved = data.features to otherSettings()
                    CrashLog.note("Autosaved")
                }
            }
        }
        restoreOffer?.let { (name, time) ->
            AlertDialog(
                onDismissRequest = {},
                title = { Text(tx(R.string.bring_back_your_unsaved_design)) },
                text = { Text(if (time.isNotEmpty()) tx(R.string.unsaved_when_closed_at, name, time) else tx(R.string.unsaved_when_closed, name)) },
                confirmButton = {
                    TextButton(onClick = {
                        restoreOffer = null
                        if (loadError == null) openProject(Uri.fromFile(autosaveFile), "$name.${ProjectFile.EXTENSION}", restored = true)
                    }) { Text(tx(R.string.restore)) }
                },
                dismissButton = { TextButton(onClick = { restoreOffer = null; dropAutosave() }) { Text(tx(R.string.discard)) } },
            )
        }
        if (meshOffer) AlertDialog(
            onDismissRequest = { meshOffer = false },
            title = { Text(tx(R.string.make_this_mesh_a_solid)) },
            text = { Text(tx(R.string.an_stl_is_only_triangles_so)) },
            confirmButton = { TextButton(onClick = { meshToSolid() }) { Text(tx(R.string.make_solid)) } },
            dismissButton = { TextButton(onClick = { meshOffer = false }) { Text(tx(R.string.keep_as_mesh)) } },
        )
        features.getOrNull(confirmDelete)?.let { step ->
            AlertDialog(
                onDismissRequest = { confirmDelete = -1 },
                title = { Text(tx(R.string.delete, (step.shownLabel))) },
                text = { Text(tx(R.string.steps_after_it_that_are_built)) },
                confirmButton = { TextButton(onClick = { val i = confirmDelete; confirmDelete = -1; deleteStep(i) }) { Text(tx(R.string.delete_2), color = Color(0xFFE5534B)) } },
                dismissButton = { TextButton(onClick = { confirmDelete = -1 }) { Text(tx(R.string.cancel)) } },
            )
        }
        features.getOrNull(renaming)?.let { step ->
            var name by remember(renaming) { mutableStateOf(step.customName ?: "") }
            AlertDialog(
                onDismissRequest = { renaming = -1 },
                title = { Text(tx(R.string.rename, (step.label))) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        androidx.compose.material3.OutlinedTextField(name, { name = it.take(40) }, singleLine = true,
                            placeholder = { Text(step.label) }, modifier = Modifier.fillMaxWidth())
                        Text(tx(R.string.leave_it_empty_to_go_back, (step.label)), fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val i = renaming; renaming = -1
                        features.getOrNull(i)?.let { f ->
                            rememberDesign()
                            features = features.toMutableList().also { it[i] = f.renamed(name) }
                        }
                    }) { Text(tx(R.string.ok)) }
                },
                dismissButton = { TextButton(onClick = { renaming = -1 }) { Text(tx(R.string.cancel)) } },
            )
        }
        exportAsk?.let { first ->
            val projectLabel = "Project"
            val labels = (if (saveAsMode) listOf(projectLabel) else emptyList()) + ExportFormat.entries.map { it.label }
            var chosen by remember { mutableStateOf(if (saveAsMode) projectLabel else first.label) }
            val asProject = chosen == projectLabel
            val format = ExportFormat.entries.firstOrNull { it.label == chosen } ?: first
            val ending = if (asProject) ProjectFile.EXTENSION else format.extension
            var name by remember { mutableStateOf(modelName.substringBeforeLast('.').ifBlank { "Design" }) }
            var choose by remember { mutableStateOf(false) }
            // Letters of any language, digits, space and . _ - only.
            val clean = name.trim().removeSuffix(".$ending").filter { it.isLetterOrDigit() || it in " ._-" }.trim()
            AlertDialog(
                onDismissRequest = { exportAsk = null },
                title = { Text(if (saveAsMode) tx(R.string.save_as) else "Export") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        app.styluscad.feature.Label("Format", sketchColors)
                        app.styluscad.feature.Segmented(labels, chosen, sketchColors) { chosen = it }
                        Text(if (asProject) tx(R.string.stylus_cad_project_stcad_everything_stay) else when (format) {
                            ExportFormat.Step -> tx(R.string.step_exact_solid_for_fusion_and)
                            ExportFormat.Stl -> tx(R.string.stl_triangle_mesh_for_any_slicer)
                            ExportFormat.ThreeMf -> tx(R.string.n_3mf_mesh_with_units_for_modern)
                            ExportFormat.Obj -> tx(R.string.obj_mesh_for_3d_and_render)
                            ExportFormat.Dxf -> dxfSketch()?.let { tx(R.string.dxf_2d_drawing_of, it.label) } ?: tx(R.string.no_sketch_to_export)
                        }, fontSize = 12.sp)
                        if (!asProject && (format == ExportFormat.Stl || format == ExportFormat.Obj)) {
                            // These formats carry no units: say which the numbers are in.
                            app.styluscad.feature.Label("Units in file", sketchColors)
                            app.styluscad.feature.Segmented(listOf("mm", "inch"), if (exportInches) "inch" else "mm", sketchColors) { exportInches = it == "inch" }
                            Text(if (exportInches) tx(R.string.stl_units_inch_note) else tx(R.string.stl_units_mm_note), fontSize = 12.sp)
                        }
                        app.styluscad.feature.Label("Name", sketchColors)
                        androidx.compose.material3.OutlinedTextField(name, { name = it.take(60) }, singleLine = true,
                            suffix = { Text(".$ending") }, modifier = Modifier.fillMaxWidth())
                        app.styluscad.feature.Label("Where", sketchColors)
                        val here = app.styluscad.model.AppSettings.saveLocationLabel()
                        app.styluscad.feature.Segmented(listOf(here, tx(R.string.choose)), if (choose) tx(R.string.choose) else here, sketchColors) { choose = it == tx(R.string.choose) }
                        Text(if (choose) tx(R.string.you_pick_the_folder_phone_sd)
                            else tx(R.string.the_default_place_can_be_changed), fontSize = 12.sp)
                    }
                },
                confirmButton = {
                    TextButton(enabled = clean.isNotEmpty(), onClick = {
                        if (asProject) {
                            exportAsk = null
                            val file = "$clean.${ProjectFile.EXTENSION}"
                            if (choose) saveProjectAs.launch(file)
                            else scope.launch {
                                val made = withContext(Dispatchers.IO) { app.styluscad.model.AppSettings.createFile(context, file) }
                                if (made != null) saveProjectTo(made, app.styluscad.model.AppSettings.saveLocationLabel()) else saveProjectAs.launch(file)
                            }
                        } else doExport(format, clean, choose)
                    }) { Text(if (asProject) "Save" else "Export") }
                },
                dismissButton = { TextButton(onClick = { exportAsk = null }) { Text(tx(R.string.cancel)) } },
            )
        }
        unsavedAsk?.let { action ->
            AlertDialog(
                onDismissRequest = { unsavedAsk = null },
                title = { Text(tx(R.string.save_changes_to, (modelName))) },
                text = { Text(tx(R.string.the_design_has_changes_that_aren)) },
                confirmButton = {
                    TextButton(onClick = { unsavedAsk = null; afterSave = action; saveProject(askWhere = false) }) { Text(tx(R.string.save)) }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { unsavedAsk = null; dropAutosave(); action() }) { Text(tx(R.string.don_t_save)) }
                        TextButton(onClick = { unsavedAsk = null }) { Text(tx(R.string.cancel)) }
                    }
                },
            )
        }
        if (helpOpen) app.styluscad.feature.HelpScreen { helpOpen = false }
        if (logText == null && restoreOffer == null) notes?.let { (list, fresh) -> PatchNotesDialog(list, fresh) { notes = null } }
        logText?.let { (kind, text) ->
            ErrorLogDialog(crashed = kind == "CRASH", text = text,
                onClear = { CrashLog.clear(); logText = "LOG" to CrashLog.fullLog() }) { CrashLog.markSeen(); logText = null }
        }
        if (parametersOpen) ParametersDialog(sketchColors, onDismiss = { parametersOpen = false }) { list ->
            parametersOpen = false
            Design.parameters.clear(); Design.parameters.addAll(list)
            Design.version++
        }
        // A new text size changes the screen density, which drops the open dialog window
        // (Compose rebuilds dialogs on a density change). Close and reopen it a frame later.
        val textScale = app.styluscad.model.AppSettings.textScale
        LaunchedEffect(textScale) {
            if (settingsOpen) {
                settingsOpen = false
                androidx.compose.runtime.withFrameNanos { }
                settingsOpen = true
            }
        }
        if (settingsOpen) SettingsDialog(sketchColors, app.styluscad.model.AppSettings.saveLocationLabel(),
            onPickFolder = { pickFolder.launch(null) },
            onResetFolder = { app.styluscad.model.AppSettings.updateFolder(context, null) }) { settingsOpen = false }
        fitResult?.let { text ->
            AlertDialog(
                onDismissRequest = { fitResult = null },
                confirmButton = { TextButton(onClick = { fitResult = null }) { Text(tx(R.string.ok)) } },
                title = { Text(tx(R.string.fit_check)) },
                text = { Text(text) },
            )
        }
        if (newDesignOpen) {
            AlertDialog(
                onDismissRequest = { newDesignOpen = false },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { newDesignOpen = false }) { Text(tx(R.string.cancel)) } },
                title = { Text(tx(R.string.new_design)) },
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
                                        refreshComponents()
                                        projectUri = null
                                        modelName = "Untitled"
                                        features = emptyList()
                                        marker = -1
                                        Design.reset()
                                        Design.unit = app.styluscad.model.AppSettings.unit
                                        sketchCount = 0
                                        extrudeCount = 0
                                        markClean()
                                        dropAutosave()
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
                confirmButton = { TextButton(onClick = { importError = null }) { Text(tx(R.string.ok)) } },
                title = { Text(tx(R.string.that_didn_t_work)) },
                text = { Text(engineText(message) ?: message) },
            )
        }
    }
    }
}
