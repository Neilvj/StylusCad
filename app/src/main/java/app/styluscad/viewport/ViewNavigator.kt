package app.styluscad.viewport

import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.hypot
import kotlin.math.sin

/** Colours the navigator needs from the theme. */
data class NavigatorColors(val disc: Color, val ring: Color, val text: Color)

private val AxisX = Color(0xFFE5484D)
private val AxisY = Color(0xFF46A758)
private val AxisZ = Color(0xFF3E8EFF)

/** Screen projection for a camera at (yaw, pitch), Z up: x right, y down. */
private class NavProjector(yawDeg: Double, pitchDeg: Double) {
    private val ex: Double; private val ey: Double; private val ez: Double
    private val rx: Double; private val ry: Double
    private val ux: Double; private val uy: Double; private val uz: Double

    init {
        val y = yawDeg * PI / 180; val p = pitchDeg * PI / 180
        ex = cos(p) * cos(y); ey = cos(p) * sin(y); ez = sin(p)
        // Same camera frame as OrbitCamera: right never tilts, up follows pitch.
        rx = -sin(y); ry = cos(y)
        ux = -sin(p) * cos(y); uy = -sin(p) * sin(y); uz = cos(p)
    }

    fun x(v: DoubleArray) = v[0] * rx + v[1] * ry
    fun y(v: DoubleArray) = -(v[0] * ux + v[1] * uy + v[2] * uz)
    /** Towards the viewer: positive = in front. */
    fun depth(v: DoubleArray) = v[0] * ex + v[1] * ey + v[2] * ez
}

/** One axis end: where it points, its view, label and colour. */
private class AxisEnd(val dir: DoubleArray, val view: StandardView, val label: String, val color: Color, val positive: Boolean)

private val Ends = listOf(
    AxisEnd(doubleArrayOf(1.0, 0.0, 0.0), StandardView.Right, "X", AxisX, true),
    AxisEnd(doubleArrayOf(-1.0, 0.0, 0.0), StandardView.Left, "", AxisX, false),
    AxisEnd(doubleArrayOf(0.0, 1.0, 0.0), StandardView.Back, "Y", AxisY, true),
    AxisEnd(doubleArrayOf(0.0, -1.0, 0.0), StandardView.Front, "", AxisY, false),
    AxisEnd(doubleArrayOf(0.0, 0.0, 1.0), StandardView.Top, "Z", AxisZ, true),
    AxisEnd(doubleArrayOf(0.0, 0.0, -1.0), StandardView.Bottom, "", AxisZ, false),
)

/**
 * Axis navigator: the three axes as they currently point, in a round
 * disc. Tap an axis end to look along it (Z = top, -Y = front, X = right,
 * and so on); drag on the disc to orbit.
 */
@Composable
fun ViewNavigator(
    yawDeg: Double,
    pitchDeg: Double,
    colors: NavigatorColors,
    onView: (StandardView) -> Unit,
    onOrbit: (dx: Float, dy: Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer()
    val yaw by rememberUpdatedState(yawDeg)
    val pitch by rememberUpdatedState(pitchDeg)

    Box(modifier.size(120.dp)) {
        Canvas(
            Modifier
                .size(120.dp)
                .semantics { contentDescription = tx(R.string.view_navigator_tap_an_axis_end) }
                .pointerInput(Unit) {
                    detectTapGestures { tap ->
                        val proj = NavProjector(yaw, pitch)
                        val c = Offset(size.width / 2f, size.height / 2f)
                        val r = size.width * 0.34f
                        // Nearest axis end in front wins; within 26 px.
                        Ends.map { end ->
                            val p = c + Offset(proj.x(end.dir).toFloat(), proj.y(end.dir).toFloat()) * r
                            Triple(end, hypot(p.x - tap.x, p.y - tap.y), proj.depth(end.dir))
                        }.filter { it.second < 26.dp.toPx() }
                            .maxByOrNull { it.third }
                            ?.let { onView(it.first.view) }
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        onOrbit(drag.x * 2, drag.y * 2)
                    }
                },
        ) {
            val proj = NavProjector(yawDeg, pitchDeg)
            val c = center
            val r = size.width * 0.34f
            drawCircle(colors.disc, radius = size.width * 0.48f, center = c)
            drawCircle(colors.ring, radius = size.width * 0.48f, center = c, style = Stroke(1.dp.toPx()))
            // Far ends first, so near ones are drawn on top.
            for (end in Ends.sortedBy { proj.depth(it.dir) }) {
                val p = c + Offset(proj.x(end.dir).toFloat(), proj.y(end.dir).toFloat()) * r
                if (end.positive) {
                    drawLine(end.color, c, p, strokeWidth = 2.5.dp.toPx())
                    drawCircle(end.color, radius = 11.dp.toPx(), center = p)
                    val layout = measurer.measure(end.label, TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Color.White))
                    drawText(layout, topLeft = p - Offset(layout.size.width / 2f, layout.size.height / 2f))
                } else {
                    drawCircle(end.color.copy(alpha = 0.25f), radius = 9.dp.toPx(), center = p)
                    drawCircle(end.color, radius = 9.dp.toPx(), center = p, style = Stroke(1.5.dp.toPx()))
                }
            }
        }
    }
}
