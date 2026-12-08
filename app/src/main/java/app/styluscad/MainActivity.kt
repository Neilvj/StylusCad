package app.styluscad

import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import app.styluscad.viewport.AxisTriad
import app.styluscad.viewport.CubeColors
import app.styluscad.viewport.ModelViewer
import app.styluscad.viewport.ViewCube
import com.google.android.filament.Filament
import kotlinx.coroutines.Dispatchers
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
private val SolidTools = listOf("Extrude", "Revolve", "Fillet", "Chamfer", "Shell", "Hole", "Pattern", "Combine")

@Composable
private fun CadScreen(loadError: String?) {
    var dark by remember { mutableStateOf(true) }
    var fingerDraw by remember { mutableStateOf(false) }
    var leftOpen by remember { mutableStateOf(false) }
    var rightOpen by remember { mutableStateOf(false) }
    var timelineOpen by remember { mutableStateOf(false) }
    var showChecks by remember { mutableStateOf(false) }
    var viewer by remember { mutableStateOf<ModelViewer?>(null) }
    var camYaw by remember { mutableStateOf(-45.0) }
    var camPitch by remember { mutableStateOf(35.26) }
    val p = if (dark) Dark else Light
    val cubeColors = if (dark) {
        CubeColors(Color(0xFF222831), Color(0xFF3A4350), Color(0xFF8FA3B8), Color(0xFFE6EBF1), p.accent)
    } else {
        CubeColors(Color(0xFFDDE3E9), Color(0xFFFFFFFF), Color(0xFF5B6672), Color(0xFF101317), p.accent)
    }

    // Mesh the part on a worker thread, then hand it to the viewer.
    LaunchedEffect(viewer) {
        val v = viewer ?: return@LaunchedEffect
        if (loadError != null) return@LaunchedEffect
        val mesh = withContext(Dispatchers.Default) {
            Triple(NativeCore.testPartVertices(), NativeCore.testPartIndices(), NativeCore.testPartBounds())
        }
        v.setMesh(mesh.first, mesh.second, mesh.third)
    }
    LaunchedEffect(dark, viewer) { viewer?.setDarkTheme(dark) }
    DisposableEffect(Unit) { onDispose { viewer?.destroy() } }

    Box(Modifier.fillMaxSize().background(p.background)) {
        AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).also { surface ->
                    viewer = ModelViewer(surface).apply {
                        onCameraChanged = { yaw, pitch -> camYaw = yaw; camPitch = pitch }
                    }
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            TopBar(
                p = p,
                dark = dark,
                fingerDraw = fingerDraw,
                onMenu = { showChecks = true },
                onFingerDraw = { fingerDraw = !fingerDraw },
                onTheme = { dark = !dark },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
            )

            ViewCube(
                yawDeg = camYaw,
                pitchDeg = camPitch,
                colors = cubeColors,
                onView = { viewer?.showView(it) },
                onStep = { viewer?.stepView(it) },
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp),
            )

            AxisTriad(camYaw, camPitch, Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 44.dp))

            // Left: sketch tools
            Box(Modifier.align(Alignment.CenterStart)) {
                if (!leftOpen) EdgeHandle(p, "›", "Open sketch tools", leftEdge = true) { leftOpen = true }
                AnimatedVisibility(leftOpen, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
                    ToolDrawer(p, "SKETCH", SketchTools, "Coming in Phase 4") { leftOpen = false }
                }
            }
            // Right: solid features
            Box(Modifier.align(Alignment.CenterEnd)) {
                if (!rightOpen) EdgeHandle(p, "‹", "Open solid features", leftEdge = false) { rightOpen = true }
                AnimatedVisibility(rightOpen, enter = slideInHorizontally { it }, exit = slideOutHorizontally { it }) {
                    ToolDrawer(p, "SOLID", SolidTools, "Coming in Phases 5–6") { rightOpen = false }
                }
            }

            Timeline(p, timelineOpen, { timelineOpen = !timelineOpen }, Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp))

            Text(
                "1 finger: orbit · 2 fingers: pan and zoom · double-tap: fit",
                color = p.muted, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            )

            if (loadError != null) {
                Text(
                    "Native core failed to load:\n$loadError",
                    color = Color(0xFFFF9F43), fontSize = 15.sp,
                    modifier = Modifier.align(Alignment.Center).padding(32.dp),
                )
            }
        }

        if (showChecks) EngineChecksDialog(loadError) { showChecks = false }
    }
}

@Composable
private fun TopBar(
    p: Palette,
    dark: Boolean,
    fingerDraw: Boolean,
    onMenu: () -> Unit,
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
            BarButton(p, "≡", enabled = true, onClick = onMenu)
            Text("Test bracket", color = p.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 12.dp))
            BarButton(p, "Undo", enabled = false) {}
            BarButton(p, "Redo", enabled = false) {}
            Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(28.dp).background(p.border))
            BarButton(p, if (fingerDraw) "Finger draw: on" else "Finger draw: off", enabled = true,
                highlighted = fingerDraw, onClick = onFingerDraw)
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
private fun ToolDrawer(p: Palette, title: String, tools: List<String>, note: String, onClose: () -> Unit) {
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
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxWidth().height(44.dp).clip(RoundedCornerShape(10.dp)),
                ) { Text(tool, color = p.muted.copy(alpha = 0.6f), fontSize = 13.sp) }
            }
            Text(note, color = p.muted, fontSize = 11.sp, modifier = Modifier.padding(4.dp))
        }
    }
}

@Composable
private fun Timeline(p: Palette, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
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
                listOf("Box", "Cylinder", "Cut").forEachIndexed { i, step ->
                    val last = i == 2
                    Box(
                        Modifier.clip(RoundedCornerShape(8.dp))
                            .background(if (last) p.selectedFill else p.background)
                            .border(1.dp, if (last) p.accent else p.border, RoundedCornerShape(8.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) { Text(step, color = p.text, fontSize = 12.sp) }
                }
            } else {
                repeat(3) { i ->
                    Box(Modifier.size(8.dp).clip(CircleShape).background(if (i == 2) p.accent else p.muted))
                }
                Text("3 steps", color = p.muted, fontSize = 12.sp)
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
