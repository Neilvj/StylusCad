package app.styluscad.sketch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.viewport.CameraState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

data class SketchColors(
    val line: Color,          // under-constrained geometry
    val constrained: Color,   // fully constrained geometry
    val finished: Color,      // sketches no longer being edited
    val text: Color,
    val muted: Color,
    val panel: Color,
    val border: Color,
)

/** Formats mm or degrees without trailing zeros: 40, 12.5, 3.14. */
fun formatValue(v: Double): String {
    val rounded = (v * 100).roundToInt() / 100.0
    return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
}

/**
 * Draws all sketches over the 3D view and the dimension boxes of the
 * active one. Takes no touches itself, apart from the boxes.
 */
@Composable
fun SketchOverlay(controller: SketchController, cam: CameraState?, colors: SketchColors, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    @Suppress("UNUSED_VARIABLE") val version = controller.version // redraw on every sketch change
    val active = controller.sketch
    val draft = controller.draft
    cam ?: return

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            for (s in controller.finished) drawSketch(s, cam, colors.finished, showPoints = false)
            if (active != null) {
                val color = if (active.degreesOfFreedom == 0 && active.entities.isNotEmpty()) colors.constrained else colors.line
                drawSketch(active, cam, color, showPoints = true)
            }
            if (active != null && draft != null) {
                drawDraft(active.plane, draft, cam, colors.line)
                // Live readout next to the pen.
                val end = cam.project(active.plane.toWorld(draft.endX, draft.endY))
                if (end != null) {
                    val dx = draft.endX - draft.startX
                    val dy = draft.endY - draft.startY
                    val text = when (draft.tool) {
                        SketchTool.Line -> buildString {
                            append(formatValue(hypot(dx, dy))).append(" mm")
                            when {
                                draft.horizontal -> append("  ·  horizontal")
                                draft.vertical -> append("  ·  vertical")
                                else -> append("  ·  ").append(formatValue(Math.toDegrees(kotlin.math.atan2(dy, dx)))).append("°")
                            }
                        }
                        SketchTool.Rectangle -> "${formatValue(kotlin.math.abs(dx))} × ${formatValue(kotlin.math.abs(dy))} mm"
                        SketchTool.Circle -> "⌀ ${formatValue(hypot(dx, dy) * 2)} mm"
                    }
                    val layout = measurer.measure(text, TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = colors.text))
                    val pos = Offset(end[0] + 24f, end[1] - 40f)
                    drawRoundRect(colors.panel, pos - Offset(8f, 4f),
                        androidx.compose.ui.geometry.Size(layout.size.width + 16f, layout.size.height + 8f),
                        androidx.compose.ui.geometry.CornerRadius(8f))
                    drawText(layout, topLeft = pos)
                    if (draft.snapEnd != null) {
                        drawCircle(colors.line, radius = 12f, center = Offset(end[0], end[1]), style = Stroke(2f))
                    }
                }
            }
        }

        if (active != null && draft == null) {
            for (target in controller.dimensionTargets()) {
                val anchor = labelAnchor(active.plane, target, cam) ?: continue
                DimensionBox(controller, target, anchor, colors)
            }
        }
    }
}

private fun DrawScope.drawSketch(s: Sketch, cam: CameraState, color: Color, showPoints: Boolean) {
    fun scr(x: Double, y: Double) = cam.project(s.plane.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    for (e in s.entities) {
        when (e) {
            is SketchEntity.Line -> {
                val a = scr(e.start.x, e.start.y) ?: continue
                val b = scr(e.end.x, e.end.y) ?: continue
                drawLine(color, a, b, strokeWidth = 2.5f)
            }
            is SketchEntity.Circle -> drawPolyline(circlePoints(e.center.x, e.center.y, e.radius).mapNotNull { scr(it[0], it[1]) }, color, closed = true)
        }
    }
    if (showPoints) {
        for (p in s.points) {
            if (p.fixed) continue
            val c = scr(p.x, p.y) ?: continue
            drawCircle(color, radius = 4f, center = c)
        }
    }
}

private fun DrawScope.drawDraft(plane: SketchPlane, d: Draft, cam: CameraState, color: Color) {
    fun scr(x: Double, y: Double) = cam.project(plane.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))
    when (d.tool) {
        SketchTool.Line -> {
            val a = scr(d.startX, d.startY) ?: return
            val b = scr(d.endX, d.endY) ?: return
            drawLine(color, a, b, strokeWidth = 2.5f, pathEffect = dash)
        }
        SketchTool.Rectangle -> {
            val corners = listOf(
                doubleArrayOf(d.startX, d.startY), doubleArrayOf(d.endX, d.startY),
                doubleArrayOf(d.endX, d.endY), doubleArrayOf(d.startX, d.endY),
            ).mapNotNull { scr(it[0], it[1]) }
            drawPolyline(corners, color, closed = true, dash = dash)
        }
        SketchTool.Circle -> {
            val r = hypot(d.endX - d.startX, d.endY - d.startY)
            drawPolyline(circlePoints(d.startX, d.startY, r).mapNotNull { scr(it[0], it[1]) }, color, closed = true, dash = dash)
            scr(d.startX, d.startY)?.let { drawCircle(color, radius = 4f, center = it) }
        }
    }
}

private fun circlePoints(cx: Double, cy: Double, r: Double): List<DoubleArray> =
    (0 until 72).map { i ->
        val a = 2 * PI * i / 72
        doubleArrayOf(cx + r * cos(a), cy + r * sin(a))
    }

private fun DrawScope.drawPolyline(pts: List<Offset>, color: Color, closed: Boolean, dash: PathEffect? = null) {
    if (pts.size < 2) return
    for (i in 0 until pts.size - 1) drawLine(color, pts[i], pts[i + 1], strokeWidth = 2.5f, pathEffect = dash)
    if (closed) drawLine(color, pts.last(), pts.first(), strokeWidth = 2.5f, pathEffect = dash)
}

/** Screen point where a dimension box sits, beside what it measures. */
private fun labelAnchor(plane: SketchPlane, t: DimTarget, cam: CameraState): Offset? {
    fun scr(x: Double, y: Double) = cam.project(plane.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    return when (val e = t.entity) {
        is SketchEntity.Line -> {
            val a = scr(e.start.x, e.start.y) ?: return null
            val b = scr(e.end.x, e.end.y) ?: return null
            val d = b - a
            val len = d.getDistance().coerceAtLeast(1f)
            val dir = Offset(d.x / len, d.y / len)
            val perp = Offset(-dir.y, dir.x)
            if (t.kind == DimKind.Angle) a + dir * minOf(60f, len * 0.3f) - perp * 28f
            else Offset((a.x + b.x) / 2, (a.y + b.y) / 2) + perp * 28f
        }
        is SketchEntity.Circle -> {
            val c = scr(e.center.x, e.center.y) ?: return null
            val edge = scr(e.center.x + e.radius * 0.707, e.center.y + e.radius * 0.707) ?: return null
            edge + (edge - c) * 0.25f
        }
    }
}

/** A dimension box: tap to type a value; Done applies it. */
@Composable
private fun DimensionBox(controller: SketchController, target: DimTarget, anchor: Offset, colors: SketchColors) {
    val editing = controller.editing?.key == target.key
    val isSet = controller.isSet(target)
    val shown = formatValue(controller.measured(target))
    val unit = when (target.kind) { DimKind.Angle -> "°"; else -> "" }
    val prefix = if (target.kind == DimKind.Diameter) "⌀ " else ""
    var size by remember { mutableStateOf(IntSize.Zero) }
    val shape = RoundedCornerShape(8.dp)

    val boxModifier = Modifier
        .offset { IntOffset((anchor.x - size.width / 2).roundToInt(), (anchor.y - size.height / 2).roundToInt()) }
        .onSizeChanged { size = it }

    if (!editing) {
        val border = if (isSet) colors.line else colors.muted
        Box(
            boxModifier
                .background(colors.panel, shape)
                .border(1.5.dp, border, shape)
                .clickable(onClickLabel = "Edit dimension") { controller.editing = target }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text("$prefix$shown$unit", color = if (isSet) colors.text else colors.muted, fontSize = 14.sp,
                fontWeight = if (isSet) FontWeight.SemiBold else FontWeight.Normal)
        }
    } else {
        var value by remember(target.key) { mutableStateOf(TextFieldValue(shown, TextRange(0, shown.length))) }
        val focus = remember { FocusRequester() }
        LaunchedEffect(target.key) { focus.requestFocus() }
        fun apply() {
            val number = value.text.replace(',', '.').trim().toDoubleOrNull()
            if (number == null) { controller.message = "Type a number, like 25 or 12.5."; return }
            if (controller.setDimension(target, number)) controller.editing = null
        }
        Box(
            boxModifier
                .background(colors.panel, shape)
                .border(2.dp, colors.line, shape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
        ) {
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                textStyle = TextStyle(color = colors.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                cursorBrush = SolidColor(colors.line),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { apply() }),
                modifier = Modifier.width(88.dp).focusRequester(focus),
            )
        }
    }
}
