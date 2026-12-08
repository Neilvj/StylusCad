package app.styluscad.sketch

import app.styluscad.NativeCore
import app.styluscad.viewport.StandardView
import kotlin.math.atan2
import kotlin.math.hypot

/**
 * Sketch planes, named as in Fusion's Origin folder (Z up).
 * Sketch coordinates (u, v) map to world mm as shown.
 */
enum class SketchPlane(val label: String, val view: StandardView) {
    XY("XY (ground)", StandardView.Top),     // u = X, v = Y
    XZ("XZ (front)", StandardView.Front),    // u = X, v = Z
    YZ("YZ (right side)", StandardView.Right); // u = Y, v = Z

    fun toWorld(u: Double, v: Double): DoubleArray = when (this) {
        XY -> doubleArrayOf(u, v, 0.0)
        XZ -> doubleArrayOf(u, 0.0, v)
        YZ -> doubleArrayOf(0.0, u, v)
    }

    /** Index of the world axis this plane is flat in (its normal). */
    val normalAxis: Int get() = when (this) { XY -> 2; XZ -> 1; YZ -> 0 }

    fun fromWorld(p: DoubleArray): DoubleArray = when (this) {
        XY -> doubleArrayOf(p[0], p[1])
        XZ -> doubleArrayOf(p[0], p[2])
        YZ -> doubleArrayOf(p[1], p[2])
    }
}

class SketchPoint(var x: Double, var y: Double, val fixed: Boolean = false)

sealed class SketchEntity {
    class Line(val start: SketchPoint, val end: SketchPoint) : SketchEntity() {
        val length get() = hypot(end.x - start.x, end.y - start.y)
        /** Angle against +u, degrees, -180..180. */
        val angleDeg get() = Math.toDegrees(atan2(end.y - start.y, end.x - start.x))
    }

    class Circle(val center: SketchPoint, var radius: Double) : SketchEntity()
}

/** Solver constraint types; must match scad::SketchConstraint in core.h. */
enum class ConstraintType(val code: Int) {
    Coincident(1), Horizontal(2), Vertical(3), Distance(4), Angle(5), Radius(6), FixX(7), FixY(8)
}

/**
 * One rule for the solver. Dimensions (distance, angle, radius) carry the
 * value the user typed: mm, or degrees for angles.
 */
class Constraint(
    val type: ConstraintType,
    val a: SketchPoint,
    val b: SketchPoint? = null,
    val circle: SketchEntity.Circle? = null,
    var value: Double = 0.0,
    /** Which entity a dimension belongs to, for labels and editing. */
    val owner: SketchEntity? = null,
) {
    val isDimension get() = type == ConstraintType.Distance || type == ConstraintType.Angle || type == ConstraintType.Radius
}

/** Outcome of a solve: degrees of freedom left, or why it failed. */
data class SolveOutcome(val ok: Boolean, val degreesOfFreedom: Int, val conflict: Boolean)

/**
 * A 2D sketch on one plane. The origin is a fixed point; anything snapped
 * to it is anchored. Points shared between entities are coincident by
 * construction, so no extra constraint is needed for joined lines.
 */
class Sketch(val plane: SketchPlane) {
    /**
     * Where the sketch's component sits: component -> world, 3x4 row-major.
     * Sketch geometry is in component coordinates and moves with it.
     */
    var placement: DoubleArray = NativeCore.IDENTITY

    /** Sketch (u, v) to world mm, through the plane and the placement. */
    fun toWorld(u: Double, v: Double): DoubleArray = applyPlacement(placement, plane.toWorld(u, v))

    val origin = SketchPoint(0.0, 0.0, fixed = true)
    val points = mutableListOf(origin)
    val entities = mutableListOf<SketchEntity>()
    val constraints = mutableListOf<Constraint>()
    var degreesOfFreedom = 0
        private set

    fun addPoint(x: Double, y: Double) = SketchPoint(x, y).also { points += it }

    /** Runs PlaneGCS. On failure nothing moves and the caller should undo. */
    fun solve(): SolveOutcome {
        val index = HashMap<SketchPoint, Int>()
        val params = ArrayList<Double>()
        for (p in points) {
            index[p] = params.size
            params += p.x; params += p.y
        }
        val circles = entities.filterIsInstance<SketchEntity.Circle>()
        val radiusIndex = HashMap<SketchEntity.Circle, Int>()
        for (c in circles) {
            radiusIndex[c] = params.size
            params += c.radius
        }

        val all = ArrayList<Constraint>()
        // Fixed points (the origin) are pinned where they are.
        for (p in points.filter { it.fixed }) {
            all += Constraint(ConstraintType.FixX, p, value = p.x)
            all += Constraint(ConstraintType.FixY, p, value = p.y)
        }
        all += constraints

        val codes = IntArray(all.size * 5)
        val values = DoubleArray(all.size)
        all.forEachIndexed { k, c ->
            codes[5 * k] = c.type.code
            codes[5 * k + 1] = index.getValue(c.a)
            codes[5 * k + 2] = when {
                c.circle != null -> radiusIndex.getValue(c.circle)
                c.b != null -> index.getValue(c.b)
                else -> 0
            }
            values[k] = when (c.type) {
                ConstraintType.Angle -> Math.toRadians(c.value)
                else -> c.value
            }
        }

        val out = NativeCore.solveSketch(params.toDoubleArray(), codes, values)
        val status = out[0].toInt()
        val dof = out[1].toInt()
        val nConflict = out[2].toInt()
        if (status != 0) return SolveOutcome(false, dof, status == 2 || nConflict > 0)

        val solved = 3 + nConflict
        for (p in points) {
            val i = index.getValue(p)
            p.x = out[solved + i]; p.y = out[solved + i + 1]
        }
        for (c in circles) c.radius = out[solved + radiusIndex.getValue(c)]
        degreesOfFreedom = dof
        return SolveOutcome(true, dof, false)
    }

    /** Deep copy, for undo. */
    fun copy(): Sketch {
        val s = Sketch(plane)
        s.placement = placement
        val map = HashMap<SketchPoint, SketchPoint>()
        map[origin] = s.origin
        for (p in points) if (p !== origin) map[p] = s.addPoint(p.x, p.y)
        val emap = HashMap<SketchEntity, SketchEntity>()
        for (e in entities) {
            val ne = when (e) {
                is SketchEntity.Line -> SketchEntity.Line(map.getValue(e.start), map.getValue(e.end))
                is SketchEntity.Circle -> SketchEntity.Circle(map.getValue(e.center), e.radius)
            }
            emap[e] = ne
            s.entities += ne
        }
        for (c in constraints) {
            s.constraints += Constraint(
                c.type, map.getValue(c.a), c.b?.let { map.getValue(it) },
                c.circle?.let { emap.getValue(it) as SketchEntity.Circle }, c.value,
                c.owner?.let { emap.getValue(it) },
            )
        }
        s.degreesOfFreedom = degreesOfFreedom
        return s
    }
}

/** Applies a 3x4 row-major placement to a point. */
fun applyPlacement(m: DoubleArray, p: DoubleArray) = doubleArrayOf(
    m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3],
    m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7],
    m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11],
)

/** World point to component coordinates (placements are rigid: inverse = transpose). */
fun unapplyPlacement(m: DoubleArray, p: DoubleArray): DoubleArray {
    val x = p[0] - m[3]; val y = p[1] - m[7]; val z = p[2] - m[11]
    return doubleArrayOf(m[0] * x + m[4] * y + m[8] * z, m[1] * x + m[5] * y + m[9] * z, m[2] * x + m[6] * y + m[10] * z)
}

/** Direction from world to component coordinates (rotation only). */
fun unrotate(m: DoubleArray, d: DoubleArray) = doubleArrayOf(
    m[0] * d[0] + m[4] * d[1] + m[8] * d[2],
    m[1] * d[0] + m[5] * d[1] + m[9] * d[2],
    m[2] * d[0] + m[6] * d[1] + m[10] * d[2],
)
