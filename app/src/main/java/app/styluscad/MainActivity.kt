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

/** Keyboard shortcuts: the screen sets the handler; the activity passes key presses to it. */
object Shortcuts {
    var handler: ((android.view.KeyEvent) -> Boolean)? = null
}

class MainActivity : ComponentActivity() {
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
        setContent {
            // Dialogs and menus follow the app's own theme (Settings), so text stays readable.
            val dark = app.styluscad.model.AppSettings.dark
            androidx.compose.material3.MaterialTheme(colorScheme = if (dark) AppDarkScheme else AppLightScheme) { CadScreen(loadError) }
        }
    }
}

private val AppDarkScheme = androidx.compose.material3.darkColorScheme(
    primary = Color(0xFF4FB3FF), onPrimary = Color(0xFF0B1A26),
    background = Color(0xFF101317), onBackground = Color.White,
    surface = Color(0xFF1B2027), onSurface = Color.White, onSurfaceVariant = Color(0xFFE6EBF1),
    surfaceContainerHigh = Color(0xFF1B2027), surfaceContainer = Color(0xFF1B2027),
    outline = Color(0xFF2A313B),
)
private val AppLightScheme = androidx.compose.material3.lightColorScheme(
    primary = Color(0xFF1F6FB2), onPrimary = Color.White,
    background = Color(0xFFF4F6F8), onBackground = Color.Black,
    surface = Color.White, onSurface = Color.Black, onSurfaceVariant = Color(0xFF101317),
    surfaceContainerHigh = Color.White, surfaceContainer = Color.White,
    outline = Color(0xFFD3D9E0),
)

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

private val SketchTools = SketchTool.entries.map { it.label }

/** Tools in groups of the same kind; each group folds open like a menu. */
private val SketchGroups = listOf(
    "Draw" to listOf("Line", "Arc", "Circle", "Rectangle", "Polygon", "Spline"),
    "Edit" to listOf("Trim", "Offset", "Fillet", "Project"),
    "Constrain" to listOf("Dimension", "Constraint"),
    "Select" to listOf("Select"),
)
private val SolidGroups = listOf(
    "Create" to listOf("Extrude", "Revolve", "Sweep", "Loft", "Plane"),
    "Modify" to listOf("Fillet", "Chamfer", "Shell", "Hole", "Press/pull", "Draft"),
    "Combine" to listOf("Pattern", "Mirror", "Combine", "Split"),
    "Assemble" to listOf("Move", "Joint"),
    "Inspect" to listOf("Measure"),
)
private val SolidTools = listOf(
    "Extrude", "Revolve", "Sweep", "Loft", "Fillet", "Chamfer", "Shell", "Hole", "Pattern", "Mirror", "Combine", "Press/pull", "Draft", "Split",
    "Plane", "Move", "Joint", "Measure",
)

@Composable
private fun CadScreen(loadError: String?) {
    val dark = app.styluscad.model.AppSettings.dark
    var fingerDraw by remember { mutableStateOf(false) }
    var leftOpen by remember { mutableStateOf(false) }
    var rightOpen by remember { mutableStateOf(false) } // (one toolbox now; kept for older call sites)
    // The toolbox tab: Sketch, Solid or Print.
    var toolTab by remember { mutableStateOf("Solid") }
    var timelineOpen by remember { mutableStateOf(false) }
    var showChecks by remember { mutableStateOf(false) }
    // Error log: opens by itself after a crash, or from the ≡ menu.
    var logText by remember { mutableStateOf(CrashLog.pendingReport()?.let { "CRASH" to it }) }
    // Patch notes: the newest update once after installing a new build; all of them from the menu.
    val notesContext = LocalContext.current
    var notes by remember {
        mutableStateOf(if (PatchNotes.shouldShow(notesContext)) PatchNotes.load(notesContext).take(1).takeIf { it.isNotEmpty() }?.let { it to true } else null)
    }
    var viewer by remember { mutableStateOf<ModelViewer?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var modelName by remember { mutableStateOf("Untitled") }
    // The design's history; every step can be rebuilt (see feature/Timeline.kt).
    var features by remember { mutableStateOf(emptyList<Feature>()) }
    // Print setup (orientation, fin settings), saved with the project.
    var printSettings by remember { mutableStateOf(PrintSettings()) }
    // Rolled back: only steps before this index are applied (-1 = all of them).
    var marker by remember { mutableStateOf(-1) }
    // Timeline rebuild progress (0..1), shown with the busy message.
    var progress by remember { mutableStateOf<Float?>(null) }
    var busy by remember { mutableStateOf<String?>(null) }
    // After opening an STL: offer to make it an editable solid.
    var meshOffer by remember { mutableStateOf(false) }
    var importError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val camera = remember { mutableStateOf<CameraState?>(null) }
    val camYaw = camera.value?.yawDeg ?: -45.0
    val camPitch = camera.value?.pitchDeg ?: 35.26
    val sketcher = remember { SketchController() }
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
    var planeMenuOpen by remember { mutableStateOf(false) }
    var sketchCount by remember { mutableStateOf(0) }
    var extrudeCount by remember { mutableStateOf(0) }
    var designKind by remember { mutableStateOf(DesignKind.Part) }
    var bodyCount by remember { mutableStateOf(0) } // bodies in the active component
    var newDesignOpen by remember { mutableStateOf(false) }
    var parametersOpen by remember { mutableStateOf(false) }
    var helpOpen by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }

    // Components (from the C++ core) and which component each sketch belongs to.
    var components by remember { mutableStateOf(listOf(NativeCore.ComponentInfo(1, tx(R.string.component_1), 0, true, true))) }
    val sketchOwner = remember { mutableStateMapOf<Sketch, Int>() }
    var browserOpen by remember { mutableStateOf(true) }
    val joints = features.filterIsInstance<JointFeature>().map { it.record }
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
    fun componentName(id: Int) = components.firstOrNull { it.id == id }?.name ?: "?"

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
        val name: String, val features: List<Feature>, val finished: List<Sketch>,
        val hidden: List<Sketch>, val sketches: Int, val extrudes: Int,
        val kind: DesignKind, val owners: Map<Sketch, Int>, val marker: Int,
        // Where the engine's undo history was when this was taken; undo goes back exactly there.
        val engineMark: Long,
    )
    val designHistory = remember { mutableStateListOf<DesignSnapshot>() }
    fun rememberDesign() {
        designHistory += DesignSnapshot(modelName, features, sketcher.finished.toList(),
            sketcher.hidden.toList(), sketchCount, extrudeCount, designKind, sketchOwner.toMap(), marker,
            runCatching { NativeCore.undoMark() }.getOrDefault(-1L))
        // The engine keeps 30 steps; older app snapshots couldn't be matched anyway.
        while (designHistory.size > 30) designHistory.removeAt(0)
    }
    /** Next number for a step's label, e.g. Fillet 3. */
    fun nextNumber(kind: Class<out Feature>) = features.count { kind.isInstance(it) } + 1

    // Copies of imported/inserted geometry, so the timeline can rebuild them.
    val timelineDir = remember { File(context.filesDir, "timeline").apply { mkdirs() } }
    /**
     * Deletes copies of imported geometry that nothing uses any more: not the
     * open design, nor anything undo could bring back. (Saved projects carry
     * their own copies, so they don't depend on these files.)
     */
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
    // At start nothing is open yet, so leftovers from earlier sessions go.
    LaunchedEffect(Unit) { cleanTimelineFiles() }

    fun keepBrep(componentId: Int): String? {
        val file = File(timelineDir, "g${System.nanoTime()}.brep")
        return if (NativeCore.saveComponentBrep(componentId, file.absolutePath).isEmpty()) file.absolutePath else null
    }
    @Suppress("UNUSED_VARIABLE") val sketchVersion = sketcher.version
    val p = if (dark) Dark else Light
    val navigatorColors = if (dark) {
        NavigatorColors(Color(0xCC1B2027), Color(0xFF2A313B), Color(0xFFE6EBF1))
    } else {
        NavigatorColors(Color(0xCCFFFFFF), Color(0xFFD3D9E0), Color(0xFF101317))
    }
    var viewsMenuOpen by remember { mutableStateOf(false) }

    // Section view: display only; the design isn't changed.
    data class SectionState(val on: Boolean = false, val axis: Int = 1, val offsetText: String = "0", val flip: Boolean = false, val fresh: Boolean = true)
    var section by remember { mutableStateOf(SectionState()) }
    var sectionOpen by remember { mutableStateOf(false) }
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

    // Start with an empty design; the test bracket is in the menu.
    LaunchedEffect(viewer) { viewer?.clearModel() }

    // Opening a file: copy it into the app's cache (Android hands us a
    // content link, not a path), then let the C++ core read it.
    // ---- Projects (.stcad) ----
    var projectUri by remember { mutableStateOf<Uri?>(null) }

    // ---- Unsaved changes and autosave ----
    // What the design looked like when last saved or opened; anything else is unsaved.
    var savedFeatures by remember { mutableStateOf<List<Feature>?>(emptyList()) }
    var savedSketches by remember { mutableStateOf(0) }
    // Everything else saved in the project: units, grid, parameters, print setup, hidden sketches.
    fun otherSettings(): List<Any> = listOf(app.styluscad.model.Design.unit, app.styluscad.model.Design.gridSnap,
        app.styluscad.model.Design.gridStep, app.styluscad.model.Design.parameters.toList(), printSettings,
        sketcher.hidden.toSet(), modelName)
    var savedOther by remember { mutableStateOf<List<Any>>(emptyList()) }
    fun isDirty() = features != savedFeatures || sketcher.finished.size != savedSketches ||
        (savedOther.isNotEmpty() && otherSettings() != savedOther)
    fun markClean() {
        savedFeatures = features; savedSketches = sketcher.finished.size; savedOther = otherSettings()
        cleanTimelineFiles()
    }
    // The fresh, empty design counts as saved.
    LaunchedEffect(Unit) { if (savedOther.isEmpty()) savedOther = otherSettings() }
    val autosaveDir = remember { File(context.filesDir, "autosave").apply { mkdirs() } }
    val autosaveFile = File(autosaveDir, "autosave.${ProjectFile.EXTENSION}")
    val autosaveInfo = File(autosaveDir, "autosave.txt")
    fun dropAutosave() { autosaveFile.delete(); autosaveInfo.delete() }
    // A design left unsaved last time (crash or closed app): offered back on start.
    var restoreOffer by remember {
        mutableStateOf(if (autosaveFile.exists() && autosaveInfo.exists()) autosaveInfo.readLines().let { (it.getOrNull(0) ?: "Untitled") to (it.getOrNull(1) ?: "") } else null)
    }
    // Before New design / Open: what to do once the user has chosen about unsaved changes.
    var unsavedAsk by remember { mutableStateOf<(() -> Unit)?>(null) }
    var afterSave by remember { mutableStateOf<(() -> Unit)?>(null) }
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

    val saveProjectAs = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? -> if (uri != null) saveProjectTo(uri) else afterSave = null }

    // Settings: a folder to save in (phone or SD card); access is kept after restarts.
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree != null) {
            app.styluscad.model.AppSettings.updateFolder(context, tree)
            sketcher.message = tx(R.string.files_will_be_saved_in, (app.styluscad.model.AppSettings.saveLocationLabel()))
        }
    }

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

    // Insert another project or a STEP file as a new component (assemblies).
    val insertFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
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

    val openUriRef = remember { mutableStateOf<((Uri) -> Unit)?>(null) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            // Keep access, so it can be opened again from Recent files.
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            runCatching { context.contentResolver.takePersistableUriPermission(uri, android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
            openUriRef.value?.invoke(uri)
        }
    }
    fun openUri(uri: Uri) {
        if (loadError != null) return
        val name = displayName(context, uri) ?: run { sketcher.message = tx(R.string.that_file_can_t_be_reached); app.styluscad.model.AppSettings.forgetRecent(uri.toString()); return }
        app.styluscad.model.AppSettings.addRecent(uri.toString(), name)
        val ext0 = name.substringAfterLast('.', "").lowercase()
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
    SideEffect { openUriRef.value = { u -> openUri(u) } }

    /** STL → editable solid: the result becomes the design's first step, like a STEP import. */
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
    var exportFormat by remember { mutableStateOf<ExportFormat?>(null) }
    fun exportTo(format: ExportFormat, uri: Uri, where: String? = null) {
        busy = tx(R.string.exporting, (format.label))
        scope.launch {
            val error = withContext(Dispatchers.IO) { Exporter.export(context, format, uri) }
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
    // Used only when the save location can't be written (then the user picks a place).
    val saveFile = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri: Uri? ->
        val format = exportFormat ?: return@rememberLauncherForActivityResult
        exportFormat = null
        if (uri != null) exportTo(format, uri)
    }
    // Export: one dialog for format, name and place.
    var exportAsk by remember { mutableStateOf<ExportFormat?>(null) }
    // Save as: the same window, with the editable project format first.
    var saveAsMode by remember { mutableStateOf(false) }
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

    // Big models get a coarse copy for smooth orbiting (made in the background).
    var coarseJob by remember { mutableStateOf<Job?>(null) }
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

    // The finished design while an earlier step is being changed (0 = not editing).
    var editEndCp by remember { mutableStateOf(0) }

    /** Applies a new step and adds it to the timeline. Returns "" or an error (nothing changed then). */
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

    /** Rebuilds the design from step [from] using [list]; one undo step. */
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

    /** Shows the design as it was just before step [index], to change that step. */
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

    /** Leaves a step unchanged and shows the finished design again. */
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

    // Sketch on a face: the next tap picks a flat face.
    var facePick by remember { mutableStateOf(false) }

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

    // ---- Extrude ----
    var extrudeEditing by remember { mutableStateOf(-1) }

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

    // ---- Move panel ----
    var moveOpen by remember { mutableStateOf(false) }
    var moveSettings by remember { mutableStateOf(MoveSettings()) }
    var moveError by remember { mutableStateOf<String?>(null) }
    var moveJob by remember { mutableStateOf<Job?>(null) }
    var moveEditing by remember { mutableStateOf(-1) }
    val moveTargetId = (features.getOrNull(moveEditing) as? MoveFeature)?.componentId ?: activeComponent?.id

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

    // ---- Joints ----
    var jointJob by remember { mutableStateOf<Job?>(null) }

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

    /** Opens a joint step (by its feature index) for changes. */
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

    // ---- Revolve, fillet, chamfer, shell, hole, pattern, measure ----
    var toolState by remember { mutableStateOf<ToolState?>(null) }
    var toolError by remember { mutableStateOf<String?>(null) }
    var toolJob by remember { mutableStateOf<Job?>(null) }
    var revolveSketch by remember { mutableStateOf<Sketch?>(null) }
    var highlight by remember { mutableStateOf<List<FloatArray>>(emptyList()) }
    var measureLine by remember { mutableStateOf<DoubleArray?>(null) }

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

    /** Outlines of what's been tapped, and the measuring line. */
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

    /** A sketch line near a screen point (for the revolve axis): u0, v0, u1, v1. */
    /** The visible finished sketch, and its piece, nearest a tap (within 30 px). */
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
    var seenParams by remember { mutableStateOf(Design.version) }
    LaunchedEffect(Design.version) {
        if (Design.version == seenParams) return@LaunchedEffect
        seenParams = Design.version
        val broken = (sketcher.finished + listOfNotNull(sketcher.sketch)).count { !it.reevaluate() }
        if (features.isNotEmpty()) rebuild(features, 0, features[0].checkpoint, backToEnd = false)
        if (broken > 0) sketcher.message = tx(R.string.sketch_es_couldn_t_follow_the, (broken))
    }

    // ---- Timeline step menu: change, open sketch, delete ----
    var stepMenu by remember { mutableStateOf(-1) }
    // Timeline: the step waiting for a delete confirmation, and the one being renamed.
    var confirmDelete by remember { mutableStateOf(-1) }
    var renaming by remember { mutableStateOf(-1) }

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

    /** Rolls the design back to just before step [index]; later steps wait. */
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

    /** Applies the steps after the marker again. */
    fun rollForward() {
        val m = marker
        if (m < 0) return
        rememberDesign() // undo goes back to the rolled-back design
        marker = -1
        if (m >= features.size) { NativeCore.beginBatch(); NativeCore.endBatch(); return }
        scope.launch { rebuild(features, m, features[m].checkpoint, backToEnd = false, remember = false) }
    }

    /** Switches a step off (or back on) and rebuilds from it. */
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

    // Taps on the model: joint spots, tool selections, or the face to sketch on.
    // ---- Print section: orientation, overhangs, support fins ----
    var printMode by remember { mutableStateOf(false) }
    var printInfo by remember { mutableStateOf<DoubleArray?>(null) }
    var printError by remember { mutableStateOf<String?>(null) }
    var printPick by remember { mutableStateOf(PrintPick.None) }
    var printJob by remember { mutableStateOf<Job?>(null) }

    /** Shows the part turned for printing, its overhangs, and fins if wanted. */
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

    val tapMode = when {
        printMode && printPick != PrintPick.None -> "print"
        facePick -> "face"
        (jointSettings?.step ?: 0) in 1..2 -> "joint"
        toolState != null && (toolState?.tool != SolidTool.Revolve || toolState?.revolve?.axis == 2) -> "tool"
        else -> ""
    }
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
                    Text(it, color = p.text, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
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
                    panelSpot().then(if (compact) Modifier else Modifier.width(280.dp))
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
                        }, fontSize = 12.sp)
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
private fun BarButton(p: Palette, label: String, enabled: Boolean, highlighted: Boolean = false, onClick: () -> Unit) = WithTip(label) {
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

@Composable
private fun EdgeHandle(p: Palette, arrow: String, description: String, leftEdge: Boolean, onClick: () -> Unit) {
    val shape = if (leftEdge) RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
    else RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(width = 32.dp, height = 120.dp)
            .clip(shape)
            .background(p.panel)
            .border(1.dp, p.border, shape)
            .semantics { contentDescription = description }
            .clickable(onClickLabel = description, onClick = onClick),
    ) {
        Text(arrow, color = p.muted, fontSize = 20.sp)
    }
}

@Composable
private fun ToolDrawer(
    p: Palette,
    tabs: List<String>,
    tab: String,
    onTab: (String) -> Unit,
    groups: List<Pair<String, List<String>>>,
    enabled: Set<String>,
    selected: String?,
    note: String,
    onSelect: (String) -> Unit,
    compact: Boolean = false,
    onClose: () -> Unit,
) {
    // One group open at a time; the one holding the current tool starts open.
    var open by remember(tab) { mutableStateOf(groups.firstOrNull { selected in it.second }?.first ?: groups.firstOrNull()?.first ?: "") }
    LaunchedEffect(selected) { groups.firstOrNull { selected in it.second }?.let { open = it.first } }
    Surface(
        color = p.panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, p.border),
        modifier = Modifier.padding(horizontal = 8.dp),
    ) {
      Row(Modifier.height(IntrinsicSize.Min)) {
        // Tab rail: × on top, then Sketch, Solid, Print stacked vertically.
        Column(
            Modifier.width(if (compact) 46.dp else 62.dp).fillMaxHeight().background(p.selectedFill.copy(alpha = 0.35f)).padding(if (compact) 2.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(36.dp).clip(CircleShape).clickable(onClickLabel = "Close", onClick = onClose),
            ) { Text("×", color = p.muted, fontSize = 18.sp) }
            tabs.forEach { t ->
                val on = t == tab
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().height(if (compact) 52.dp else 48.dp).clip(RoundedCornerShape(8.dp))
                        .background(if (on) p.panel else Color.Transparent)
                        .then(if (on) Modifier.border(1.dp, p.accent, RoundedCornerShape(8.dp)) else Modifier)
                        .semantics { contentDescription = "$t tools" }
                        .clickable { onTab(t) },
                ) {
                    if (compact) {
                        // Phones: a symbol with a small name under it.
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(when (t) { "Sketch" -> "✎"; "Solid" -> "◼"; else -> "⎙" }, color = if (on) p.accent else p.muted, fontSize = 18.sp)
                            Text(shown(t), color = if (on) p.accent else p.muted, fontSize = 9.sp, maxLines = 1)
                        }
                    } else {
                        Text(shown(t), color = if (on) p.accent else p.muted, fontSize = 12.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                    }
                }
            }
        }
        Box(Modifier.width(1.dp).fillMaxHeight().background(p.border))
        // Scrolls when the list is taller than the screen.
        Column(Modifier.width(if (compact) 116.dp else 136.dp).verticalScroll(rememberScrollState()).padding(if (compact) 4.dp else 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
            groups.forEach { (group, tools) ->
                val single = tools.size == 1
                val expanded = open == group && !single
                val current = tools.firstOrNull { it == selected }
                // Group header: ☰ name ▸ (a one-tool group is just the tool).
                if (single) {
                    ToolRow(p, tools[0], tools[0] in enabled, tools[0] == selected, indent = false) { onSelect(tools[0]) }
                } else {
                    Row(
                        Modifier.fillMaxWidth().height(40.dp).clip(RoundedCornerShape(10.dp))
                            .background(if (current != null && !expanded) p.selectedFill else Color.Transparent)
                            .clickable { open = if (expanded) "" else group }
                            .padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("☰", color = p.muted, fontSize = 13.sp)
                        Column(Modifier.weight(1f).padding(start = 6.dp)) {
                            Text(shown(group), color = p.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            if (current != null && !expanded) Text(current, color = p.accent, fontSize = 10.sp)
                        }
                        Text(if (expanded) "▾" else "▸", color = p.muted, fontSize = 12.sp)
                    }
                }
                if (expanded) tools.forEach { tool ->
                    ToolRow(p, tool, tool in enabled, tool == selected, indent = true) { onSelect(tool) }
                }
            }
            Text(tx(R.string.long_press_a_tool_for_help, (note)), color = p.muted, fontSize = 10.sp, modifier = Modifier.padding(4.dp))
        }
        }
    }
}

/** One tool in a drawer; long-press (or hover the pen) for what it does. */
@Composable
private fun ToolRow(p: Palette, tool: String, on: Boolean, isSelected: Boolean, indent: Boolean, onClick: () -> Unit) = WithTip(tool) {
    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) p.selectedFill else Color.Transparent)
            .clickable(enabled = on, onClick = onClick)
            .padding(start = if (indent) 22.dp else 6.dp),
    ) {
        Text(shown(tool), color = if (on) p.text else p.muted.copy(alpha = 0.6f), fontSize = 13.sp,
            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/**
 * The design's steps, oldest first. Tap a step for its menu: change its
 * values (or open its sketch), or delete it; later steps are rebuilt.
 * Steps that failed in the last rebuild are red.
 */
@Composable
private fun TimelineBar(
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
                                step.error?.let { DropdownMenuItem(text = { Text(it, color = failed, fontSize = 13.sp) }, onClick = onDismissMenu) }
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

@Composable
private fun EngineChecksDialog(loadError: String?, onDismiss: () -> Unit) {
    var lines by remember { mutableStateOf(listOf(tx(R.string.running))) }
    LaunchedEffect(Unit) {
        lines = withContext(Dispatchers.Default) {
            val page = Os.sysconf(OsConstants._SC_PAGESIZE) / 1024
            if (loadError != null) listOf(tx(R.string.fail_native_core, (loadError)))
            else listOf(tx(R.string.open_cascade_page_size_kb, (NativeCore.occtVersion()), (page))) +
                NativeCore.runChecks().map { "${if (it.passed) "PASS" else "FAIL"}  ${it.name}: ${it.message}" }
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(tx(R.string.close)) } },
        title = { Text(tx(R.string.engine_check)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { lines.forEach { Text(it, fontSize = 14.sp) } } },
    )
}

/** The error log: after a crash it opens by itself; also from the ≡ menu. */
@Composable
private fun ErrorLogDialog(crashed: Boolean, text: String, onClear: () -> Unit, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (crashed) tx(R.string.the_app_closed_unexpectedly) else tx(R.string.error_log_2)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (crashed) tx(R.string.here_s_what_happened_copy_or)
                    else tx(R.string.recent_actions_and_the_last_crash),
                    fontSize = 13.sp,
                )
                Box(Modifier.heightIn(max = 320.dp).fillMaxWidth().verticalScroll(rememberScrollState())) {
                    Text(text, fontSize = 11.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                }
                if (copied) Text(tx(R.string.copied), fontSize = 12.sp)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(text)); copied = true }) { Text(tx(R.string.copy)) }
                TextButton(onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, tx(R.string.error_log_subject))
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(android.content.Intent.createChooser(send, tx(R.string.share_error_log)))
                }) { Text(tx(R.string.share)) }
                TextButton(onClick = onDismiss) { Text(tx(R.string.close)) }
            }
        },
        dismissButton = { if (!crashed) TextButton(onClick = onClear) { Text(tx(R.string.clear)) } },
    )
}

/** The file name the user sees, e.g. "bracket.step". */
private fun displayName(context: android.content.Context, uri: Uri): String? =
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
