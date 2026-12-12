package app.styluscad.sketch

import androidx.compose.foundation.layout.heightIn
import app.styluscad.scaledWidth
import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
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
fun SketchOverlay(
    controller: SketchController,
    cam: CameraState?,
    colors: SketchColors,
    modifier: Modifier = Modifier,
    alsoHidden: Set<Sketch> = emptySet(),
) {
    val measurer = rememberTextMeasurer()
    @Suppress("UNUSED_VARIABLE") val version = controller.version // redraw on every sketch change
    val active = controller.sketch
    val draft = controller.draft
    cam ?: return

    // A short tick when the pen locks onto a point, middle or centre (not the grid).
    val view = androidx.compose.ui.platform.LocalView.current
    val snapSpot = controller.snapHint
    androidx.compose.runtime.LaunchedEffect(snapSpot) {
        if (snapSpot != null) view.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
    }

    // Loose ends that keep a shape from closing (worked out only when the sketch changes).
    val openEnds = androidx.compose.runtime.remember(active, version) { active?.openEnds().orEmpty() }

    Box(modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            for (s in controller.finished) {
                if (s !in controller.hidden && s !in alsoHidden) drawSketch(s, cam, colors.finished, showPoints = false)
            }
            if (active != null) {
                val color = if (active.degreesOfFreedom == 0 && active.entities.isNotEmpty()) colors.constrained else colors.line
                drawSketch(active, cam, color, showPoints = true)
                // Selection, constraint picks and the offset target stand out in orange.
                val mark = Color(0xFFFF9F43)
                // Offset: the whole connected shape lights up, as that's what gets copied.
                val offsetShape = controller.offsetTarget?.let { active.chainEntities(it) }.orEmpty()
                val marked = controller.selection.toList() + offsetShape + controller.picks.mapNotNull { it.entity }
                controller.filletTarget?.let { p ->
                    cam.project(active.toWorld(p.x, p.y))?.let { drawCircle(mark, radius = 10f, center = Offset(it[0], it[1]), style = Stroke(3f)) }
                }
                for (e in marked) drawEntity(active, e, cam, mark, 6f)
                for (pk in controller.picks) pk.point?.let { p ->
                    cam.project(active.toWorld(p.x, p.y))?.let { drawCircle(mark, radius = 9f, center = Offset(it[0], it[1])) }
                }
                drawConstraintMarks(active, cam, colors.muted, measurer)
                // Open ends: a red ring, so it's clear why a shape doesn't shade or extrude.
                if (draft == null) for (q in openEnds) cam.project(active.toWorld(q[0], q[1]))?.let {
                    drawCircle(Color(0xFFE5534B), radius = 7f, center = Offset(it[0], it[1]), style = Stroke(2.5f))
                }
                // Middles and centres near the pen, faint; the one it snaps to, bold.
                // Square: point · triangle: middle of a line or arc · ring with a cross: centre.
                val snapColor = Color(0xFF2EA8FF)
                fun DrawScope.snapMark(kind: Int, c: Offset, color: Color, width: Float, scale: Float) {
                    when (kind) {
                        1, 2 -> drawPath(androidx.compose.ui.graphics.Path().apply {
                            moveTo(c.x, c.y - 11f * scale); lineTo(c.x + 10f * scale, c.y + 7f * scale); lineTo(c.x - 10f * scale, c.y + 7f * scale); close()
                        }, color, style = Stroke(width))
                        3 -> {
                            drawCircle(color, radius = 9f * scale, center = c, style = Stroke(width))
                            drawLine(color, c - Offset(5f * scale, 0f), c + Offset(5f * scale, 0f), width)
                            drawLine(color, c - Offset(0f, 5f * scale), c + Offset(0f, 5f * scale), width)
                        }
                        4 -> { // crossing: an X
                            drawLine(color, c - Offset(8f, 8f) * scale, c + Offset(8f, 8f) * scale, width)
                            drawLine(color, c + Offset(-8f, 8f) * scale, c + Offset(8f, -8f) * scale, width)
                        }
                        5 -> { // tangent: a small circle with a line along its top
                            drawCircle(color, radius = 7f * scale, center = c + Offset(0f, 7f * scale), style = Stroke(width))
                            drawLine(color, c - Offset(11f * scale, 0f), c + Offset(11f * scale, 0f), width)
                        }
                        6 -> { // perpendicular: ⊥
                            drawLine(color, c + Offset(-10f, 9f) * scale, c + Offset(10f, 9f) * scale, width)
                            drawLine(color, c + Offset(0f, 9f) * scale, c + Offset(0f, -10f) * scale, width)
                        }
                        7 -> drawPath(androidx.compose.ui.graphics.Path().apply { // extension: a small diamond
                            moveTo(c.x, c.y - 9f * scale); lineTo(c.x + 9f * scale, c.y); lineTo(c.x, c.y + 9f * scale); lineTo(c.x - 9f * scale, c.y); close()
                        }, color, style = Stroke(width))
                        else -> drawRect(color, c - Offset(8f, 8f), androidx.compose.ui.geometry.Size(16f, 16f), style = Stroke(width))
                    }
                }
                for (g in controller.guideMarks) {
                    cam.project(active.toWorld(g.u, g.v))?.let { q -> snapMark(g.kind, Offset(q[0], q[1]), snapColor.copy(alpha = 0.45f), 1.5f, 0.75f) }
                }
                controller.snapHint?.let { h ->
                    cam.project(active.toWorld(h.u, h.v))?.let { q ->
                        // Extension: a dashed guide from the line's end out to the pen.
                        if (h.kind == 7 && !h.fromU.isNaN()) cam.project(active.toWorld(h.fromU, h.fromV))?.let { f ->
                            drawLine(snapColor, Offset(f[0], f[1]), Offset(q[0], q[1]), 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                        }
                        snapMark(h.kind, Offset(q[0], q[1]), snapColor, 2.5f, 1f)
                    }
                }
                // Previews: the piece Trim would cut (red), the Offset copy (dashed).
                controller.trimPreview?.let { pts ->
                    drawPolyline(pts.mapNotNull { p -> cam.project(active.toWorld(p[0], p[1]))?.let { Offset(it[0], it[1]) } },
                        Color(0xFFE5534B), closed = false, width = 6f)
                }
                controller.opPreview?.let { (copy, pieces) ->
                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                    for (e in pieces) {
                        val pts: List<DoubleArray> = when (e) {
                            is SketchEntity.Line -> listOf(doubleArrayOf(e.start.x, e.start.y), doubleArrayOf(e.end.x, e.end.y))
                            is SketchEntity.Circle -> circlePoints(e.center.x, e.center.y, e.radius) + listOf(circlePoints(e.center.x, e.center.y, e.radius).first())
                            is SketchEntity.Arc -> (0..32).map { e.pointAt(it / 32.0) }
                            is SketchEntity.Spline -> e.sample()
                        }
                        drawPolyline(pts.mapNotNull { p -> cam.project(copy.toWorld(p[0], p[1]))?.let { Offset(it[0], it[1]) } },
                            Color(0xFFFF9F43), closed = false, dash = dash, width = 3f)
                    }
                }
                // Selection box: solid = fully inside (left to right), dashed = touching (right to left).
                controller.selectBox?.let { b ->
                    val tl = Offset(minOf(b[0], b[2]), minOf(b[1], b[3]))
                    val size = androidx.compose.ui.geometry.Size(kotlin.math.abs(b[2] - b[0]), kotlin.math.abs(b[3] - b[1]))
                    val window = b[2] >= b[0]
                    drawRect(colors.line.copy(alpha = 0.10f), tl, size)
                    drawRect(colors.line, tl, size, style = Stroke(2f,
                        pathEffect = if (window) null else PathEffect.dashPathEffect(floatArrayOf(12f, 8f))))
                }
            }
            if (active != null && draft != null) {
                drawDraft(active, draft, cam, colors.line, controller)
                // Live readout next to the pen.
                val end = cam.project(active.toWorld(draft.endX, draft.endY))
                if (end != null) {
                    val dx = draft.endX - draft.startX
                    val dy = draft.endY - draft.startY
                    val text = when (draft.tool) {
                        SketchTool.Line -> buildString {
                            append(app.styluscad.model.Values.lengthLabel(hypot(dx, dy)))
                            when {
                                draft.horizontal -> append(tx(R.string.horizontal))
                                draft.vertical -> append(tx(R.string.vertical))
                                else -> append("  ·  ").append(formatValue(Math.toDegrees(kotlin.math.atan2(dy, dx)))).append("°")
                            }
                        }
                        SketchTool.Polygon -> tx(R.string.sides, (controller.polygonSides), (app.styluscad.model.Values.lengthLabel(hypot(dx, dy) * 2)))
                        SketchTool.Rectangle -> {
                            val k = if (controller.rectMode == RectMode.Center) 2 else 1
                            "${app.styluscad.model.Values.fmtLength(kotlin.math.abs(dx) * k)} × ${app.styluscad.model.Values.lengthLabel(kotlin.math.abs(dy) * k)}"
                        }
                        SketchTool.Circle -> when (controller.circleMode) {
                            CircleMode.Center -> "⌀ ${app.styluscad.model.Values.lengthLabel(hypot(dx, dy) * 2)}"
                            CircleMode.TwoPoint -> "⌀ ${app.styluscad.model.Values.lengthLabel(hypot(dx, dy))}"
                            CircleMode.ThreePoint -> circleThrough(draft.startX, draft.startY, draft.midX, draft.midY, draft.endX, draft.endY)
                                ?.let { "⌀ ${app.styluscad.model.Values.lengthLabel(it[2] * 2)}" } ?: tx(R.string.bend_the_stroke)
                        }
                        SketchTool.Arc -> if (draft.tangentFrom != null) {
                            draft.snapStart?.let { p ->
                                val o = if (draft.tangentFrom.start === p) draft.tangentFrom.end else draft.tangentFrom.start
                                tangentArc(p.x, p.y, p.x - o.x, p.y - o.y, draft.endX, draft.endY)?.let { "R ${app.styluscad.model.Values.lengthLabel(it[2])}" }
                            } ?: tx(R.string.bend_away_from_the_line)
                        } else circleThrough(draft.startX, draft.startY, draft.midX, draft.midY, draft.endX, draft.endY)
                            ?.let { "R ${app.styluscad.model.Values.lengthLabel(it[2])}" } ?: tx(R.string.bend_the_stroke)
                        else -> ""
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
            // Dimension lines, drafting style: extension lines out from what's measured,
            // a measuring line with arrowheads through the value box.
            Canvas(Modifier.fillMaxSize()) {
                fun scr(x: Double, y: Double) = cam.project(active.toWorld(x, y))?.let { Offset(it[0], it[1]) }
                val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                fun DrawScope.arrow(tip: Offset, from: Offset, color: Color) {
                    val d = tip - from
                    val len = d.getDistance()
                    if (len < 1f) return
                    val u = Offset(d.x / len, d.y / len); val n = Offset(-u.y, u.x)
                    val size = minOf(10f, len * 0.4f)
                    drawPath(androidx.compose.ui.graphics.Path().apply {
                        moveTo(tip.x, tip.y)
                        lineTo(tip.x - u.x * size + n.x * size * 0.4f, tip.y - u.y * size + n.y * size * 0.4f)
                        lineTo(tip.x - u.x * size - n.x * size * 0.4f, tip.y - u.y * size - n.y * size * 0.4f)
                        close()
                    }, color)
                }
                /** Measuring line between [p] and [q] with arrows at both ends. */
                fun DrawScope.measure(p: Offset, q: Offset, color: Color) {
                    drawLine(color, p, q, 1.6f)
                    arrow(p, q, color); arrow(q, p, color)
                }
                for (target in controller.dimensionTargets()) {
                    val color = if (controller.isSet(target)) colors.text.copy(alpha = 0.7f) else Color(0xFF2EA8FF)
                    val off = controller.labelOffset(target)
                    when {
                        target.isPair -> {
                            val a = target.a ?: continue; val b = target.b ?: continue
                            val ref = dimRef(target)
                            if (target.kind == DimKind.Horizontal) {
                                val y = ref[1] + off[1]
                                val pa = scr(a.x, a.y); val pb = scr(b.x, b.y); val la = scr(a.x, y); val lb = scr(b.x, y)
                                if (pa != null && la != null) drawLine(color, pa, la, 1.2f, pathEffect = dash)
                                if (pb != null && lb != null) drawLine(color, pb, lb, 1.2f, pathEffect = dash)
                                if (la != null && lb != null) measure(la, lb, color)
                            } else {
                                val x = ref[0] + off[0]
                                val pa = scr(a.x, a.y); val pb = scr(b.x, b.y); val la = scr(x, a.y); val lb = scr(x, b.y)
                                if (pa != null && la != null) drawLine(color, pa, la, 1.2f, pathEffect = dash)
                                if (pb != null && lb != null) drawLine(color, pb, lb, 1.2f, pathEffect = dash)
                                if (la != null && lb != null) measure(la, lb, color)
                            }
                        }
                        target.kind == DimKind.PointLine -> {
                            // Square from the point to the line, extended dashed if it lands past an end.
                            val l = target.entity as? SketchEntity.Line ?: continue; val p = target.a ?: continue
                            val tt = paramOf(l, p.x, p.y) ?: continue
                            val f = pointOf(l, tt)
                            val pp = scr(p.x, p.y) ?: continue; val pf = scr(f[0], f[1]) ?: continue
                            measure(pp, pf, color)
                            if (tt < 0 || tt > 1) {
                                val end = if (tt > 1) l.end else l.start
                                scr(end.x, end.y)?.let { drawLine(color, it, pf, 1.2f, pathEffect = dash) }
                            }
                        }
                        target.kind == DimKind.LineAngle -> {
                            // An arc between the lines, through the value box.
                            val g = angleGeometry(target) ?: continue
                            val (x, u1, u2) = g
                            val ref = dimRef(target)
                            val bx = ref[0] + off[0]; val by = ref[1] + off[1]
                            val r = hypot(bx - x[0], by - x[1]).coerceAtLeast(1e-6)
                            val a1 = kotlin.math.atan2(u1[1], u1[0]); var a2 = kotlin.math.atan2(u2[1], u2[0])
                            while (a2 - a1 > PI) a2 -= 2 * PI
                            while (a2 - a1 < -PI) a2 += 2 * PI
                            val arc = (0..32).mapNotNull { k -> val a = a1 + (a2 - a1) * k / 32; scr(x[0] + r * cos(a), x[1] + r * sin(a)) }
                            if (arc.size >= 2) {
                                for (k in 0 until arc.size - 1) drawLine(color, arc[k], arc[k + 1], 1.6f)
                                arrow(arc.first(), arc[1], color); arrow(arc.last(), arc[arc.size - 2], color)
                            }
                        }
                        target.kind == DimKind.Length && target.entity is SketchEntity.Line -> {
                            // Parallel to the line, at the box's distance from it.
                            val e = target.entity
                            val pa = scr(e.start.x, e.start.y) ?: continue; val pb = scr(e.end.x, e.end.y) ?: continue
                            val base = labelAnchor(active, target, cam) ?: continue
                            val box = movedAnchor(active, target, cam, base, off)
                            val d = pb - pa; val len = d.getDistance()
                            if (len < 2f) continue
                            val n = Offset(-d.y / len, d.x / len)
                            val gap = (box - pa).let { it.x * n.x + it.y * n.y }
                            val la = pa + n * gap; val lb = pb + n * gap
                            val side = if (gap >= 0) 1f else -1f
                            drawLine(color, pa + n * (4f * side), la + n * (6f * side), 1.2f, pathEffect = dash)
                            drawLine(color, pb + n * (4f * side), lb + n * (6f * side), 1.2f, pathEffect = dash)
                            measure(la, lb, color)
                        }
                        target.kind == DimKind.Diameter && target.entity is SketchEntity.Circle -> {
                            // Across the circle through its centre, towards the box.
                            val e = target.entity
                            val c = scr(e.center.x, e.center.y) ?: continue
                            val rim = scr(e.center.x + e.radius, e.center.y) ?: continue
                            val r = (rim - c).getDistance()
                            val base = labelAnchor(active, target, cam) ?: continue
                            val box = movedAnchor(active, target, cam, base, off)
                            val d = box - c; val len = d.getDistance()
                            if (len < 1f || r < 2f) continue
                            val u = Offset(d.x / len, d.y / len)
                            measure(c - u * r, c + u * r, color)
                            if (len > r) drawLine(color, c + u * r, box, 1.2f)
                        }
                        target.kind == DimKind.Radius && target.entity is SketchEntity.Arc -> {
                            // From the centre out to the arc, towards the box.
                            val e = target.entity
                            val c = scr(e.center.x, e.center.y) ?: continue
                            val m = e.pointAt(0.5)
                            val rim = scr(m[0], m[1]) ?: continue
                            val r = (rim - c).getDistance()
                            val base = labelAnchor(active, target, cam) ?: continue
                            val box = movedAnchor(active, target, cam, base, off)
                            val d = box - c; val len = d.getDistance()
                            if (len < 1f || r < 2f) continue
                            val u = Offset(d.x / len, d.y / len)
                            drawLine(color, c, c + u * r, 1.6f)
                            arrow(c + u * r, c, color)
                            if (len > r) drawLine(color, c + u * r, box, 1.2f)
                        }
                        else -> {
                            // Angles: a dashed leader once the box has been moved.
                            if (off[0] == 0.0 && off[1] == 0.0) continue
                            val base = labelAnchor(active, target, cam) ?: continue
                            val at = movedAnchor(active, target, cam, base, off)
                            val ref = dimRef(target)
                            val from = scr(ref[0], ref[1]) ?: continue
                            drawLine(colors.muted, from, at, strokeWidth = 1.5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                        }
                    }
                }
            }
            for (target in controller.dimensionTargets()) {
                val base = labelAnchor(active, target, cam) ?: continue
                val anchor = movedAnchor(active, target, cam, base, controller.labelOffset(target))
                DimensionBox(controller, target, anchor, colors) { dx, dy ->
                    dragToSketch(active, dimRef(target), cam, dx, dy)?.let { controller.moveLabel(target, it[0], it[1]) }
                }
            }
        }
    }
}

private fun DrawScope.drawEntity(s: Sketch, e: SketchEntity, cam: CameraState, color: Color, width: Float = 2.5f) {
    fun scr(x: Double, y: Double) = cam.project(s.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    // Construction geometry: thin and dashed.
    val dash = if (e.construction) PathEffect.dashPathEffect(floatArrayOf(10f, 7f)) else null
    val w = if (e.construction) width * 0.6f else width
    when (e) {
        is SketchEntity.Line -> {
            val a = scr(e.start.x, e.start.y) ?: return
            val b = scr(e.end.x, e.end.y) ?: return
            drawLine(color, a, b, strokeWidth = w, pathEffect = dash)
        }
        is SketchEntity.Circle -> drawPolyline(circlePoints(e.center.x, e.center.y, e.radius).mapNotNull { scr(it[0], it[1]) }, color, closed = true, dash = dash, width = w)
        is SketchEntity.Arc -> {
            val n = (e.sweep / (2 * PI) * 72).toInt().coerceAtLeast(4)
            drawPolyline((0..n).map { e.pointAt(it.toDouble() / n) }.mapNotNull { scr(it[0], it[1]) }, color, closed = false, dash = dash, width = w)
        }
        is SketchEntity.Spline -> drawPolyline(e.sample().mapNotNull { scr(it[0], it[1]) }, color, closed = false, dash = dash, width = w)
    }
}

/** Small labels for constraints: H, V, ∥, ⊥, =, T, M, ⊙ beside what they hold. */
private fun DrawScope.drawConstraintMarks(s: Sketch, cam: CameraState, color: Color, measurer: androidx.compose.ui.text.TextMeasurer) {
    fun scr(x: Double, y: Double) = cam.project(s.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    val style = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = color)
    fun mark(text: String, x: Double, y: Double, dx: Float = 8f, dy: Float = 8f) {
        val at = scr(x, y) ?: return
        drawText(measurer.measure(text, style), topLeft = at + Offset(dx, dy))
    }
    fun mid(a: SketchPoint, b: SketchPoint) = doubleArrayOf((a.x + b.x) / 2, (a.y + b.y) / 2)
    for (c in s.constraints) {
        if (c.internal) continue
        val b = c.b
        when (c.type) {
            ConstraintType.Horizontal -> if (b != null) mid(c.a, b).let { mark("H", it[0], it[1], -4f, 6f) }
            ConstraintType.Vertical -> if (b != null) mid(c.a, b).let { mark("V", it[0], it[1], 6f, -6f) }
            ConstraintType.Parallel, ConstraintType.Perpendicular, ConstraintType.EqualLength -> {
                val sym = when (c.type) { ConstraintType.Parallel -> "∥"; ConstraintType.Perpendicular -> "⊥"; else -> "=" }
                if (b != null) mid(c.a, b).let { mark(sym, it[0], it[1], 6f, 10f) }
                val cc = c.c; val dd = c.d
                if (cc != null && dd != null) mid(cc, dd).let { mark(sym, it[0], it[1], 6f, 10f) }
            }
            ConstraintType.EqualRadius -> listOfNotNull(c.circle, c.circle2).forEach { e -> centerOf(e)?.let { mark("=", it.x, it.y) } }
            ConstraintType.Tangent -> if (b != null) mid(c.a, b).let { mark("T", it[0], it[1], 6f, -14f) }
            ConstraintType.Midpoint -> mark("M", c.a.x, c.a.y)
            ConstraintType.PointOnLine, ConstraintType.PointOnCircle -> mark("•", c.a.x, c.a.y, 4f, -16f)
            ConstraintType.FixX -> mark("⚓", c.a.x, c.a.y, -18f, 4f)
            else -> {}
        }
    }
}

private fun DrawScope.drawSketch(s: Sketch, cam: CameraState, color: Color, showPoints: Boolean) {
    fun scr(x: Double, y: Double) = cam.project(s.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    // Closed shapes are shaded, so you can see what will extrude (holes stay clear).
    val outlines = s.closedOutlines()
    if (outlines.isNotEmpty()) {
        val path = androidx.compose.ui.graphics.Path().apply { fillType = androidx.compose.ui.graphics.PathFillType.EvenOdd }
        for (outline in outlines) {
            val pts = outline.mapNotNull { scr(it[0], it[1]) }
            if (pts.size < 3) continue
            path.moveTo(pts[0].x, pts[0].y)
            for (k in 1 until pts.size) path.lineTo(pts[k].x, pts[k].y)
            path.close()
        }
        drawPath(path, color.copy(alpha = 0.18f))
    }
    for (e in s.entities) drawEntity(s, e, cam, color)
    if (showPoints) {
        for (p in s.points) {
            if (p === s.origin) continue
            val c = scr(p.x, p.y) ?: continue
            drawCircle(color, radius = 4f, center = c)
        }
    }
}

private fun DrawScope.drawDraft(s: Sketch, d: Draft, cam: CameraState, color: Color, controller: SketchController) {
    fun scr(x: Double, y: Double) = cam.project(s.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    val dash = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))
    when (d.tool) {
        SketchTool.Spline -> drawPolyline((d.path + listOf(doubleArrayOf(d.endX, d.endY))).mapNotNull { scr(it[0], it[1]) }, color, closed = false, dash = dash)
        SketchTool.Polygon -> {
            val n = controller.polygonSides.coerceIn(3, 12)
            val r = hypot(d.endX - d.startX, d.endY - d.startY)
            val a0 = kotlin.math.atan2(d.endY - d.startY, d.endX - d.startX)
            val corners = (0 until n).mapNotNull { k -> val a = a0 + 2 * PI * k / n; scr(d.startX + r * cos(a), d.startY + r * sin(a)) }
            drawPolyline(corners, color, closed = true, dash = dash)
            scr(d.startX, d.startY)?.let { drawCircle(color, radius = 4f, center = it) }
        }
        SketchTool.Line -> {
            val a = scr(d.startX, d.startY) ?: return
            val b = scr(d.endX, d.endY) ?: return
            drawLine(color, a, b, strokeWidth = 2.5f, pathEffect = dash)
        }
        SketchTool.Rectangle -> {
            val (x0, y0, x1, y1) = if (controller.rectMode == RectMode.Center) {
                val hx = kotlin.math.abs(d.endX - d.startX); val hy = kotlin.math.abs(d.endY - d.startY)
                listOf(d.startX - hx, d.startY - hy, d.startX + hx, d.startY + hy)
            } else listOf(d.startX, d.startY, d.endX, d.endY)
            val corners = listOf(doubleArrayOf(x0, y0), doubleArrayOf(x1, y0), doubleArrayOf(x1, y1), doubleArrayOf(x0, y1))
                .mapNotNull { scr(it[0], it[1]) }
            drawPolyline(corners, color, closed = true, dash = dash)
            if (controller.rectMode == RectMode.Center) scr(d.startX, d.startY)?.let { drawCircle(color, radius = 4f, center = it) }
        }
        SketchTool.Circle -> {
            val c: DoubleArray? = when (controller.circleMode) {
                CircleMode.Center -> doubleArrayOf(d.startX, d.startY, hypot(d.endX - d.startX, d.endY - d.startY))
                CircleMode.TwoPoint -> doubleArrayOf((d.startX + d.endX) / 2, (d.startY + d.endY) / 2, hypot(d.endX - d.startX, d.endY - d.startY) / 2)
                CircleMode.ThreePoint -> circleThrough(d.startX, d.startY, d.midX, d.midY, d.endX, d.endY)
            }
            if (c != null) {
                drawPolyline(circlePoints(c[0], c[1], c[2]).mapNotNull { scr(it[0], it[1]) }, color, closed = true, dash = dash)
                scr(c[0], c[1])?.let { drawCircle(color, radius = 4f, center = it) }
            } else {
                val a = scr(d.startX, d.startY) ?: return
                val b = scr(d.endX, d.endY) ?: return
                drawLine(color, a, b, strokeWidth = 2.5f, pathEffect = dash)
            }
        }
        SketchTool.Arc -> {
            if (d.tangentFrom != null) {
                // Tangent arc: carries on from the line's end.
                val l = d.tangentFrom
                val p = d.snapStart ?: return
                val o = if (l.start === p) l.end else l.start
                val ta = tangentArc(p.x, p.y, p.x - o.x, p.y - o.y, d.endX, d.endY)
                if (ta == null) {
                    val a = scr(p.x, p.y) ?: return
                    val b = scr(d.endX, d.endY) ?: return
                    drawLine(color, a, b, strokeWidth = 2.5f, pathEffect = dash)
                    return
                }
                val a0 = kotlin.math.atan2(p.y - ta[1], p.x - ta[0])
                var a1 = kotlin.math.atan2(d.endY - ta[1], d.endX - ta[0])
                if (ta[3] > 0) { while (a1 < a0) a1 += 2 * PI } else { while (a1 > a0) a1 -= 2 * PI }
                val pts = (0..48).map { i -> val a = a0 + (a1 - a0) * i / 48; doubleArrayOf(ta[0] + ta[2] * cos(a), ta[1] + ta[2] * sin(a)) }
                drawPolyline(pts.mapNotNull { scr(it[0], it[1]) }, color, closed = false, dash = dash)
                return
            }
            val c = circleThrough(d.startX, d.startY, d.midX, d.midY, d.endX, d.endY)
            if (c == null) {
                val a = scr(d.startX, d.startY) ?: return
                val b = scr(d.endX, d.endY) ?: return
                drawLine(color, a, b, strokeWidth = 2.5f, pathEffect = dash)
                return
            }
            // Through start, the bend and end.
            val a0 = kotlin.math.atan2(d.startY - c[1], d.startX - c[0])
            val am = kotlin.math.atan2(d.midY - c[1], d.midX - c[0])
            val a1 = kotlin.math.atan2(d.endY - c[1], d.endX - c[0])
            fun ccw(from: Double, to: Double): Double { var x = to - from; while (x < 0) x += 2 * PI; return x }
            val sweep = if (ccw(a0, am) < ccw(a0, a1)) ccw(a0, a1) else -(2 * PI - ccw(a0, a1))
            val pts = (0..48).map { i ->
                val a = a0 + sweep * i / 48
                doubleArrayOf(c[0] + c[2] * cos(a), c[1] + c[2] * sin(a))
            }
            drawPolyline(pts.mapNotNull { scr(it[0], it[1]) }, color, closed = false, dash = dash)
        }
        else -> {}
    }
}

private fun circlePoints(cx: Double, cy: Double, r: Double): List<DoubleArray> =
    (0 until 72).map { i ->
        val a = 2 * PI * i / 72
        doubleArrayOf(cx + r * cos(a), cy + r * sin(a))
    }

private fun DrawScope.drawPolyline(pts: List<Offset>, color: Color, closed: Boolean, dash: PathEffect? = null, width: Float = 2.5f) {
    if (pts.size < 2) return
    for (i in 0 until pts.size - 1) drawLine(color, pts[i], pts[i + 1], strokeWidth = width, pathEffect = dash)
    if (closed) drawLine(color, pts.last(), pts.first(), strokeWidth = width, pathEffect = dash)
}

/** Screen point where a dimension box sits, beside what it measures. */
/** Angle between two lines: where they meet (or between them if parallel) and the unit directions towards each. */
private fun angleGeometry(t: DimTarget): Triple<DoubleArray, DoubleArray, DoubleArray>? {
    val l1 = t.entity as? SketchEntity.Line ?: return null
    val l2 = t.other as? SketchEntity.Line ?: return null
    val m1 = doubleArrayOf((l1.start.x + l1.end.x) / 2, (l1.start.y + l1.end.y) / 2)
    val m2 = doubleArrayOf((l2.start.x + l2.end.x) / 2, (l2.start.y + l2.end.y) / 2)
    val d1x = l1.end.x - l1.start.x; val d1y = l1.end.y - l1.start.y
    val d2x = l2.end.x - l2.start.x; val d2y = l2.end.y - l2.start.y
    val den = d1x * d2y - d1y * d2x
    val x = if (kotlin.math.abs(den) < 1e-9) doubleArrayOf((m1[0] + m2[0]) / 2, (m1[1] + m2[1]) / 2) else {
        val u = ((l2.start.x - l1.start.x) * d2y - (l2.start.y - l1.start.y) * d2x) / den
        doubleArrayOf(l1.start.x + d1x * u, l1.start.y + d1y * u)
    }
    fun towards(m: DoubleArray, dx: Double, dy: Double): DoubleArray {
        val len = hypot(dx, dy).coerceAtLeast(1e-12)
        var ux = dx / len; var uy = dy / len
        if ((m[0] - x[0]) * ux + (m[1] - x[1]) * uy < 0) { ux = -ux; uy = -uy }
        return doubleArrayOf(ux, uy)
    }
    val u1 = towards(m1, d1x, d1y); val u2 = towards(m2, d2x, d2y)
    return Triple(x, u1, u2)
}

private fun labelAnchor(s: Sketch, t: DimTarget, cam: CameraState): Offset? {
    fun scr(x: Double, y: Double) = cam.project(s.toWorld(x, y))?.let { Offset(it[0], it[1]) }
    if (t.kind == DimKind.LineAngle || t.kind == DimKind.PointLine) {
        val ref = dimRef(t)
        return scr(ref[0], ref[1])?.let { if (t.kind == DimKind.PointLine) it + Offset(34f, 0f) else it }
    }
    if (t.isPair) {
        val ref = dimRef(t)
        val at = scr(ref[0], ref[1]) ?: return null
        // Beside the measuring line: above it (horizontal) or to its right (vertical).
        return if (t.kind == DimKind.Horizontal) at - Offset(0f, 26f) else at + Offset(40f, 0f)
    }
    return when (val e = t.entity) {
        null -> null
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
        is SketchEntity.Arc -> {
            val c = scr(e.center.x, e.center.y) ?: return null
            val m = e.pointAt(0.5)
            val edge = scr(m[0], m[1]) ?: return null
            edge + (edge - c) * 0.25f
        }
        is SketchEntity.Spline -> pointOf(e, 0.5).let { m -> scr(m[0], m[1])?.plus(Offset(0f, -26f)) }
    }
}

/** The spot on the measured piece a dimension hangs from (sketch u, v). */
private fun dimRef(t: DimTarget): DoubleArray = if (t.kind == DimKind.LineAngle) {
    // Out along the line between the two lines, a third of the shorter one's length from where they meet.
    val g = angleGeometry(t)
    val l1 = t.entity as? SketchEntity.Line; val l2 = t.other as? SketchEntity.Line
    if (g == null || l1 == null || l2 == null) doubleArrayOf(0.0, 0.0) else {
        val (x, u1, u2) = g
        var bx = u1[0] + u2[0]; var by = u1[1] + u2[1]
        val bl = hypot(bx, by)
        if (bl < 1e-9) { bx = -u1[1]; by = u1[0] } else { bx /= bl; by /= bl }
        val r = 0.35 * minOf(l1.length, l2.length).coerceAtLeast(1.0)
        doubleArrayOf(x[0] + bx * r, x[1] + by * r)
    }
} else if (t.kind == DimKind.PointLine) {
    val l = t.entity as? SketchEntity.Line; val p = t.a
    if (l == null || p == null) doubleArrayOf(0.0, 0.0) else {
        val f = pointOf(l, paramOf(l, p.x, p.y) ?: 0.0)
        doubleArrayOf((p.x + f[0]) / 2, (p.y + f[1]) / 2)
    }
} else when (val e = t.entity) {
    // The middle of the measuring line, level with the higher point (horizontal) or the further-right one (vertical).
    null -> {
        val a = t.a!!; val b = t.b!!
        if (t.kind == DimKind.Horizontal) doubleArrayOf((a.x + b.x) / 2, maxOf(a.y, b.y))
        else doubleArrayOf(maxOf(a.x, b.x), (a.y + b.y) / 2)
    }
    is SketchEntity.Line -> doubleArrayOf((e.start.x + e.end.x) / 2, (e.start.y + e.end.y) / 2)
    is SketchEntity.Circle -> doubleArrayOf(e.center.x + e.radius * 0.707, e.center.y + e.radius * 0.707)
    is SketchEntity.Arc -> e.pointAt(0.5)
    is SketchEntity.Spline -> pointOf(e, 0.5)
}

/** The box's usual spot moved by a sketch offset, so it stays put when zooming or orbiting. */
private fun movedAnchor(s: Sketch, t: DimTarget, cam: CameraState, base: Offset, off: DoubleArray): Offset {
    if (off[0] == 0.0 && off[1] == 0.0) return base
    val ref = dimRef(t)
    val p0 = cam.project(s.toWorld(ref[0], ref[1])) ?: return base
    val p1 = cam.project(s.toWorld(ref[0] + off[0], ref[1] + off[1])) ?: return base
    return base + Offset(p1[0] - p0[0], p1[1] - p0[1])
}

/** A finger/pen drag in pixels as a move in sketch (u, v) mm near [ref]. */
private fun dragToSketch(s: Sketch, ref: DoubleArray, cam: CameraState, dx: Float, dy: Float): DoubleArray? {
    val p0 = cam.project(s.toWorld(ref[0], ref[1])) ?: return null
    val pu = cam.project(s.toWorld(ref[0] + 1, ref[1])) ?: return null
    val pv = cam.project(s.toWorld(ref[0], ref[1] + 1)) ?: return null
    val ax = (pu[0] - p0[0]).toDouble(); val ay = (pu[1] - p0[1]).toDouble()
    val bx = (pv[0] - p0[0]).toDouble(); val by = (pv[1] - p0[1]).toDouble()
    val det = ax * by - ay * bx
    if (kotlin.math.abs(det) < 1e-9) return null // looking along the sketch
    return doubleArrayOf((dx * by - dy * bx) / det, (ax * dy - ay * dx) / det)
}

/** A dimension box: tap to type a value, drag to move it; Done applies the value. */
@Composable
private fun DimensionBox(
    controller: SketchController, target: DimTarget, anchor: Offset, colors: SketchColors,
    onDrag: (Float, Float) -> Unit,
) {
    val editing = controller.editing?.key == target.key
    val isSet = controller.isSet(target)
    val angle = target.isAngle
    val shown = if (angle) formatValue(controller.measured(target)) else app.styluscad.model.Values.fmtLength(controller.measured(target))
    val expr = controller.dimensionExpr(target)
    val unit = if (target.isAngle) "°" else ""
    val prefix = when (target.kind) { DimKind.Diameter -> "⌀ "; DimKind.Radius -> "R "; DimKind.Horizontal -> "↔ "; DimKind.Vertical -> "↕ "; DimKind.LineAngle -> "∠ "; else -> "" }
    var size by remember { mutableStateOf(IntSize.Zero) }
    val shape = RoundedCornerShape(8.dp)

    val drag by androidx.compose.runtime.rememberUpdatedState(onDrag)
    val boxModifier = Modifier
        .offset { IntOffset((anchor.x - size.width / 2).roundToInt(), (anchor.y - size.height / 2).roundToInt()) }
        .onSizeChanged { size = it }
        .pointerInput(target.key) {
            detectDragGestures { change, amount -> change.consume(); drag(amount.x, amount.y) }
        }

    if (!editing) {
        val border = if (isSet) colors.line else colors.muted
        Box(
            boxModifier
                .background(colors.panel, shape)
                .border(1.5.dp, border, shape)
                .clickable(onClickLabel = tx(R.string.edit_dimension)) { controller.editing = target }
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text("$prefix$shown$unit" + (expr?.let { "  ƒ" } ?: ""), color = if (isSet) colors.text else colors.muted, fontSize = 14.sp,
                fontWeight = if (isSet) FontWeight.SemiBold else FontWeight.Normal)
        }
    } else {
        // Our own number pad: opens on every tap, pen or finger, and keeps
        // the drawing visible (the system keyboard stays hidden for the pen).
        var text by remember(target.key) {
            mutableStateOf(expr?.let { if (angle) it else app.styluscad.model.Values.showLength(it) } ?: shown)
        }
        var fresh by remember(target.key) { mutableStateOf(true) } // first key replaces the value
        fun press(key: String) {
            text = padInput(text, fresh, key)
            fresh = false
        }
        fun apply() {
            val number = if (angle) app.styluscad.model.Values.number(text) else app.styluscad.model.Values.length(text)
            if (number == null) { controller.message = tx(R.string.type_a_number_like_25_or); return }
            val keep = if (app.styluscad.model.Values.isExpression(text)) (if (angle) text else app.styluscad.model.Values.storeLength(text)) else null
            if (controller.setDimension(target, number, keep)) controller.editing = null
        }
        NumberPad(
            anchor = anchor,
            title = when (target.kind) {
                DimKind.Length -> if (target.role.isNotEmpty()) target.role.replaceFirstChar { it.uppercase() } else "Length"
                DimKind.Angle -> "Angle"
                DimKind.Diameter -> "Diameter"
                DimKind.Radius -> "Radius"
                DimKind.Horizontal -> tx(R.string.horizontal_distance)
                DimKind.Vertical -> tx(R.string.vertical_distance)
                DimKind.LineAngle -> tx(R.string.angle_between)
                DimKind.PointLine -> tx(R.string.point_to_line)
            },
            text = text,
            unit = if (target.isAngle) "°" else app.styluscad.model.Design.unit.label,
            allowNegative = true,
            colors = colors,
            onKey = ::press,
            onDone = ::apply,
            onCancel = { controller.editing = null },
        )
    }
}

/** Compact keypad shown beside a dimension box. */
@Composable
fun NumberPad(
    anchor: Offset,
    title: String,
    text: String,
    unit: String,
    allowNegative: Boolean,
    colors: SketchColors,
    onKey: (String) -> Unit,
    onDone: () -> Unit,
    onCancel: () -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    var parent by remember { mutableStateOf(IntSize.Zero) }
    val shape = RoundedCornerShape(14.dp)
    Box(Modifier.fillMaxSize().onSizeChanged { parent = it }) {
        Column(
            Modifier
                .offset {
                    // Beside the box, kept on screen.
                    val x = (anchor.x + 40).roundToInt().coerceIn(8, (parent.width - size.width - 8).coerceAtLeast(8))
                    val y = (anchor.y - size.height / 2).roundToInt().coerceIn(8, (parent.height - size.height - 8).coerceAtLeast(8))
                    IntOffset(x, y)
                }
                .onSizeChanged { size = it }
                .scaledWidth(232.dp)
                .background(colors.panel, shape)
                .border(1.5.dp, colors.line, shape)
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(title, color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Box(
                Modifier.fillMaxWidth().background(colors.border.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                Text("${text.ifEmpty { "0" }} $unit", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            }
            Keypad(allowNegative, colors, onKey, onCancel, onDone)
        }
    }
}

/** Digits, point, backspace and minus, with Cancel and Done/OK. */
@Composable
fun Keypad(
    @Suppress("UNUSED_PARAMETER") allowNegative: Boolean = true,
    colors: SketchColors,
    onKey: (String) -> Unit,
    onCancel: () -> Unit,
    onDone: () -> Unit,
    doneLabel: String = "Done",
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // ƒx: type a parameter by name. Only there once parameters exist.
        var paramsOpen by remember { mutableStateOf(false) }
        val params = app.styluscad.model.Design.parameters
        if (params.isNotEmpty()) Row {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.weight(1f).heightIn(min = 40.dp)
                    .background(colors.line.copy(alpha = 0.25f), RoundedCornerShape(8.dp))
                    .clickable { paramsOpen = true },
            ) {
                Text(tx(R.string.x_parameter), color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                androidx.compose.material3.DropdownMenu(expanded = paramsOpen, onDismissRequest = { paramsOpen = false }) {
                    params.forEach { p ->
                        androidx.compose.material3.DropdownMenuItem(
                            text = { Text("${p.name}  = ${p.text.substringBefore(" [")}") },
                            onClick = { paramsOpen = false; onKey(p.name) },
                        )
                    }
                }
            }
        }
        val rows = listOf(
            listOf("7", "8", "9", "⌫"),
            listOf("4", "5", "6", "−"),
            listOf("1", "2", "3", "."),
        )
        for (row in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (key in row) PadKey(key, colors, enabled = key.isNotEmpty()) { onKey(key) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            PadKey("0", colors) { onKey("0") }
            PadKey("Cancel", colors, weight = 1.2f) { onCancel() }
            PadKey(doneLabel, colors, weight = 1.8f, primary = true) { onDone() }
        }
    }
}

/**
 * What a key does to the typed text. The first key after opening replaces
 * it, apart from operators, which carry on from the value shown.
 */
fun padInput(text: String, fresh: Boolean, key: String): String = when (key) {
    "⌫" -> if (fresh) "" else text.dropLast(1)
    // On a fresh value the minus starts a new negative number ("−" then "5" = -5).
    "−", "±" -> if (fresh) "-" else if (text.startsWith("-")) text.drop(1) else "-$text"
    "+", "-", "×", "÷", ")" -> text + key
    "(" -> if (fresh || text == "0") "(" else text + key
    "." -> if ("." in text && !fresh) text else (if (fresh) "0." else "$text.")
    else -> if (fresh || text == "0") key else text + key
}

@Composable
private fun RowScope.PadKey(
    label: String,
    colors: SketchColors,
    enabled: Boolean = true,
    weight: Float = 1f,
    primary: Boolean = false,
    small: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .weight(weight)
            .height(if (small) 40.dp else 48.dp)
            .background(
                when {
                    primary -> colors.line
                    enabled -> colors.border.copy(alpha = 0.35f)
                    else -> Color.Transparent
                },
                shape,
            )
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        if (enabled) {
            Text(label, color = if (primary) Color.White else colors.text,
                fontSize = if (label.length > 1 && label != "⌫") 14.sp else 18.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
