package app.styluscad.viewport

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Colours the cube needs from the current theme. */
data class CubeColors(val face: Color, val faceLit: Color, val edge: Color, val text: Color, val accent: Color)

/** Screen projection for a camera at (yaw, pitch), Z up. x right, y down. */
private class Projector(yawDeg: Double, pitchDeg: Double) {
    // Direction from the target to the eye.
    val ex: Double; val ey: Double; val ez: Double
    private val rx: Double; private val ry: Double
    private val ux: Double; private val uy: Double; private val uz: Double

    init {
        val y = yawDeg * PI / 180; val p = pitchDeg * PI / 180
        ex = cos(p) * cos(y); ey = cos(p) * sin(y); ez = sin(p)
        // forward f = -e; right = f x Z; up = right x f
        val fx = -ex; val fy = -ey; val fz = -ez
        val l = sqrt(fy * fy + fx * fx).coerceAtLeast(1e-9)
        rx = fy / l; ry = -fx / l
        ux = ry * fz; uy = -rx * fz; uz = rx * fy - ry * fx
    }

    fun x(px: Double, py: Double, @Suppress("UNUSED_PARAMETER") pz: Double) = px * rx + py * ry
    fun y(px: Double, py: Double, pz: Double) = -(px * ux + py * uy + pz * uz)
    fun facing(nx: Double, ny: Double, nz: Double) = nx * ex + ny * ey + nz * ez
}

private class Face(val view: StandardView, val label: String, val normal: DoubleArray, val corners: List<DoubleArray>)

private val Faces = listOf(
    Face(StandardView.Top, "TOP", doubleArrayOf(0.0, 0.0, 1.0),
        listOf(d(-1, -1, 1), d(1, -1, 1), d(1, 1, 1), d(-1, 1, 1))),
    Face(StandardView.Bottom, "BOTTOM", doubleArrayOf(0.0, 0.0, -1.0),
        listOf(d(-1, -1, -1), d(-1, 1, -1), d(1, 1, -1), d(1, -1, -1))),
    Face(StandardView.Front, "FRONT", doubleArrayOf(0.0, -1.0, 0.0),
        listOf(d(-1, -1, -1), d(1, -1, -1), d(1, -1, 1), d(-1, -1, 1))),
    Face(StandardView.Back, "BACK", doubleArrayOf(0.0, 1.0, 0.0),
        listOf(d(1, 1, -1), d(-1, 1, -1), d(-1, 1, 1), d(1, 1, 1))),
    Face(StandardView.Right, "RIGHT", doubleArrayOf(1.0, 0.0, 0.0),
        listOf(d(1, -1, -1), d(1, 1, -1), d(1, 1, 1), d(1, -1, 1))),
    Face(StandardView.Left, "LEFT", doubleArrayOf(-1.0, 0.0, 0.0),
        listOf(d(-1, 1, -1), d(-1, -1, -1), d(-1, -1, 1), d(-1, 1, 1))),
)

private fun d(x: Int, y: Int, z: Int) = doubleArrayOf(x.toDouble(), y.toDouble(), z.toDouble())

/**
 * View cube with arrows (step to the next view) and a home button.
 * Tap a face to look straight at it.
 */
@Composable
fun ViewCube(
    yawDeg: Double,
    pitchDeg: Double,
    colors: CubeColors,
    onView: (StandardView) -> Unit,
    onStep: (ViewStep) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val currentYaw by rememberUpdatedState(yawDeg)
    val currentPitch by rememberUpdatedState(pitchDeg)

    Box(modifier.size(156.dp)) {
        Canvas(
            Modifier
                .align(Alignment.Center)
                .size(92.dp)
                .semantics { contentDescription = "View cube" }
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val proj = Projector(currentYaw, currentPitch)
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val s = size.width * 0.27f
                        // Topmost visible face under the finger.
                        Faces.filter { proj.facing(it.normal[0], it.normal[1], it.normal[2]) > 0.05 }
                            .firstOrNull { face -> contains(face.corners.map { screen(proj, it, c, s) }, tap) }
                            ?.let { onView(it.view) }
                    }
                },
        ) {
            val proj = Projector(yawDeg, pitchDeg)
            val c = center
            val s = size.width * 0.27f
            for (face in Faces) {
                val facing = proj.facing(face.normal[0], face.normal[1], face.normal[2])
                if (facing <= 0.02) continue
                val pts = face.corners.map { screen(proj, it, c, s) }
                val path = Path().apply {
                    moveTo(pts[0].x, pts[0].y)
                    pts.drop(1).forEach { lineTo(it.x, it.y) }
                    close()
                }
                drawPath(path, lerp(colors.face, colors.faceLit, facing.toFloat()))
                drawPath(path, colors.edge, style = Stroke(width = 1.2.dp.toPx()))
                if (facing > 0.3) {
                    val mid = Offset(pts.map { it.x }.average().toFloat(), pts.map { it.y }.average().toFloat())
                    val layout = measurer.measure(
                        face.label,
                        TextStyle(fontSize = 9.sp, fontWeight = FontWeight.SemiBold,
                            color = colors.text.copy(alpha = facing.toFloat().coerceIn(0.4f, 1f))),
                    )
                    drawText(layout, topLeft = mid - Offset(layout.size.width / 2f, layout.size.height / 2f))
                }
            }
        }

        Arrow(ViewStep.Up, "Rotate view up", colors, Modifier.align(Alignment.TopCenter), onStep)
        Arrow(ViewStep.Down, "Rotate view down", colors, Modifier.align(Alignment.BottomCenter), onStep)
        Arrow(ViewStep.Left, "Rotate view left", colors, Modifier.align(Alignment.CenterStart), onStep)
        Arrow(ViewStep.Right, "Rotate view right", colors, Modifier.align(Alignment.CenterEnd), onStep)
        HomeButton(colors, Modifier.align(Alignment.TopStart)) { onView(StandardView.Home) }
    }
}

private fun screen(proj: Projector, p: DoubleArray, c: Offset, s: Float) =
    Offset(c.x + proj.x(p[0], p[1], p[2]).toFloat() * s, c.y + proj.y(p[0], p[1], p[2]).toFloat() * s)

/** Point inside a convex polygon, whichever way round its corners run. */
private fun contains(poly: List<Offset>, p: Offset): Boolean {
    var sign = 0
    for (i in poly.indices) {
        val a = poly[i]; val b = poly[(i + 1) % poly.size]
        val cross = (b.x - a.x) * (p.y - a.y) - (b.y - a.y) * (p.x - a.x)
        val s = if (cross > 0) 1 else if (cross < 0) -1 else 0
        if (s != 0) {
            if (sign == 0) sign = s else if (s != sign) return false
        }
    }
    return true
}

@Composable
private fun Arrow(step: ViewStep, description: String, colors: CubeColors, modifier: Modifier, onStep: (ViewStep) -> Unit) {
    Canvas(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = description) { onStep(step) }
            .semantics { contentDescription = description },
    ) {
        val c = center
        val r = 6.dp.toPx()
        val path = Path().apply {
            when (step) {
                ViewStep.Up -> { moveTo(c.x, c.y - r); lineTo(c.x + r, c.y + r * 0.6f); lineTo(c.x - r, c.y + r * 0.6f) }
                ViewStep.Down -> { moveTo(c.x, c.y + r); lineTo(c.x + r, c.y - r * 0.6f); lineTo(c.x - r, c.y - r * 0.6f) }
                ViewStep.Left -> { moveTo(c.x - r, c.y); lineTo(c.x + r * 0.6f, c.y - r); lineTo(c.x + r * 0.6f, c.y + r) }
                ViewStep.Right -> { moveTo(c.x + r, c.y); lineTo(c.x - r * 0.6f, c.y - r); lineTo(c.x - r * 0.6f, c.y + r) }
            }
            close()
        }
        drawPath(path, colors.text.copy(alpha = 0.75f))
    }
}

@Composable
private fun HomeButton(colors: CubeColors, modifier: Modifier, onClick: () -> Unit) {
    Canvas(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = "Home view", onClick = onClick)
            .semantics { contentDescription = "Home view" },
    ) {
        drawHouse(colors.text.copy(alpha = 0.75f))
    }
}

private fun DrawScope.drawHouse(color: Color) {
    val c = center
    val u = 7.dp.toPx()
    val path = Path().apply {
        moveTo(c.x, c.y - u)               // roof peak
        lineTo(c.x + u, c.y)
        lineTo(c.x + u * 0.7f, c.y)
        lineTo(c.x + u * 0.7f, c.y + u)
        lineTo(c.x - u * 0.7f, c.y + u)
        lineTo(c.x - u * 0.7f, c.y)
        lineTo(c.x - u, c.y)
        close()
    }
    drawPath(path, color, style = Stroke(width = 1.6.dp.toPx()))
}

/** Small X/Y/Z axis indicator that turns with the camera. */
@Composable
fun AxisTriad(yawDeg: Double, pitchDeg: Double, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier.size(72.dp).semantics { contentDescription = "Axis directions" }) {
        val proj = Projector(yawDeg, pitchDeg)
        val len = size.width * 0.32f
        val axes = listOf(
            Triple("X", d(1, 0, 0), Color(0xFFE5484D)),
            Triple("Y", d(0, 1, 0), Color(0xFF46A758)),
            Triple("Z", d(0, 0, 1), Color(0xFF3E8EFF)),
        )
        // Draw the axis pointing most away from the viewer first.
        for ((label, v, color) in axes.sortedBy { proj.facing(it.second[0], it.second[1], it.second[2]) }) {
            val end = Offset(
                center.x + proj.x(v[0], v[1], v[2]).toFloat() * len,
                center.y + proj.y(v[0], v[1], v[2]).toFloat() * len,
            )
            drawLine(color, center, end, strokeWidth = 2.dp.toPx())
            val tip = center + (end - center) * 1.35f
            val layout = measurer.measure(label, TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color))
            drawText(layout, topLeft = tip - Offset(layout.size.width / 2f, layout.size.height / 2f))
        }
    }
}
