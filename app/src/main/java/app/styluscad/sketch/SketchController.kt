package app.styluscad.sketch

import android.view.MotionEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.styluscad.viewport.CameraState
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToLong

enum class SketchTool(val label: String) { Line("Line"), Rectangle("Rectangle"), Circle("Circle") }

/** What a dimension box measures. */
enum class DimKind { Length, Angle, Diameter }

/**
 * A dimension box: either an existing dimension constraint, or a pending
 * one showing the measured value of a shape just drawn, ready to be typed.
 */
data class DimTarget(val kind: DimKind, val entity: SketchEntity, val role: String = "") {
    val key get() = "${System.identityHashCode(entity)}-$kind-$role"
}

/** Shape being drawn right now (pen down), in sketch coordinates. */
data class Draft(
    val tool: SketchTool,
    val startX: Double, val startY: Double,
    val endX: Double, val endY: Double,
    val horizontal: Boolean = false,
    val vertical: Boolean = false,
    val snapStart: SketchPoint? = null,
    val snapEnd: SketchPoint? = null,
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

    private val undoStack = ArrayDeque<Sketch>()
    private val redoStack = ArrayDeque<Sketch>()

    val active get() = sketch != null
    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    /** Starts a sketch on a plane of a component placed at [placement]. */
    fun start(plane: SketchPlane, placement: DoubleArray = app.styluscad.NativeCore.IDENTITY) {
        sketch = Sketch(plane).also { it.placement = placement; it.solve() }
        tool = SketchTool.Line
        undoStack.clear(); redoStack.clear(); pending.clear()
        message = null
        changed()
    }

    /** Ends sketch mode. Returns the sketch if it has anything in it. */
    fun finish(): Sketch? {
        val s = sketch ?: return null
        sketch = null
        draft = null
        editing = null
        pending.clear()
        if (s.entities.isNotEmpty()) finished += s
        changed()
        return s.takeIf { it.entities.isNotEmpty() }
    }

    fun clearAll() {
        sketch = null; draft = null; editing = null
        pending.clear(); finished.clear(); hidden.clear(); undoStack.clear(); redoStack.clear()
        changed()
    }

    fun undo() {
        val current = sketch ?: return
        val previous = undoStack.removeLastOrNull() ?: return
        redoStack.addLast(current.copy())
        sketch = previous
        pending.clear(); editing = null
        changed()
    }

    fun redo() {
        val current = sketch ?: return
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.addLast(current.copy())
        sketch = next
        pending.clear(); editing = null
        changed()
    }

    // ---- Drawing ----

    fun onDraw(action: Int, sx: Float, sy: Float, cam: CameraState) {
        val s = sketch ?: return
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                editing = null
                val hit = snap(s, sx, sy, cam) ?: return
                draft = Draft(tool, hit.x, hit.y, hit.x, hit.y, snapStart = hit.point)
            }
            MotionEvent.ACTION_MOVE -> {
                val d = draft ?: return
                val hit = snap(s, sx, sy, cam) ?: return
                draft = withAutoConstraints(d.copy(endX = hit.x, endY = hit.y, snapEnd = hit.point), cam)
            }
            MotionEvent.ACTION_UP -> {
                val d = draft ?: return
                draft = null
                commit(s, d, cam)
            }
            MotionEvent.ACTION_CANCEL -> draft = null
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
        if (size < minSize) return // a tap, not a shape

        val before = s.copy()
        fun pointAt(snapped: SketchPoint?, x: Double, y: Double) = snapped ?: s.addPoint(x, y)
        val newPending = ArrayList<DimTarget>()

        when (d.tool) {
            SketchTool.Line -> {
                val a = pointAt(d.snapStart, d.startX, d.startY)
                val b = pointAt(d.snapEnd, d.endX, d.endY)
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
                val c0 = pointAt(d.snapStart, d.startX, d.startY)
                val c2 = pointAt(d.snapEnd, d.endX, d.endY)
                val c1 = s.addPoint(d.endX, d.startY)
                val c3 = s.addPoint(d.startX, d.endY)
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
            SketchTool.Circle -> {
                val center = pointAt(d.snapStart, d.startX, d.startY)
                val circle = SketchEntity.Circle(center, size)
                s.entities += circle
                newPending += DimTarget(DimKind.Diameter, circle)
            }
        }

        val outcome = s.solve()
        if (!outcome.ok) {
            sketch = before
            message = "That shape couldn't be solved with the existing constraints."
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
    fun measured(t: DimTarget): Double = when (val e = t.entity) {
        is SketchEntity.Line -> if (t.kind == DimKind.Angle) e.angleDeg else e.length
        is SketchEntity.Circle -> e.radius * 2
    }

    /** All boxes to show: dimensions already set, then pending ones. */
    fun dimensionTargets(): List<DimTarget> {
        val s = sketch ?: return emptyList()
        val set = s.constraints.filter { it.isDimension && it.owner != null }.map { c ->
            val kind = when (c.type) {
                ConstraintType.Angle -> DimKind.Angle
                ConstraintType.Radius -> DimKind.Diameter
                else -> DimKind.Length
            }
            DimTarget(kind, c.owner!!)
        }
        val setKeys = set.map { it.entity to it.kind }.toSet()
        return set + pending.filter { (it.entity to it.kind) !in setKeys }
    }

    fun isSet(t: DimTarget): Boolean = findDimension(t) != null

    private fun findDimension(t: DimTarget): Constraint? {
        val s = sketch ?: return null
        val type = when (t.kind) {
            DimKind.Length -> ConstraintType.Distance
            DimKind.Angle -> ConstraintType.Angle
            DimKind.Diameter -> ConstraintType.Radius
        }
        return s.constraints.firstOrNull { it.owner === t.entity && it.type == type }
    }

    /** Applies a typed value. Returns false (and explains) when it can't. */
    fun setDimension(t: DimTarget, value: Double): Boolean {
        val s = sketch ?: return false
        if (t.kind != DimKind.Angle && value <= 0) {
            message = if (t.kind == DimKind.Diameter) "A diameter has to be above zero."
            else "A length has to be above zero. To go the other way, type a negative angle instead."
            return false
        }
        val before = s.copy()
        val existing = findDimension(t)
        if (existing != null) {
            existing.value = if (t.kind == DimKind.Diameter) value / 2 else value
        } else {
            s.constraints += when (val e = t.entity) {
                is SketchEntity.Line -> if (t.kind == DimKind.Angle) {
                    Constraint(ConstraintType.Angle, e.start, e.end, value = value, owner = e)
                } else {
                    Constraint(ConstraintType.Distance, e.start, e.end, value = value, owner = e)
                }
                is SketchEntity.Circle -> Constraint(ConstraintType.Radius, e.center, circle = e, value = value / 2, owner = e)
            }
        }
        val outcome = s.solve()
        if (!outcome.ok) {
            sketch = before
            message = if (outcome.conflict) "That value conflicts with other constraints in the sketch."
            else "The sketch couldn't be solved with that value."
            changed()
            return false
        }
        undoStack.addLast(before)
        redoStack.clear()
        pending.removeAll { it.entity === t.entity && it.kind == t.kind }
        message = null
        changed()
        return true
    }

    // ---- Snapping ----

    private class Hit(val x: Double, val y: Double, val point: SketchPoint?)

    /**
     * Where the pen is on the sketch plane: an existing point within 18 px
     * (joins to it), otherwise the plane position rounded to a grid step
     * that suits the zoom (about every 8 px).
     */
    private fun snap(s: Sketch, sx: Float, sy: Float, cam: CameraState): Hit? {
        var best: SketchPoint? = null
        var bestDist = 18f
        for (p in s.points) {
            val scr = cam.project(s.toWorld(p.x, p.y)) ?: continue
            val dist = hypot(scr[0] - sx, scr[1] - sy)
            if (dist < bestDist) { bestDist = dist; best = p }
        }
        best?.let { return Hit(it.x, it.y, it) }

        // The pen's ray, in the component's own coordinates.
        val (worldOrigin, worldDir) = cam.ray(sx, sy)
        val origin = unapplyPlacement(s.placement, worldOrigin)
        val dir = unrotate(s.placement, worldDir)
        val k = s.plane.normalAxis
        if (abs(dir[k]) < 1e-6) return null // looking along the plane
        val t = -origin[k] / dir[k]
        if (t <= 0) return null
        val local = doubleArrayOf(origin[0] + dir[0] * t, origin[1] + dir[1] * t, origin[2] + dir[2] * t)
        val uv = s.plane.fromWorld(local)
        val step = niceStep(cam.mmPerPixelAt(applyPlacement(s.placement, local)) * 8)
        return Hit(roundTo(uv[0], step), roundTo(uv[1], step), null)
    }

    private fun niceStep(raw: Double): Double {
        val magnitude = 10.0.pow(floor(log10(raw)))
        return listOf(1.0, 2.0, 5.0, 10.0).map { it * magnitude }.first { it >= raw }
    }

    private fun roundTo(v: Double, step: Double) = (v / step).roundToLong() * step

    private fun changed() { version++ }
}
