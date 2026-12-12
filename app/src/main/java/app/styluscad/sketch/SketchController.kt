package app.styluscad.sketch

import app.styluscad.tx
import app.styluscad.shown
import app.styluscad.R
import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.styluscad.viewport.CameraState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

enum class SketchTool(val label: String, val draws: Boolean) {
    Line("Line", true), Arc("Arc", true), Circle("Circle", true), Rectangle("Rectangle", true),
    Polygon("Polygon", true), Spline("Spline", true),
    Select("Select", false), Dimension("Dimension", false), Constraint("Constraint", false),
    Trim("Trim", false), Offset("Offset", false), Fillet("Fillet", false), Project("Project", false),
}

/** How the shape tools draw. */
enum class RectMode(val label: String) { Corners(tx(R.string.n_2_corners)), Center("Centre") }
enum class CircleMode(val label: String) { Center("Centre"), TwoPoint(tx(R.string.n_2_point)), ThreePoint(tx(R.string.n_3_point)) }
enum class ArcMode(val label: String) { ThreePoint(tx(R.string.n_3_point)), Tangent("Tangent") }

/**
 * A spot the pen would snap to, shown with a small symbol: kind 0 point,
 * 1 midpoint, 2 arc middle, 3 shape centre, 4 crossing, 5 tangent,
 * 6 perpendicular, 7 on a line's extension (guide drawn from fromU/fromV).
 */
data class SnapHint(val u: Double, val v: Double, val kind: Int, val fromU: Double = Double.NaN, val fromV: Double = Double.NaN)

/** What keeps a snapped new point where it was snapped. [from] is the line's other end, if any. */
sealed interface SnapTie {
    fun apply(s: Sketch, p: SketchPoint, from: SketchPoint?)
}

/** Halfway between [a] and [b] (line middles, rectangle centres). */
data class MidTie(val a: SketchPoint, val b: SketchPoint) : SnapTie {
    override fun apply(s: Sketch, p: SketchPoint, from: SketchPoint?) {
        s.constraints += Constraint(ConstraintType.Midpoint, p, a, c = b)
    }
}

/** On each of [on]: a crossing (two pieces) or a line's extension (one line). */
data class OnTie(val on: List<SketchEntity>) : SnapTie {
    override fun apply(s: Sketch, p: SketchPoint, from: SketchPoint?) {
        for (e in on) when (e) {
            is SketchEntity.Line -> s.constraints += Constraint(ConstraintType.PointOnLine, p, e.start, c = e.end)
            is SketchEntity.Circle -> s.constraints += Constraint(ConstraintType.PointOnCircle, p, e.center, circle = e)
            is SketchEntity.Arc -> s.constraints += Constraint(ConstraintType.PointOnCircle, p, e.center, circle = e)
            is SketchEntity.Spline -> {}
        }
    }
}

/** The new line touches [round] (a circle or arc) at this point. */
data class TangentTie(val round: SketchEntity) : SnapTie {
    override fun apply(s: Sketch, p: SketchPoint, from: SketchPoint?) {
        val c = centerOf(round) ?: return
        s.constraints += Constraint(ConstraintType.PointOnCircle, p, c, circle = round)
        if (from != null) s.constraints += Constraint(ConstraintType.Tangent, from, p, circle = round, c = c)
    }
}

/** The new line meets [line] at a right angle, ending on it. */
data class PerpendicularTie(val line: SketchEntity.Line) : SnapTie {
    override fun apply(s: Sketch, p: SketchPoint, from: SketchPoint?) {
        s.constraints += Constraint(ConstraintType.PointOnLine, p, line.start, c = line.end)
        if (from != null) s.constraints += Constraint(ConstraintType.Perpendicular, from, p, c = line.start, d = line.end)
    }
}

/** Constraints the user can add by tapping geometry. */
enum class ConstraintTool(val label: String, val hint: String) {
    Horizontal("Horizontal", tx(R.string.tap_a_line)),
    Vertical("Vertical", tx(R.string.tap_a_line)),
    Parallel("Parallel", tx(R.string.tap_two_lines)),
    Perpendicular("Perpendicular", tx(R.string.tap_two_lines)),
    Equal("Equal", tx(R.string.tap_two_lines_or_two_circles)),
    Tangent("Tangent", tx(R.string.tap_a_line_and_a_circle)),
    Coincident("Coincident", tx(R.string.tap_two_points_or_a_point)),
    Midpoint("Midpoint", tx(R.string.tap_a_point_then_a_line)),
    Concentric("Concentric", tx(R.string.tap_two_circles_or_arcs)),
    Fix("Fix", tx(R.string.tap_a_point_to_lock_it)),
    LineAngle(tx(R.string.angle_between), tx(R.string.tap_two_lines)),
    PointLine(tx(R.string.point_to_line), tx(R.string.tap_a_point_then_a_line)),
    HorizontalDistance(tx(R.string.horizontal_distance), tx(R.string.tap_two_points_lines_or_circles)),
    VerticalDistance(tx(R.string.vertical_distance), tx(R.string.tap_two_points_lines_or_circles)),
}

/** What a dimension box measures. */
enum class DimKind { Length, Angle, Diameter, Radius, Horizontal, Vertical, LineAngle, PointLine }

/**
 * A dimension box: either an existing dimension constraint, or a pending
 * one showing the measured value of a shape just drawn, ready to be typed.
 */
data class DimTarget(
    val kind: DimKind,
    val entity: SketchEntity?,
    val role: String = "",
    /** Horizontal/vertical distance between two points (entity is then null). */
    val a: SketchPoint? = null,
    val b: SketchPoint? = null,
    /** Angle between: the second line. */
    val other: SketchEntity? = null,
) {
    val key get() = if (entity != null) "${System.identityHashCode(entity)}-$kind-$role-${System.identityHashCode(other)}-${System.identityHashCode(a)}"
        else "${System.identityHashCode(a)}-${System.identityHashCode(b)}-$kind"
    val isPair get() = kind == DimKind.Horizontal || kind == DimKind.Vertical
    /** Shown in degrees. */
    val isAngle get() = kind == DimKind.Angle || kind == DimKind.LineAngle
}

/** Signed angle (degrees, -180..180) from line [l1]'s direction to [l2]'s. */
fun angleBetween(l1: SketchEntity.Line, l2: SketchEntity.Line): Double {
    var d = l2.angleDeg - l1.angleDeg
    while (d > 180) d -= 360
    while (d <= -180) d += 360
    return d
}

/** Distance from point [p] to the endless line through [l]. */
fun pointLineDistance(p: SketchPoint, l: SketchEntity.Line): Double {
    val len = l.length
    if (len < 1e-12) return hypot(p.x - l.start.x, p.y - l.start.y)
    return abs((l.end.x - l.start.x) * (l.start.y - p.y) - (l.start.x - p.x) * (l.end.y - l.start.y)) / len
}

/** A tapped point or entity of the sketch, and where the tap fell (sketch u, v). */
data class Pick(val point: SketchPoint?, val entity: SketchEntity?, val u: Double, val v: Double)

/** Shape being drawn right now (pen down), in sketch coordinates. */
data class Draft(
    val tool: SketchTool,
    val startX: Double, val startY: Double,
    val endX: Double, val endY: Double,
    val horizontal: Boolean = false,
    val vertical: Boolean = false,
    val snapStart: SketchPoint? = null,
    val snapEnd: SketchPoint? = null,
    /** Midpoints of lines the start/end snapped to (the point is tied there). */
    val midStart: SnapTie? = null,
    val midEnd: SnapTie? = null,
    /** Tangent arc: the line it carries on from. */
    val tangentFrom: SketchEntity.Line? = null,
    /** Arc: the stroke's point furthest from the line start-end (the arc goes through it). */
    val midX: Double = 0.0, val midY: Double = 0.0, val bulge: Double = 0.0,
    /** Spline: the stroke as drawn (sketch u, v). */
    val path: List<DoubleArray> = emptyList(),
)

/**
 * Sketch mode state and drawing logic. Plain Kotlin with Compose state, so
 * the overlay redraws whenever [version] changes.
 */
class SketchController {
    var sketch by mutableStateOf<Sketch?>(null)
        private set
    var tool by mutableStateOf(SketchTool.Line)
    var draft by mutableStateOf<Draft?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var editing by mutableStateOf<DimTarget?>(null)
    /** Bumped on every change, so anything reading the sketch redraws. */
    var version by mutableIntStateOf(0)
        private set

    /** Finished sketches, shown greyed out unless hidden (used by a feature). */
    val finished = mutableStateListOf<Sketch>()
    val hidden = mutableStateListOf<Sketch>()

    /** Boxes for the shape just drawn, until a value is typed or the next shape. */
    val pending = mutableStateListOf<DimTarget>()

    /** Selected pieces: taps add or drop one, a box in the Select tool takes many. */
    val selection = mutableStateListOf<SketchEntity>()
    /** The last selected piece; setting it replaces the selection (null clears). */
    var selected: SketchEntity?
        get() = selection.lastOrNull()
        set(v) { selection.clear(); if (v != null) selection += v }
    /** Trim tool: the piece that would go (sketch u, v polyline), shown while the pen is near. */
    var trimPreview by mutableStateOf<List<DoubleArray>?>(null)
        private set
    /** Offset, fillet, pattern: the new pieces for the values being typed (on a copy of the sketch). */
    var opPreview by mutableStateOf<Pair<Sketch, List<SketchEntity>>?>(null)
        private set
    /** Fillet tool: the corner tapped, waiting for a radius. */
    var filletTarget by mutableStateOf<SketchPoint?>(null)
    /** Selection bar: waiting for the mirror line to be tapped. */
    var mirrorPending by mutableStateOf(false)
    /** Selection bar: the pattern panel is open. */
    var patternOpen by mutableStateOf(false)
    /** Project tool: what to do with a tap on the model (set by the screen, which can reach the model). */
    var projectHandler: ((Float, Float) -> Unit)? = null

    var rectMode by mutableStateOf(RectMode.Corners)
    /** Polygon tool: number of sides (3–12). */
    var polygonSides by mutableStateOf(6)
    var circleMode by mutableStateOf(CircleMode.Center)
    var arcMode by mutableStateOf(ArcMode.ThreePoint)
    /** The snap the pen is near (point or midpoint), shown while drawing or hovering. */
    var snapHint by mutableStateOf<SnapHint?>(null)
    /** Middles and centres near the pen, shown faintly so they're easy to find. */
    var guideMarks by mutableStateOf<List<SnapHint>>(emptyList())
        private set

    /** Select tool: the box being dragged (screen x0, y0, x1, y1), or null. */
    var selectBox by mutableStateOf<FloatArray?>(null)
        private set
    /** Constraint tool: which constraint, and what has been tapped so far. */
    var constraintTool by mutableStateOf(ConstraintTool.Horizontal)
    val picks = mutableStateListOf<Pick>()
    /** Offset tool: the entity whose shape is offset, waiting for a distance. */
    var offsetTarget by mutableStateOf<SketchEntity?>(null)
    /** Offset: rounded corners keep their radius (true) or follow the offset (false, as in Fusion). */
    var offsetKeepCorners by mutableStateOf(true)
    /** When editing a finished sketch: the sketch being replaced. */
    var editOf by mutableStateOf<Sketch?>(null)
        private set

    private var downX = 0f
    private var downY = 0f

    private val undoStack = ArrayDeque<Sketch>()
    private val redoStack = ArrayDeque<Sketch>()

    val active get() = sketch != null
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    /** Starts a sketch on a plane (origin, u, v in component coordinates) of a component placed at [placement]. */
    fun start(frame: DoubleArray, label: String, placement: DoubleArray = app.styluscad.NativeCore.IDENTITY) {
        begin(Sketch(frame, label).also { it.placement = placement; it.solve() }, null)
    }

    fun start(plane: SketchPlane, placement: DoubleArray = app.styluscad.NativeCore.IDENTITY) = start(plane.frame, plane.label, placement)

    /** Opens a finished sketch for changes (a copy; [finish] hands it back). */
    fun edit(original: Sketch) {
        begin(original.copy().also { it.solve() }, original)
    }

    private fun begin(s: Sketch, original: Sketch?) {
        sketch = s
        editOf = original
        tool = SketchTool.Line
        undoStack.clear(); redoStack.clear(); pending.clear(); picks.clear()
        selected = null; offsetTarget = null
        message = null
        changed()
    }

    /**
     * Ends sketch mode. Returns the sketch if it has anything in it. A new
     * sketch joins [finished]; an edited one is handed back for the caller
     * to swap in (see [editOf], read it before calling).
     */
    fun finish(): Sketch? {
        val s = sketch ?: return null
        val wasEdit = editOf != null
        sketch = null
        draft = null
        editing = null
        editOf = null
        pending.clear(); picks.clear(); selected = null; offsetTarget = null
        if (s.entities.isNotEmpty() && !wasEdit) finished += s
        changed()
        return s.takeIf { it.entities.isNotEmpty() || wasEdit }
    }

    fun clearAll() {
        sketch = null; draft = null; editing = null; editOf = null; selected = null; offsetTarget = null; picks.clear()
        pending.clear(); finished.clear(); hidden.clear(); undoStack.clear(); redoStack.clear()
        changed()
    }

    fun undo() {
        val current = sketch ?: return
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(current.copy())
        sketch = previous
        pending.clear(); editing = null; selected = null; picks.clear(); offsetTarget = null
        changed()
    }

    fun redo() {
        val current = sketch ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(current.copy())
        sketch = next
        pending.clear(); editing = null; selected = null; picks.clear(); offsetTarget = null
        changed()
    }

    // ---- Drawing ----

    fun onDraw(action: Int, sx: Float, sy: Float, cam: CameraState) {
        val s = sketch ?: return
        if (!tool.draws) {
            when (action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = sx; downY = sy; editing = null; selectBox = null
                    if (tool == SketchTool.Trim) hover(sx, sy, cam)
                }
                MotionEvent.ACTION_MOVE -> {
                    if (tool == SketchTool.Select && hypot(sx - downX, sy - downY) >= 16f) selectBox = floatArrayOf(downX, downY, sx, sy)
                    if (tool == SketchTool.Trim) hover(sx, sy, cam)
                }
                MotionEvent.ACTION_UP -> {
                    val box = selectBox
                    selectBox = null
                    trimPreview = null
                    if (box != null) boxSelect(s, box, cam)
                    else if (hypot(sx - downX, sy - downY) < 16f) onTap(s, sx, sy, cam)
                }
                MotionEvent.ACTION_CANCEL -> selectBox = null
            }
            return
        }
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                editing = null
                val hit = snap(s, sx, sy, cam) ?: return
                var tangentFrom: SketchEntity.Line? = null
                if (tool == SketchTool.Arc && arcMode == ArcMode.Tangent) {
                    // Starts on the end of a line and carries on smoothly from it.
                    tangentFrom = hit.point?.let { p -> s.entities.filterIsInstance<SketchEntity.Line>().singleOrNull { it.start === p || it.end === p } }
                    if (tangentFrom == null) { message = tx(R.string.start_a_tangent_arc_on_the); return }
                }
                showSnap(hit)
                draft = Draft(tool, hit.x, hit.y, hit.x, hit.y, snapStart = hit.point, midStart = hit.mid, tangentFrom = tangentFrom,
                    path = if (tool == SketchTool.Spline) listOf(doubleArrayOf(hit.x, hit.y)) else emptyList())
            }
            MotionEvent.ACTION_MOVE -> {
                val d = draft ?: return
                val hit = snap(s, sx, sy, cam) ?: return
                showSnap(hit)
                var next = d.copy(endX = hit.x, endY = hit.y, snapEnd = hit.point, midEnd = hit.mid)
                if (d.tool == SketchTool.Spline) planePoint(s, sx, sy, cam)?.let { raw -> next = next.copy(path = d.path + listOf(raw)) }
                val throughThree = (d.tool == SketchTool.Arc && arcMode == ArcMode.ThreePoint) ||
                    (d.tool == SketchTool.Circle && circleMode == CircleMode.ThreePoint)
                if (throughThree) {
                    // Remember the stroke point furthest from the chord: the arc passes through it.
                    val raw = planePoint(s, sx, sy, cam)
                    if (raw != null) {
                        val bulge = chordDistance(d.startX, d.startY, hit.x, hit.y, raw[0], raw[1])
                        if (bulge > d.bulge) next = next.copy(midX = raw[0], midY = raw[1], bulge = bulge)
                    }
                }
                draft = withAutoConstraints(next, cam)
            }
            MotionEvent.ACTION_UP -> {
                val d = draft ?: return
                draft = null
                snapHint = null; guideMarks = emptyList()
                commit(s, d, cam)
            }
            MotionEvent.ACTION_CANCEL -> { draft = null; snapHint = null; guideMarks = emptyList() }
        }
    }

    /** Horizontal/vertical lock for lines within 3 degrees, like Fusion. */
    private fun withAutoConstraints(d: Draft, cam: CameraState): Draft {
        if (d.tool != SketchTool.Line || d.snapEnd != null) return d.copy(horizontal = false, vertical = false)
        val dx = d.endX - d.startX
        val dy = d.endY - d.startY
        if (hypot(dx, dy) < 1e-9) return d
        val angle = abs(Math.toDegrees(kotlin.math.atan2(dy, dx)))
        return when {
            angle < 3 || angle > 177 -> d.copy(endY = d.startY, horizontal = true, vertical = false)
            abs(angle - 90) < 3 -> d.copy(endX = d.startX, vertical = true, horizontal = false)
            else -> d.copy(horizontal = false, vertical = false)
        }
    }

    private fun commit(s: Sketch, d: Draft, cam: CameraState) {
        val size = hypot(d.endX - d.startX, d.endY - d.startY)
        val minSize = cam.mmPerPixelAt(s.toWorld(d.startX, d.startY)) * 6
        if (size < minSize) {
            // A tap, not a shape: select what's under the pen, whatever the tool.
            val tol = cam.mmPerPixelAt(s.toWorld(d.startX, d.startY)) * 20
            val e = s.entities.minByOrNull { distanceTo(it, d.startX, d.startY) }
            val hit = if (e != null && distanceTo(e, d.startX, d.startY) < tol) e else null
            if (!mirrorTap(s, hit)) tapEntity(hit)
            changed()
            return
        }

        val before = s.copy()
        fun pointAt(snapped: SketchPoint?, x: Double, y: Double, mid: SnapTie? = null, from: SketchPoint? = null): SketchPoint =
            snapped ?: s.addPoint(x, y).also { p ->
                // Snapped to a middle, centre, crossing, tangent…: keep it there.
                mid?.apply(s, p, from)
            }
        val newPending = ArrayList<DimTarget>()

        when (d.tool) {
            SketchTool.Line -> {
                val a = pointAt(d.snapStart, d.startX, d.startY, d.midStart)
                val b = pointAt(d.snapEnd, d.endX, d.endY, d.midEnd, from = a)
                if (a === b) return
                val line = SketchEntity.Line(a, b)
                s.entities += line
                when {
                    d.horizontal -> s.constraints += Constraint(ConstraintType.Horizontal, a, b, owner = line)
                    d.vertical -> s.constraints += Constraint(ConstraintType.Vertical, a, b, owner = line)
                }
                newPending += DimTarget(DimKind.Length, line)
                if (!d.horizontal && !d.vertical) newPending += DimTarget(DimKind.Angle, line)
            }
            SketchTool.Rectangle -> {
                if (abs(d.endX - d.startX) < minSize || abs(d.endY - d.startY) < minSize) return
                val c0: SketchPoint; val c1: SketchPoint; val c2: SketchPoint; val c3: SketchPoint
                if (rectMode == RectMode.Center) {
                    // Dragged from the centre to a corner; the centre stays in the middle.
                    val hx = abs(d.endX - d.startX); val hy = abs(d.endY - d.startY)
                    val cx = d.startX; val cy = d.startY
                    c0 = s.addPoint(cx - hx, cy - hy); c1 = s.addPoint(cx + hx, cy - hy)
                    c2 = s.addPoint(cx + hx, cy + hy); c3 = s.addPoint(cx - hx, cy + hy)
                    val center = pointAt(d.snapStart, cx, cy, d.midStart)
                    s.constraints += Constraint(ConstraintType.Midpoint, center, c0, c = c2)
                } else {
                    c0 = pointAt(d.snapStart, d.startX, d.startY, d.midStart)
                    c2 = pointAt(d.snapEnd, d.endX, d.endY, d.midEnd)
                    c1 = s.addPoint(d.endX, d.startY)
                    c3 = s.addPoint(d.startX, d.endY)
                }
                val bottom = SketchEntity.Line(c0, c1)
                val right = SketchEntity.Line(c1, c2)
                val top = SketchEntity.Line(c2, c3)
                val left = SketchEntity.Line(c3, c0)
                s.entities += listOf(bottom, right, top, left)
                s.constraints += Constraint(ConstraintType.Horizontal, c0, c1, owner = bottom)
                s.constraints += Constraint(ConstraintType.Vertical, c1, c2, owner = right)
                s.constraints += Constraint(ConstraintType.Horizontal, c2, c3, owner = top)
                s.constraints += Constraint(ConstraintType.Vertical, c3, c0, owner = left)
                newPending += DimTarget(DimKind.Length, bottom, "width")
                newPending += DimTarget(DimKind.Length, right, "height")
            }
            SketchTool.Polygon -> {
                // Regular polygon: centre, then a corner. Its corners sit on a helper
                // circle and its sides are equal, so it stays regular when sized.
                val n = polygonSides.coerceIn(3, 12)
                val center = pointAt(d.snapStart, d.startX, d.startY, d.midStart)
                val start = kotlin.math.atan2(d.endY - d.startY, d.endX - d.startX)
                val ring = SketchEntity.Circle(center, size).also { it.construction = true }
                s.entities += ring
                val corners = (0 until n).map { k ->
                    val a = start + 2 * PI * k / n
                    s.addPoint(d.startX + size * kotlin.math.cos(a), d.startY + size * kotlin.math.sin(a))
                }
                val sides = (0 until n).map { k -> SketchEntity.Line(corners[k], corners[(k + 1) % n]) }
                s.entities += sides
                corners.forEach { s.constraints += Constraint(ConstraintType.PointOnCircle, it, center, circle = ring) }
                for (k in 1 until n) s.constraints += Constraint(ConstraintType.EqualLength, sides[0].start, sides[0].end, c = sides[k].start, d = sides[k].end)
                newPending += DimTarget(DimKind.Diameter, ring)
            }
            SketchTool.Spline -> {
                // A smooth curve through the stroke: a few fit points picked from it.
                val tolerance = cam.mmPerPixelAt(s.toWorld(d.startX, d.startY)) * 10
                val raw = d.path + listOf(doubleArrayOf(d.endX, d.endY))
                val kept = simplifyStroke(raw, tolerance).toMutableList()
                // Not more than 12 fit points; long gentle strokes get fewer.
                while (kept.size > 12) kept.removeAt((1 until kept.size - 1).minByOrNull { i ->
                    chordDistance(kept[i - 1][0], kept[i - 1][1], kept[i + 1][0], kept[i + 1][1], kept[i][0], kept[i][1])
                }!!)
                if (kept.size < 3) kept.add(1, raw[raw.size / 2])
                val first = pointAt(d.snapStart, d.startX, d.startY, d.midStart)
                val closes = d.snapEnd != null && d.snapEnd === first
                val last = if (closes) first else pointAt(d.snapEnd, d.endX, d.endY, d.midEnd)
                val inner = kept.subList(1, kept.size - 1).map { s.addPoint(it[0], it[1]) }
                s.entities += SketchEntity.Spline(listOf(first) + inner + listOf(last))
                message = tx(R.string.spline_drawn_drag_its_points_to)
            }
            SketchTool.Circle -> {
                val circle: SketchEntity.Circle
                when (circleMode) {
                    CircleMode.Center -> {
                        circle = SketchEntity.Circle(pointAt(d.snapStart, d.startX, d.startY, d.midStart), size)
                        s.entities += circle
                    }
                    CircleMode.TwoPoint -> {
                        // The stroke is a diameter.
                        val center = s.addPoint((d.startX + d.endX) / 2, (d.startY + d.endY) / 2)
                        circle = SketchEntity.Circle(center, size / 2)
                        s.entities += circle
                        listOfNotNull(d.snapStart, d.snapEnd).forEach { s.constraints += Constraint(ConstraintType.PointOnCircle, it, center, circle = circle) }
                    }
                    CircleMode.ThreePoint -> {
                        val c = circleThrough(d.startX, d.startY, d.midX, d.midY, d.endX, d.endY)
                        if (c == null || d.bulge < minSize * 0.5) { message = tx(R.string.draw_one_stroke_through_three_points); return }
                        val center = s.addPoint(c[0], c[1])
                        circle = SketchEntity.Circle(center, c[2])
                        s.entities += circle
                        listOfNotNull(d.snapStart, d.snapEnd).forEach { s.constraints += Constraint(ConstraintType.PointOnCircle, it, center, circle = circle) }
                    }
                }
                newPending += DimTarget(DimKind.Diameter, circle)
            }
            SketchTool.Arc -> if (d.tangentFrom != null) {
                val l = d.tangentFrom
                val p = d.snapStart ?: return
                val other = if (l.start === p) l.end else l.start
                val ta = tangentArc(p.x, p.y, p.x - other.x, p.y - other.y, d.endX, d.endY)
                if (ta == null) { message = tx(R.string.bend_away_from_the_line_s); return }
                val e = pointAt(d.snapEnd, d.endX, d.endY, d.midEnd)
                if (e === p) return
                val center = s.addPoint(ta[0], ta[1])
                val arc = if (ta[3] > 0) SketchEntity.Arc(center, p, e, ta[2]) else SketchEntity.Arc(center, e, p, ta[2])
                s.addArc(arc)
                s.constraints += Constraint(ConstraintType.Tangent, l.start, l.end, circle = arc, c = center)
                newPending += DimTarget(DimKind.Radius, arc)
            } else {
                val c = circleThrough(d.startX, d.startY, d.midX, d.midY, d.endX, d.endY)
                if (c == null || d.bulge < minSize * 0.5) {
                    message = tx(R.string.draw_the_arc_as_a_curve)
                    return
                }
                val a = pointAt(d.snapStart, d.startX, d.startY)
                val b = pointAt(d.snapEnd, d.endX, d.endY)
                if (a === b) return
                val center = s.addPoint(c[0], c[1])
                // Arcs run anticlockwise: if the bend is on the right of start->end, swap the ends.
                val cross = (d.endX - d.startX) * (d.midY - d.startY) - (d.endY - d.startY) * (d.midX - d.startX)
                val arc = if (cross < 0) SketchEntity.Arc(center, a, b, c[2]) else SketchEntity.Arc(center, b, a, c[2])
                s.addArc(arc)
                newPending += DimTarget(DimKind.Radius, arc)
            }
            else -> return
        }

        val outcome = s.solve()
        if (!outcome.ok) {
            sketch = before
            message = tx(R.string.that_shape_couldn_t_be_solved)
        } else {
            undoStack.addLast(before)
            redoStack.clear()
            pending.clear()
            pending += newPending
            message = null
        }
        changed()
    }

    // ---- Dimensions ----

    /** Current value shown in a box: mm, degrees, or diameter mm. */
    fun measured(t: DimTarget): Double = if (t.kind == DimKind.LineAngle) {
        val l1 = t.entity as? SketchEntity.Line; val l2 = t.other as? SketchEntity.Line
        if (l1 == null || l2 == null) 0.0 else abs(angleBetween(l1, l2))
    } else if (t.kind == DimKind.PointLine) {
        val l = t.entity as? SketchEntity.Line; val p = t.a
        if (l == null || p == null) 0.0 else pointLineDistance(p, l)
    } else when (val e = t.entity) {
        is SketchEntity.Line -> if (t.kind == DimKind.Angle) e.angleDeg else e.length
        is SketchEntity.Circle -> e.radius * 2
        is SketchEntity.Arc -> if (t.kind == DimKind.Diameter) e.radius * 2 else e.radius
        is SketchEntity.Spline -> 0.0
        null -> {
            val a = t.a; val b = t.b
            if (a == null || b == null) 0.0 else if (t.kind == DimKind.Horizontal) abs(b.x - a.x) else abs(b.y - a.y)
        }
    }

    /** All boxes to show: dimensions already set, then pending ones. */
    fun dimensionTargets(): List<DimTarget> {
        val s = sketch ?: return emptyList()
        val set = s.constraints.filter { it.isDimension && (it.owner != null || it.type == ConstraintType.DistanceX || it.type == ConstraintType.DistanceY) }.map { c ->
            when (c.type) {
                ConstraintType.DistanceX -> DimTarget(DimKind.Horizontal, null, a = c.a, b = c.b)
                ConstraintType.DistanceY -> DimTarget(DimKind.Vertical, null, a = c.a, b = c.b)
                ConstraintType.LineAngle -> DimTarget(DimKind.LineAngle, c.owner!!,
                    other = s.entities.firstOrNull { it is SketchEntity.Line && it.start === c.c && it.end === c.d })
                ConstraintType.PointLineDistance -> DimTarget(DimKind.PointLine, c.owner!!, a = c.a)
                ConstraintType.Angle -> DimTarget(DimKind.Angle, c.owner!!)
                ConstraintType.Radius -> DimTarget(if (c.owner is SketchEntity.Arc) DimKind.Radius else DimKind.Diameter, c.owner!!)
                else -> DimTarget(DimKind.Length, c.owner!!)
            }
        }
        val setKeys = set.map { it.key }.toSet()
        return set + pending.filter { it.key !in setKeys }
    }

    fun isSet(t: DimTarget): Boolean = findDimension(t) != null

    /** The parameter text a dimension follows, if any. */
    fun dimensionExpr(t: DimTarget): String? = findDimension(t)?.expr

    // Box positions of dimensions not typed yet (they move into the constraint once set).
    private val pendingOffsets = HashMap<String, DoubleArray>()

    /** How far (sketch mm, u and v) a dimension's box has been dragged from its usual spot. */
    fun labelOffset(t: DimTarget): DoubleArray =
        findDimension(t)?.let { doubleArrayOf(it.labelU, it.labelV) } ?: pendingOffsets[t.key] ?: doubleArrayOf(0.0, 0.0)

    fun moveLabel(t: DimTarget, du: Double, dv: Double) {
        val c = findDimension(t)
        if (c != null) { c.labelU += du; c.labelV += dv }
        else pendingOffsets.getOrPut(t.key) { doubleArrayOf(0.0, 0.0) }.let { it[0] += du; it[1] += dv }
        changed()
    }

    private fun findDimension(t: DimTarget): Constraint? {
        val s = sketch ?: return null
        val type = when (t.kind) {
            DimKind.Length -> ConstraintType.Distance
            DimKind.Angle -> ConstraintType.Angle
            DimKind.Diameter, DimKind.Radius -> ConstraintType.Radius
            DimKind.Horizontal -> ConstraintType.DistanceX
            DimKind.Vertical -> ConstraintType.DistanceY
            DimKind.LineAngle -> ConstraintType.LineAngle
            DimKind.PointLine -> ConstraintType.PointLineDistance
        }
        if (t.kind == DimKind.LineAngle) {
            val o = t.other as? SketchEntity.Line ?: return null
            return s.constraints.firstOrNull { it.type == type && it.owner === t.entity && it.c === o.start && it.d === o.end }
        }
        if (t.kind == DimKind.PointLine) return s.constraints.firstOrNull { it.type == type && it.owner === t.entity && it.a === t.a }
        if (t.isPair) return s.constraints.firstOrNull {
            it.type == type && ((it.a === t.a && it.b === t.b) || (it.a === t.b && it.b === t.a))
        }
        return s.constraints.firstOrNull { it.owner === t.entity && it.type == type }
    }

    /** Applies a typed value. Returns false (and explains) when it can't. */
    fun setDimension(t: DimTarget, value: Double, expr: String? = null): Boolean {
        val s = sketch ?: return false
        if (t.isPair && value < 0) { message = tx(R.string.type_the_distance_as_a_positive); return false }
        if (t.kind == DimKind.LineAngle && (value <= 0 || value >= 180)) { message = tx(R.string.type_an_angle_between_0_and); return false }
        if (!t.isPair && !t.isAngle && value <= 0) {
            message = if (t.kind == DimKind.Diameter) tx(R.string.a_diameter_has_to_be_above)
            else if (t.kind == DimKind.Radius) tx(R.string.a_radius_has_to_be_above)
            else tx(R.string.a_length_has_to_be_above)
            return false
        }
        val before = s.copy()
        val existing = findDimension(t)
        if (t.kind == DimKind.LineAngle) {
            // Keep the turn direction the lines have now.
            val l1 = t.entity as SketchEntity.Line; val l2 = t.other as SketchEntity.Line
            val signed = if (angleBetween(l1, l2) < 0) -value else value
            if (existing != null) existing.value = signed
            else s.constraints += Constraint(ConstraintType.LineAngle, l1.start, l1.end, c = l2.start, d = l2.end, value = signed, owner = l1)
        } else if (t.kind == DimKind.PointLine) {
            val l = t.entity as SketchEntity.Line
            if (existing != null) existing.value = value
            else s.constraints += Constraint(ConstraintType.PointLineDistance, t.a!!, l.start, c = l.end, value = value, owner = l)
        } else if (existing != null && existing.isPairDistance) {
            // Keep the points on the side they are now.
            val now = if (existing.type == ConstraintType.DistanceX) existing.b!!.x - existing.a.x else existing.b!!.y - existing.a.y
            existing.value = if (now < 0) -value else value
        } else if (existing != null) {
            existing.value = if (t.kind == DimKind.Diameter) value / 2 else value
        } else if (t.isPair) {
            val a = t.a!!; val b = t.b!!
            val horizontal = t.kind == DimKind.Horizontal
            val now = if (horizontal) b.x - a.x else b.y - a.y
            s.constraints += Constraint(if (horizontal) ConstraintType.DistanceX else ConstraintType.DistanceY, a, b,
                value = if (now < 0) -value else value)
        } else {
            s.constraints += when (val e = t.entity!!) {
                is SketchEntity.Line -> if (t.kind == DimKind.Angle) {
                    Constraint(ConstraintType.Angle, e.start, e.end, value = value, owner = e)
                } else {
                    Constraint(ConstraintType.Distance, e.start, e.end, value = value, owner = e)
                }
                is SketchEntity.Circle -> Constraint(ConstraintType.Radius, e.center, circle = e, value = value / 2, owner = e)
                is SketchEntity.Arc -> Constraint(ConstraintType.Radius, e.center, circle = e,
                    value = if (t.kind == DimKind.Diameter) value / 2 else value, owner = e)
                is SketchEntity.Spline -> return false
            }
        }
        findDimension(t)?.let { it.expr = expr; it.exprHalf = expr != null && t.kind == DimKind.Diameter }
        // A box dragged before the value was typed stays where it was put.
        pendingOffsets.remove(t.key)?.let { off -> findDimension(t)?.let { it.labelU = off[0]; it.labelV = off[1] } }
        val outcome = s.solve()
        if (!outcome.ok) {
            sketch = before
            message = if (outcome.conflict) conflictMessage(outcome, tx(R.string.that_value_conflicts_with_other_constrai))
            else tx(R.string.the_sketch_couldn_t_be_solved)
            changed()
            return false
        }
        undoStack.addLast(before)
        redoStack.clear()
        pending.removeAll { it.key == t.key }
        message = null
        changed()
        return true
    }

    // ---- Tap tools: select, dimension, constraint, trim, offset ----

    /** What's under a screen point: a point within 18 px first, else the nearest entity within 20 px. */
    fun pickAt(s: Sketch, sx: Float, sy: Float, cam: CameraState, wantPoints: Boolean): Pick? {
        val uv = planePoint(s, sx, sy, cam) ?: return null
        if (wantPoints) {
            var best: SketchPoint? = null
            var bestDist = 18f
            for (p in s.points) {
                val scr = cam.project(s.toWorld(p.x, p.y)) ?: continue
                val dist = hypot(scr[0] - sx, scr[1] - sy)
                if (dist < bestDist) { bestDist = dist; best = p }
            }
            if (best != null) return Pick(best, null, uv[0], uv[1])
        }
        val mmPerPx = cam.mmPerPixelAt(s.toWorld(uv[0], uv[1]))
        val e = s.entities.minByOrNull { distanceTo(it, uv[0], uv[1]) } ?: return null
        if (distanceTo(e, uv[0], uv[1]) > mmPerPx * 20) return null
        return Pick(null, e, uv[0], uv[1])
    }

    private fun onTap(s: Sketch, sx: Float, sy: Float, cam: CameraState) {
        when (tool) {
            SketchTool.Select -> {
                val hit = pickAt(s, sx, sy, cam, wantPoints = false)
                if (!mirrorTap(s, hit?.entity)) tapEntity(hit?.entity)
            }
            SketchTool.Dimension -> {
                val e = pickAt(s, sx, sy, cam, wantPoints = false)?.entity ?: run { message = tx(R.string.tap_a_line_circle_or_arc_2); return }
                showDimensions(e)
            }
            SketchTool.Trim -> {
                val hit = pickAt(s, sx, sy, cam, wantPoints = false) ?: run { message = tx(R.string.tap_the_piece_to_cut_away); return }
                val before = s.copy()
                val error = s.trim(hit.entity!!, hit.u, hit.v, cam.mmPerPixelAt(s.toWorld(hit.u, hit.v)) * 20)
                settle(s, before, error)
            }
            SketchTool.Project -> projectHandler?.invoke(sx, sy)
            SketchTool.Fillet -> {
                val p = pickAt(s, sx, sy, cam, wantPoints = true)?.point
                val corner = p?.takeIf { pt ->
                    val meeting = s.entities.filter { (it is SketchEntity.Line || it is SketchEntity.Arc) && pt in it.ends }
                    meeting.size == 2 && meeting.any { it is SketchEntity.Line }
                }
                if (corner == null) { message = tx(R.string.tap_a_corner_where_two_lines); return }
                filletTarget = corner
                changed()
            }
            SketchTool.Offset -> {
                val e = pickAt(s, sx, sy, cam, wantPoints = false)?.entity ?: run { message = tx(R.string.tap_the_shape_to_offset); return }
                offsetTarget = e
                changed()
            }
            SketchTool.Constraint -> {
                val wantPoints = (constraintTool in setOf(ConstraintTool.Coincident, ConstraintTool.Midpoint, ConstraintTool.Fix, ConstraintTool.PointLine) &&
                    (picks.isEmpty() || constraintTool == ConstraintTool.Coincident)) ||
                    constraintTool == ConstraintTool.HorizontalDistance || constraintTool == ConstraintTool.VerticalDistance
                val hit = pickAt(s, sx, sy, cam, wantPoints) ?: run { message = constraintTool.hint; return }
                picks += hit
                tryConstraint(s)
                changed()
            }
            else -> {}
        }
    }

    /** Applies the chosen constraint once enough has been tapped. */
    private fun tryConstraint(s: Sketch) {
        val lines = picks.mapNotNull { it.entity as? SketchEntity.Line }
        val rounds = picks.mapNotNull { it.entity?.takeIf { e -> e is SketchEntity.Circle || e is SketchEntity.Arc } }
        val pts = picks.mapNotNull { it.point }
        val before = s.copy()
        fun wrong() { message = constraintTool.hint; picks.clear() }
        fun add(c: Constraint) { s.constraints += c }
        when (constraintTool) {
            ConstraintTool.LineAngle -> {
                val lines = picks.mapNotNull { it.entity as? SketchEntity.Line }
                if (lines.size != picks.size) { picks.clear(); message = tx(R.string.tap_two_lines_2); return }
                if (picks.size < 2) { message = tx(R.string.now_tap_the_second_line); return }
                picks.clear()
                if (lines[0] === lines[1]) return wrong()
                dimensionAngleBetween(lines[0], lines[1])
                return
            }
            ConstraintTool.PointLine -> {
                if (picks.size < 2) {
                    if (picks[0].point == null) { picks.clear(); message = tx(R.string.first_tap_a_point_an_end); return }
                    message = tx(R.string.now_tap_the_line); return
                }
                val p = picks[0].point; val l = picks[1].entity as? SketchEntity.Line
                picks.clear()
                if (p == null || l == null || p === l.start || p === l.end) { message = tx(R.string.tap_a_point_then_a_line_2); return }
                val t = DimTarget(DimKind.PointLine, l, a = p)
                if (pending.none { it.key == t.key }) pending += t
                editing = t
                message = tx(R.string.type_the_distance_from_the_point)
                return
            }
            ConstraintTool.HorizontalDistance, ConstraintTool.VerticalDistance -> {
                if (picks.size < 2) { message = tx(R.string.now_tap_the_second_point_line); return }
                val horizontal = constraintTool == ConstraintTool.HorizontalDistance
                // The point each pick measures from: the point itself, a circle's centre,
                // or a line's nearer end (any point of a line running across the measure).
                fun refOf(p: Pick): SketchPoint? = p.point ?: when (val e = p.entity) {
                    is SketchEntity.Circle -> e.center
                    is SketchEntity.Arc -> e.center
                    is SketchEntity.Line -> listOf(e.start, e.end).minByOrNull { hypot(it.x - p.u, it.y - p.v) }
                    is SketchEntity.Spline -> e.points.minByOrNull { hypot(it.x - p.u, it.y - p.v) }
                    null -> null
                }
                val a = refOf(picks[0]); val b = refOf(picks[1])
                picks.clear()
                if (a == null || b == null || a === b) return wrong()
                val t = DimTarget(if (horizontal) DimKind.Horizontal else DimKind.Vertical, null, a = a, b = b)
                if (pending.none { it.key == t.key }) pending += t
                editing = t
                message = if (horizontal) tx(R.string.type_the_horizontal_distance) else tx(R.string.type_the_vertical_distance)
                return
            }
            ConstraintTool.Horizontal, ConstraintTool.Vertical -> {
                val l = lines.firstOrNull() ?: return wrong()
                add(Constraint(if (constraintTool == ConstraintTool.Horizontal) ConstraintType.Horizontal else ConstraintType.Vertical,
                    l.start, l.end, owner = l))
            }
            ConstraintTool.Parallel, ConstraintTool.Perpendicular -> {
                if (picks.size < 2) return
                if (lines.size < 2) return wrong()
                add(Constraint(if (constraintTool == ConstraintTool.Parallel) ConstraintType.Parallel else ConstraintType.Perpendicular,
                    lines[0].start, lines[0].end, c = lines[1].start, d = lines[1].end))
            }
            ConstraintTool.Equal -> {
                if (picks.size < 2) return
                when {
                    lines.size == 2 -> add(Constraint(ConstraintType.EqualLength, lines[0].start, lines[0].end, c = lines[1].start, d = lines[1].end))
                    rounds.size == 2 -> add(Constraint(ConstraintType.EqualRadius, rounds[0].allPoints[0], circle = rounds[0], circle2 = rounds[1]))
                    else -> return wrong()
                }
            }
            ConstraintTool.Tangent -> {
                if (picks.size < 2) return
                val l = lines.firstOrNull() ?: return wrong()
                val r = rounds.firstOrNull() ?: return wrong()
                add(Constraint(ConstraintType.Tangent, l.start, l.end, circle = r, c = centerOf(r)))
            }
            ConstraintTool.Concentric -> {
                if (picks.size < 2) return
                if (rounds.size < 2) return wrong()
                val a = centerOf(rounds[0])!!; val b = centerOf(rounds[1])!!
                if (b.fixed) s.merge(b, a) else s.merge(a, b)
            }
            ConstraintTool.Coincident -> {
                if (picks.size < 2) return
                val p = pts.firstOrNull() ?: return wrong()
                val other = picks.first { it !== picks.first { pk -> pk.point === p } }
                when {
                    other.point != null -> if (p.fixed) s.merge(p, other.point) else s.merge(other.point, p)
                    other.entity is SketchEntity.Line -> add(Constraint(ConstraintType.PointOnLine, p, other.entity.start, c = other.entity.end))
                    other.entity != null -> add(Constraint(ConstraintType.PointOnCircle, p, centerOf(other.entity), circle = other.entity))
                    else -> return wrong()
                }
            }
            ConstraintTool.Midpoint -> {
                if (picks.size < 2) return
                val p = pts.firstOrNull() ?: return wrong()
                val l = lines.firstOrNull() ?: return wrong()
                add(Constraint(ConstraintType.Midpoint, p, l.start, c = l.end))
            }
            ConstraintTool.Fix -> {
                val p = pts.firstOrNull() ?: return wrong()
                add(Constraint(ConstraintType.FixX, p, value = p.x))
                add(Constraint(ConstraintType.FixY, p, value = p.y))
            }
        }
        picks.clear()
        settle(s, before, null)
    }

    /** Solves after a change; keeps it (undoable) or puts the sketch back. */
    private fun settle(s: Sketch, before: Sketch, error: String?) {
        if (error != null) {
            sketch = before
            message = error
            changed()
            return
        }
        val outcome = s.solve()
        if (!outcome.ok) {
            sketch = before
            message = if (outcome.conflict) conflictMessage(outcome, tx(R.string.that_conflicts_with_constraints_already)) else tx(R.string.the_sketch_couldn_t_be_solved_2)
        } else {
            undoStack.addLast(before)
            redoStack.clear()
            message = null
        }
        changed()
    }

    /**
     * The pen hovering (or resting) at a screen point: previews what Trim
     * would cut away there.
     */
    fun hover(sx: Float, sy: Float, cam: CameraState) {
        val s = sketch
        if (s != null && tool.draws && draft == null) {
            // Show what the pen would snap to before it touches.
            val hit = snap(s, sx, sy, cam)
            if (hit != null) showSnap(hit) else snapHint = null
        }
        if (s == null || tool != SketchTool.Trim) { if (trimPreview != null) trimPreview = null; return }
        val hit = pickAt(s, sx, sy, cam, wantPoints = false)
        trimPreview = hit?.entity?.let { s.trimPiece(it, hit.u, hit.v, cam.mmPerPixelAt(s.toWorld(hit.u, hit.v)) * 20) }
    }

    fun endHover() { trimPreview = null; if (draft == null) { snapHint = null; guideMarks = emptyList() } }

    /**
     * Runs a change on a copy of the sketch and keeps the pieces it adds, to
     * show before the change is made. [op] gets the copy and maps from the
     * real sketch's pieces and points to the copy's.
     */
    private fun previewWith(op: (Sketch, (SketchEntity) -> SketchEntity, (SketchPoint) -> SketchPoint) -> String?) {
        val s = sketch ?: run { opPreview = null; return }
        // A preview must never take the app down: anything odd just shows nothing.
        opPreview = try {
            val copy = s.copy()
            val before = copy.entities.size
            val ok = op(copy, { e -> copy.entities[s.entities.indexOf(e)] }, { p -> copy.points[s.points.indexOf(p)] }) == null
            if (ok) copy to copy.entities.drop(before) else null
        } catch (t: Throwable) { null }
    }

    /** Shows the offset copy for [distance] without changing the sketch. */
    fun previewOffset(distance: Double?) {
        val e = offsetTarget
        if (e == null || distance == null) { opPreview = null; return }
        previewWith { c, me, _ -> c.offset(me(e), distance, offsetKeepCorners) }
    }

    fun previewFillet(radius: Double?) {
        val p = filletTarget
        if (p == null || radius == null) { opPreview = null; return }
        previewWith { c, _, mp -> c.roundCorner(mp(p), radius) }
    }

    fun applyFillet(radius: Double) {
        val s = sketch ?: return
        val p = filletTarget ?: return
        val before = s.copy()
        val error = s.roundCorner(p, radius)
        settle(s, before, error)
        if (error == null) { filletTarget = null; opPreview = null }
    }

    fun previewPattern(round: Boolean, alongV: Boolean, count: Int?, spacing: Double?) {
        val items = selection.toList()
        if (items.isEmpty() || count == null || spacing == null) { opPreview = null; return }
        previewWith { c, me, _ -> c.pattern(items.map(me), round, alongV, count, spacing) }
    }

    fun applyPattern(round: Boolean, alongV: Boolean, count: Int, spacing: Double) {
        val s = sketch ?: return
        val before = s.copy()
        val error = s.pattern(selection.toList(), round, alongV, count, spacing)
        settle(s, before, error)
        if (error == null) { patternOpen = false; opPreview = null; selection.clear() }
    }

    /** Turns the selected pieces into construction geometry, or back. */
    fun toggleConstruction() {
        val s = sketch ?: return
        if (selection.isEmpty()) return
        val before = s.copy()
        val on = !selection.all { it.construction }
        selection.forEach { it.construction = on }
        settle(s, before, null)
        message = if (on) tx(R.string.construction_helper_lines_that_don_t) else tx(R.string.back_to_normal_geometry)
    }

    /** Adds geometry projected from the model. */
    fun addProjected(items: DoubleArray) {
        val s = sketch ?: return
        val before = s.copy()
        // Going back into a sketch that later steps are built from: projected
        // edges come in as helper lines, so those steps keep their shapes.
        val helpers = editOf != null
        val n = try { s.addProjected(items, construction = helpers) } catch (t: Throwable) { sketch = before; message = tx(R.string.that_couldn_t_be_projected); return }
        if (n == 0) { message = if (items.isEmpty()) tx(R.string.nothing_to_project_there) else tx(R.string.that_s_already_in_the_sketch); return }
        settle(s, before, null)
        if (sketch === s) message = if (helpers)
            tx(R.string.projected_as_helper_lines_to_snap)
        else tx(R.string.projected_onto_the_sketch_fixed_to)
    }

    /** A tap while the mirror line is awaited. True when it was used. */
    private fun mirrorTap(s: Sketch, e: SketchEntity?): Boolean {
        if (!mirrorPending) return false
        val line = e as? SketchEntity.Line ?: run { message = tx(R.string.tap_a_line_to_mirror_across); return true }
        val before = s.copy()
        val error = s.mirror(selection.toList(), line)
        mirrorPending = false
        settle(s, before, error)
        if (error == null) selection.clear()
        return true
    }

    /** Adds a tapped piece to the selection, or drops it if already in; nothing tapped clears it. */
    private var lastTap: Pair<SketchEntity, Long>? = null

    /**
     * A tap on a piece: selects it; a second tap on the same piece straight
     * after (double-tap) shows its dimensions to type.
     */
    private fun tapEntity(e: SketchEntity?) {
        val now = android.os.SystemClock.uptimeMillis()
        val last = lastTap
        if (e != null && last != null && last.first === e && now - last.second < 400) {
            lastTap = null
            if (e !in selection) selection += e
            showDimensions(e)
            message = tx(R.string.type_the_size_or_drag_the)
            changed()
            return
        }
        lastTap = e?.let { it to now }
        toggleSelect(e)
    }

    fun toggleSelect(e: SketchEntity?) {
        when {
            e == null -> selection.clear()
            e in selection -> selection.remove(e)
            else -> selection += e
        }
        changed()
    }

    fun selectAll() {
        val s = sketch ?: return
        selection.clear(); selection += s.entities
        changed()
    }

    /** Grows the selection to the whole connected shapes of what's selected. */
    fun selectShapes() {
        val s = sketch ?: return
        val all = LinkedHashSet<SketchEntity>()
        for (e in selection) all += s.chainEntities(e)
        selection.clear(); selection += all
        changed()
    }

    /**
     * Box selection: dragged left to right, pieces fully inside are taken;
     * right to left, anything the box touches.
     */
    private fun boxSelect(s: Sketch, box: FloatArray, cam: CameraState) {
        val x0 = minOf(box[0], box[2]); val x1 = maxOf(box[0], box[2])
        val y0 = minOf(box[1], box[3]); val y1 = maxOf(box[1], box[3])
        val window = box[2] >= box[0]
        fun inside(p: DoubleArray): Boolean {
            val q = cam.project(s.toWorld(p[0], p[1])) ?: return false
            return q[0] in x0..x1 && q[1] in y0..y1
        }
        val hits = s.entities.filter { e ->
            val samples = when (e) {
                is SketchEntity.Line -> (0..8).map { pointOf(e, it / 8.0) }
                is SketchEntity.Circle -> (0 until 24).map { pointOf(e, it * 2 * Math.PI / 24) }
                is SketchEntity.Arc -> (0..12).map { e.pointAt(it / 12.0) }
                is SketchEntity.Spline -> e.sample(4)
            }
            if (window) samples.all(::inside) else samples.any(::inside)
        }
        for (e in hits) if (e !in selection) selection += e
        if (hits.isEmpty()) message = if (window) tx(R.string.nothing_fully_inside_the_box_drag) else tx(R.string.the_box_didn_t_touch_anything)
        changed()
    }

    /** Shows the dimension boxes of an entity, ready to type into. */
    fun showDimensions(e: SketchEntity) {
        pending.removeAll { it.entity === e }
        when (e) {
            is SketchEntity.Line -> { pending += DimTarget(DimKind.Length, e); pending += DimTarget(DimKind.Angle, e) }
            is SketchEntity.Circle -> pending += DimTarget(DimKind.Diameter, e)
            is SketchEntity.Arc -> pending += DimTarget(DimKind.Radius, e)
            is SketchEntity.Spline -> { message = tx(R.string.a_spline_is_shaped_by_its); return }
        }
        message = tx(R.string.tap_the_box_to_type_the)
        changed()
    }

    /**
     * A constraint for the selected piece. One-piece ones (horizontal,
     * vertical) apply at once; the rest wait for the second piece to be tapped.
     */
    fun constrainSelected(c: ConstraintTool) {
        val s = sketch ?: return
        // Several pieces: horizontal/vertical go on every line, equal ties them all to the first.
        if (selection.size > 1) {
            val before = s.copy()
            val lines = selection.filterIsInstance<SketchEntity.Line>()
            val rounds = selection.filter { it is SketchEntity.Circle || it is SketchEntity.Arc }
            when (c) {
                ConstraintTool.Horizontal, ConstraintTool.Vertical -> lines.forEach { l ->
                    s.constraints += Constraint(if (c == ConstraintTool.Horizontal) ConstraintType.Horizontal else ConstraintType.Vertical,
                        l.start, l.end, owner = l)
                }
                ConstraintTool.Equal -> {
                    lines.drop(1).forEach { l ->
                        s.constraints += Constraint(ConstraintType.EqualLength, lines[0].start, lines[0].end, c = l.start, d = l.end)
                    }
                    rounds.drop(1).forEach { o ->
                        s.constraints += Constraint(ConstraintType.EqualRadius, rounds[0].allPoints[0], circle = rounds[0], circle2 = o)
                    }
                }
                else -> { message = tx(R.string.select_one_piece_for_then_tap, (c.label)); return }
            }
            selection.clear()
            settle(s, before, null)
            return
        }
        val e = selected ?: return
        tool = SketchTool.Constraint
        constraintTool = c
        picks.clear()
        picks += Pick(null, e, 0.0, 0.0)
        selected = null
        tryConstraint(s)
        if (picks.isNotEmpty()) message = tx(R.string.now_tap_the_second_piece)
        changed()
    }

    /** Deletes the selected entity (and constraints that only it used). */
    fun deleteSelected() {
        val s = sketch ?: return
        val gone = selection.toList()
        if (gone.isEmpty()) return
        val before = s.copy()
        s.remove(gone)
        pending.removeAll { it.entity in gone }
        selection.clear()
        settle(s, before, null)
    }

    /** Removes every constraint and dimension on the selected entity. */
    /**
     * Horizontal or vertical distance between the two selected pieces: from
     * circle/arc centres, or the line ends nearest each other.
     */
    /** Angle between two lines, ready to type. */
    fun dimensionAngleBetween(l1: SketchEntity.Line, l2: SketchEntity.Line) {
        val t = DimTarget(DimKind.LineAngle, l1, other = l2)
        if (pending.none { it.key == t.key }) pending += t
        selected = null
        selection.clear()
        editing = t
        message = tx(R.string.type_the_angle_between_the_lines)
        changed()
    }

    fun distanceBetweenSelected(horizontal: Boolean) {
        if (selection.size != 2) { message = tx(R.string.select_two_pieces_first); return }
        fun refs(e: SketchEntity): List<SketchPoint> = when (e) {
            is SketchEntity.Line -> listOf(e.start, e.end)
            is SketchEntity.Circle -> listOf(e.center)
            is SketchEntity.Arc -> listOf(e.center)
            is SketchEntity.Spline -> e.points
        }
        val (e1, e2) = selection.toList()
        val pair = refs(e1).flatMap { p -> refs(e2).map { q -> p to q } }
            .filter { it.first !== it.second }
            .minByOrNull { (p, q) -> hypot(p.x - q.x, p.y - q.y) } ?: run { message = tx(R.string.those_two_share_a_point_pick); return }
        val t = DimTarget(if (horizontal) DimKind.Horizontal else DimKind.Vertical, null, a = pair.first, b = pair.second)
        if (pending.none { it.key == t.key }) pending += t
        selected = null
        selection.clear()
        editing = t
        message = if (horizontal) tx(R.string.type_the_horizontal_distance) else tx(R.string.type_the_vertical_distance)
        changed()
    }

    fun clearSelectedConstraints() {
        val s = sketch ?: return
        val chosen = selection.toList()
        if (chosen.isEmpty()) return
        val before = s.copy()
        val mine = chosen.flatMap { it.allPoints }.toSet()
        s.constraints.removeAll { c -> !c.internal && (c.owner in chosen || c.circle in chosen || c.circle2 in chosen ||
            (c.points.isNotEmpty() && c.points.all { it in mine }) || (c.isPairDistance && (c.a in mine || c.b in mine))) }
        settle(s, before, null)
        message = tx(R.string.constraints_removed_from_the_selection)
    }

    /** Offsets the shape of [offsetTarget] by [distance] mm. */
    fun applyOffset(distance: Double): Boolean {
        val s = sketch ?: return false
        val e = offsetTarget ?: return false
        val before = s.copy()
        val error = try { s.offset(e, distance, offsetKeepCorners) } catch (t: Throwable) { tx(R.string.that_offset_didn_t_work_out) }
        settle(s, before, error)
        if (sketch === s) offsetTarget = null
        opPreview = null
        return error == null
    }

    fun cancelPicks() {
        picks.clear(); offsetTarget = null; filletTarget = null; mirrorPending = false; patternOpen = false; opPreview = null
        changed()
    }

    // ---- Snapping ----

    private class Hit(val x: Double, val y: Double, val point: SketchPoint?, val mid: SnapTie? = null, val kind: Int = -1,
                      val fromU: Double = Double.NaN, val fromV: Double = Double.NaN)

    private fun showSnap(hit: Hit) {
        snapHint = when {
            hit.point != null -> SnapHint(hit.x, hit.y, 0)
            hit.kind > 0 -> SnapHint(hit.x, hit.y, hit.kind, hit.fromU, hit.fromV)
            else -> null
        }
    }

    /**
     * Snaps that depend on more than one piece or on the line being drawn:
     * crossings, tangent and perpendicular (while drawing a line), and a
     * line's extension past its ends. [near] keeps it to pieces close to the pen.
     */
    private fun extraSnaps(s: Sketch, sx: Float, sy: Float, cam: CameraState, uv: DoubleArray, near: Double): Hit? {
        fun screenDist(u: Double, v: Double): Float =
            cam.project(s.toWorld(u, v))?.let { hypot(it[0] - sx, it[1] - sy) } ?: Float.MAX_VALUE
        val close = s.entities.filter { distanceTo(it, uv[0], uv[1]) < near }.take(30)
        var best: Hit? = null
        var bestDist = 16f
        fun offer(h: Hit) { val d = screenDist(h.x, h.y); if (d < bestDist) { bestDist = d; best = h } }

        // Crossings of two pieces.
        for (i in close.indices) for (j in i + 1 until close.size) {
            for (p in intersections(close[i], close[j])) offer(Hit(p[0], p[1], null, OnTie(listOf(close[i], close[j])), 4))
        }
        // Drawing a line: tangent to a circle/arc, or square onto another line.
        val d = draft
        if (d != null && d.tool == SketchTool.Line) {
            val fx = d.startX; val fy = d.startY
            for (e in close) when (e) {
                is SketchEntity.Circle, is SketchEntity.Arc -> {
                    val c = centerOf(e)!!; val r = radiusOf(e)
                    val dx = fx - c.x; val dy = fy - c.y; val dist = hypot(dx, dy)
                    if (dist <= r + 1e-9) continue
                    val base = kotlin.math.atan2(dy, dx); val spread = kotlin.math.acos(r / dist)
                    for (a in listOf(base + spread, base - spread)) {
                        val tx = c.x + r * kotlin.math.cos(a); val ty = c.y + r * kotlin.math.sin(a)
                        if (e is SketchEntity.Arc && paramOf(e, tx, ty) == null) continue
                        offer(Hit(tx, ty, null, TangentTie(e), 5))
                    }
                }
                is SketchEntity.Line -> {
                    val t = paramOf(e, fx, fy) ?: continue
                    if (t < 0 || t > 1) continue
                    val foot = pointOf(e, t)
                    if (hypot(foot[0] - fx, foot[1] - fy) < 1e-6) continue
                    offer(Hit(foot[0], foot[1], null, PerpendicularTie(e), 6))
                }
                else -> {}
            }
        }
        if (best != null) return best
        // Along a line's extension, past its end (a gentler 10 px pull).
        var extDist = 10f
        for (e in close.filterIsInstance<SketchEntity.Line>()) {
            val t = paramOf(e, uv[0], uv[1]) ?: continue
            if (t in 0.0..1.0 || t < -3 || t > 4) continue
            val p = pointOf(e, t)
            val dd = screenDist(p[0], p[1])
            if (dd < extDist) {
                extDist = dd
                val end = if (t > 1) e.end else e.start
                best = Hit(p[0], p[1], null, OnTie(listOf(e)), 7, end.x, end.y)
            }
        }
        return best
    }

    /** A middle or centre the pen can snap to. */
    private class Guide(val u: Double, val v: Double, val kind: Int, val tie: MidTie?, val near: (Double, Double) -> Double)

    // Shape centres change only when the sketch does, so they're kept between pen moves.
    private var centreCache: Pair<Int, List<Guide>>? = null

    /** Middles of lines and arcs, and centres of closed shapes (circles already have a centre point). */
    private fun guides(s: Sketch): List<Guide> {
        val out = ArrayList<Guide>()
        for (e in s.entities) when (e) {
            is SketchEntity.Line -> out += Guide((e.start.x + e.end.x) / 2, (e.start.y + e.end.y) / 2, 1, MidTie(e.start, e.end)) { x, y -> distanceTo(e, x, y) }
            is SketchEntity.Arc -> e.pointAt(0.5).let { m -> out += Guide(m[0], m[1], 2, null) { x, y -> distanceTo(e, x, y) } }
            else -> {}
        }
        val key = version * 31 + s.entities.size
        val centres = centreCache?.takeIf { it.first == key }?.second ?: run {
            val list = ArrayList<Guide>()
            for (outline in s.closedOutlines()) {
                if (outline.size >= 40) continue // a circle: its centre is a point already
                var area = 0.0; var cx = 0.0; var cy = 0.0
                for (i in outline.indices) {
                    val p = outline[i]; val q = outline[(i + 1) % outline.size]
                    val cross = p[0] * q[1] - q[0] * p[1]
                    area += cross; cx += (p[0] + q[0]) * cross; cy += (p[1] + q[1]) * cross
                }
                if (abs(area) < 1e-9) continue
                cx /= 3 * area; cy /= 3 * area
                // A four-cornered shape (rectangle and the like): tie the centre to a diagonal.
                val tie = if (outline.size == 4) {
                    val a = s.points.firstOrNull { hypot(it.x - outline[0][0], it.y - outline[0][1]) < 1e-9 }
                    val b = s.points.firstOrNull { hypot(it.x - outline[2][0], it.y - outline[2][1]) < 1e-9 }
                    if (a != null && b != null && hypot((a.x + b.x) / 2 - cx, (a.y + b.y) / 2 - cy) < 1e-6) MidTie(a, b) else null
                } else null
                val x0 = cx; val y0 = cy
                list += Guide(cx, cy, 3, tie) { x, y -> hypot(x - x0, y - y0) }
            }
            centreCache = key to list
            list
        }
        return out + centres
    }

    /**
     * Where the pen is on the sketch plane: an existing point within 18 px
     * (joins to it), then a middle or centre within 16 px, otherwise the
     * plane position rounded to a grid step that suits the zoom (about every 8 px).
     */
    private fun snap(s: Sketch, sx: Float, sy: Float, cam: CameraState): Hit? {
        var best: SketchPoint? = null
        var bestDist = 18f
        for (p in s.points) {
            val scr = cam.project(s.toWorld(p.x, p.y)) ?: continue
            val dist = hypot(scr[0] - sx, scr[1] - sy)
            if (dist < bestDist) { bestDist = dist; best = p }
        }
        val uv = planePoint(s, sx, sy, cam)

        // Middles and centres: shown faintly when the pen is near their shape,
        // and a gentler pull (16 px) than points so they help without grabbing.
        val all = guides(s)
        var bestGuide: Guide? = null
        var guideDist = 16f
        val marks = ArrayList<SnapHint>()
        val reach = uv?.let { cam.mmPerPixelAt(s.toWorld(it[0], it[1])) * 60 }
        for (g in all) {
            val scr = cam.project(s.toWorld(g.u, g.v)) ?: continue
            val dist = hypot(scr[0] - sx, scr[1] - sy)
            if (dist < guideDist) { guideDist = dist; bestGuide = g }
            if (uv != null && reach != null && marks.size < 24 && g.near(uv[0], uv[1]) < reach) marks += SnapHint(g.u, g.v, g.kind)
        }
        guideMarks = marks

        best?.let { return Hit(it.x, it.y, it) }
        if (uv != null && reach != null) {
            // A crossing beats a middle when both are close; then tangent, perpendicular, extension.
            val extra = extraSnaps(s, sx, sy, cam, uv, reach)
            if (extra != null && (bestGuide == null || extra.kind == 4)) return extra
        }
        bestGuide?.let { g -> return Hit(g.u, g.v, null, g.tie, g.kind) }

        if (uv == null) return null
        if (!app.styluscad.model.Design.gridSnap) return Hit(uv[0], uv[1], null)
        // A fixed grid, or one that suits the zoom (about every 8 px) in the current unit.
        val unit = app.styluscad.model.Design.unit.mm
        val step = app.styluscad.model.Design.gridStep.takeIf { it > 0 }
            ?: (niceStep(cam.mmPerPixelAt(s.toWorld(uv[0], uv[1])) * 8 / unit) * unit)
        return Hit(roundTo(uv[0], step), roundTo(uv[1], step), null)
    }

    /** Where a screen point's ray meets the sketch plane, in sketch (u, v); null if it doesn't. */
    fun planePoint(s: Sketch, sx: Float, sy: Float, cam: CameraState): DoubleArray? {
        val (worldOrigin, worldDir) = cam.ray(sx, sy)
        val origin = unapplyPlacement(s.placement, worldOrigin)
        val dir = unrotate(s.placement, worldDir)
        val n = s.normal
        val f = s.frame
        val denom = dir[0] * n[0] + dir[1] * n[1] + dir[2] * n[2]
        if (abs(denom) < 1e-6) return null // looking along the plane
        val t = ((f[0] - origin[0]) * n[0] + (f[1] - origin[1]) * n[1] + (f[2] - origin[2]) * n[2]) / denom
        if (t <= 0) return null
        val local = doubleArrayOf(origin[0] + dir[0] * t, origin[1] + dir[1] * t, origin[2] + dir[2] * t)
        return s.fromLocal(local)
    }

    /** The stroke's corner points (Douglas–Peucker): drops points within [tolerance] of the line between kept ones. */
    /** Adds a DXF drawing (text) to the open sketch, in mm. */
    fun importDxf(text: String) {
        val s = sketch ?: return
        val before = s.copy()
        val r = Dxf.import(s, text)
        if (r.added == 0) { settle(s, before, tx(R.string.dxf_nothing)); return }
        settle(s, before, null)
        if (sketch !== s) return
        val skipped = r.skipped.entries.joinToString(", ") { (k, n) -> "$n $k" }
        message = (if (r.unitNote != null) tx(R.string.dxf_imported_units, r.added, r.unitNote) else tx(R.string.dxf_imported, r.added)) +
            (if (skipped.isNotEmpty()) tx(R.string.dxf_skipped, skipped) else "")
    }

    /** "That conflicts with: Horizontal, Length 20 mm. Remove or change one of them." */
    private fun conflictMessage(outcome: SolveOutcome, plain: String): String {
        val names = outcome.conflicts.take(4).map { c ->
            when {
                c.type == ConstraintType.Angle || c.type == ConstraintType.LineAngle -> "${shown(c.type.label)} ${formatNumber(c.value)}°"
                c.isDimension -> "${shown(c.type.label)} ${app.styluscad.model.Values.lengthLabel(kotlin.math.abs(if (c.type == ConstraintType.Radius) c.value else c.value))}"
                else -> shown(c.type.label)
            }
        }.distinct()
        return if (names.isEmpty()) plain else tx(R.string.conflicts_with_list, names.joinToString(", "))
    }

    private fun formatNumber(v: Double): String = if (v == Math.rint(v)) v.toLong().toString() else "%.2f".format(v).trimEnd('0').trimEnd('.')

    private fun simplifyStroke(pts: List<DoubleArray>, tolerance: Double): List<DoubleArray> {
        if (pts.size < 3) return pts
        val keep = BooleanArray(pts.size); keep[0] = true; keep[pts.size - 1] = true
        fun run(a: Int, b: Int) {
            var far = -1; var farD = tolerance
            for (i in a + 1 until b) {
                val d = chordDistance(pts[a][0], pts[a][1], pts[b][0], pts[b][1], pts[i][0], pts[i][1])
                if (d > farD) { farD = d; far = i }
            }
            if (far >= 0) { keep[far] = true; run(a, far); run(far, b) }
        }
        run(0, pts.size - 1)
        return pts.filterIndexed { i, _ -> keep[i] }
    }

    private fun chordDistance(ax: Double, ay: Double, bx: Double, by: Double, px: Double, py: Double): Double {
        val len = hypot(bx - ax, by - ay)
        if (len < 1e-9) return hypot(px - ax, py - ay)
        return abs((bx - ax) * (ay - py) - (ax - px) * (by - ay)) / len
    }

    private fun niceStep(raw: Double): Double {
        val magnitude = 10.0.pow(floor(log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).map { it * magnitude }.first { it >= raw }
    }

    private fun roundTo(v: Double, step: Double) = (v / step).roundToLong() * step

    private fun changed() { version++ }
}
