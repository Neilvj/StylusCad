package app.styluscad.sketch

import app.styluscad.tx
import app.styluscad.R
import app.styluscad.NativeCore
import app.styluscad.viewport.StandardView
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Sketch planes, named as in Fusion's Origin folder (Z up).
 * Sketch coordinates (u, v) map to world mm as shown.
 */
enum class SketchPlane(val label: String, val view: StandardView) {
    XY(tx(R.string.xy_ground), StandardView.Top),     // u = X, v = Y
    XZ(tx(R.string.xz_front), StandardView.Front),    // u = X, v = Z
    YZ(tx(R.string.yz_right_side), StandardView.Right); // u = Y, v = Z

    /** Origin, u axis, v axis (9 numbers), as scad::standardSketchFrame. */
    val frame: DoubleArray get() = when (this) {
        XY -> doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0)
        XZ -> doubleArrayOf(0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0)
        YZ -> doubleArrayOf(0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
    }
}

class SketchPoint(var x: Double, var y: Double, val fixed: Boolean = false)

sealed class SketchEntity {
    /** Construction (helper) geometry: drawn dashed, never part of a closed shape. */
    var construction = false

    class Line(val start: SketchPoint, val end: SketchPoint) : SketchEntity() {
        val length get() = hypot(end.x - start.x, end.y - start.y)
        /** Angle against +u, degrees, -180..180. */
        val angleDeg get() = Math.toDegrees(atan2(end.y - start.y, end.x - start.x))
    }

    class Circle(val center: SketchPoint, var radius: Double) : SketchEntity()

    /** Runs anticlockwise from [start] to [end] round [center]. */
    class Arc(val center: SketchPoint, val start: SketchPoint, val end: SketchPoint, var radius: Double) : SketchEntity() {
        val startAngle get() = atan2(start.y - center.y, start.x - center.x)
        /** Anticlockwise sweep from start to end, radians (0..2pi). */
        val sweep: Double get() {
            var s = atan2(end.y - center.y, end.x - center.x) - startAngle
            while (s <= 0) s += 2 * PI
            while (s > 2 * PI) s -= 2 * PI
            return s
        }
        fun pointAt(t: Double): DoubleArray {
            val a = startAngle + sweep * t
            return doubleArrayOf(center.x + radius * cos(a), center.y + radius * sin(a))
        }
    }

    /**
     * A smooth curve through [points] (fit points, first and last are the
     * ends). Closed when the first and last are the same point. Drawn and
     * built as joined cubic curves (Catmull-Rom), the same in the app and the solid.
     */
    class Spline(val points: List<SketchPoint>) : SketchEntity() {
        val closed get() = points.size > 2 && points.first() === points.last()

        /** One cubic piece per gap between fit points: start, control 1, control 2, end (8 numbers). */
        fun beziers(): List<DoubleArray> {
            val n = points.size
            fun at(i: Int): SketchPoint = when {
                closed -> points[((i % (n - 1)) + (n - 1)) % (n - 1)]
                i < 0 -> points[0]
                i >= n -> points[n - 1]
                else -> points[i]
            }
            return (0 until n - 1).map { i ->
                val p0 = at(i - 1); val p1 = at(i); val p2 = at(i + 1); val p3 = at(i + 2)
                doubleArrayOf(
                    p1.x, p1.y,
                    p1.x + (p2.x - p0.x) / 6, p1.y + (p2.y - p0.y) / 6,
                    p2.x - (p3.x - p1.x) / 6, p2.y - (p3.y - p1.y) / 6,
                    p2.x, p2.y,
                )
            }
        }

        /** Points along the curve, [perPiece] per cubic piece, start to end. */
        fun sample(perPiece: Int = 12): List<DoubleArray> {
            val out = ArrayList<DoubleArray>()
            for (b in beziers()) for (k in 0 until perPiece) out += bezierPoint(b, k / perPiece.toDouble())
            out += doubleArrayOf(points.last().x, points.last().y)
            return out
        }
    }

    /** End points of lines, arcs and open splines (circles and closed splines have none... except the joint). */
    val ends: List<SketchPoint> get() = when (this) {
        is Line -> listOf(start, end)
        is Arc -> listOf(start, end)
        is Circle -> emptyList()
        is Spline -> listOf(points.first(), points.last())
    }

    /** Every point the entity uses. */
    val allPoints: List<SketchPoint> get() = when (this) {
        is Line -> listOf(start, end)
        is Arc -> listOf(center, start, end)
        is Circle -> listOf(center)
        is Spline -> points.distinct()
    }
}

/** Solver constraint types; must match scad::SketchConstraint in core.h. */
enum class ConstraintType(val code: Int, val label: String) {
    Coincident(1, "Coincident"), Horizontal(2, "Horizontal"), Vertical(3, "Vertical"), Distance(4, "Distance"),
    Angle(5, "Angle"), Radius(6, "Radius"), FixX(7, "Fix"), FixY(8, "Fix"),
    PointOnCircle(9, tx(R.string.on_circle)), Parallel(10, "Parallel"), Perpendicular(11, "Perpendicular"),
    EqualLength(12, "Equal"), EqualRadius(13, "Equal"), Tangent(14, "Tangent"), PointOnLine(15, tx(R.string.on_line)),
    Midpoint(16, "Midpoint"), PointLineDistance(17, "Distance"),
    DistanceX(18, tx(R.string.horizontal_distance)), DistanceY(19, tx(R.string.vertical_distance)),
    LineAngle(20, tx(R.string.angle_between)),
}

/**
 * One rule for the solver. Dimensions (distance, angle, radius) carry the
 * value the user typed: mm, or degrees for angles. Points a..d and the
 * round entities (circle, circle2) used depend on the type, see core.h.
 */
class Constraint(
    val type: ConstraintType,
    val a: SketchPoint,
    val b: SketchPoint? = null,
    /** A circle or arc whose radius is used. */
    val circle: SketchEntity? = null,
    var value: Double = 0.0,
    /** Which entity a dimension belongs to, for labels and editing. */
    val owner: SketchEntity? = null,
    val c: SketchPoint? = null,
    val d: SketchPoint? = null,
    val circle2: SketchEntity? = null,
    /** Made by the app to hold geometry together (arc ends); not listed or deleted on its own. */
    val internal: Boolean = false,
) {
    /** Where the user dragged this dimension's box: offset in sketch mm from its usual spot. */
    var labelU = 0.0
    var labelV = 0.0
    /** The typed text when it uses parameters (kept so the value follows them); null for plain numbers. */
    var expr: String? = null
    /** The text gave a diameter; the constraint keeps the radius. */
    var exprHalf = false

    val isPairDistance get() = type == ConstraintType.DistanceX || type == ConstraintType.DistanceY
    val isDimension get() = type == ConstraintType.Distance || type == ConstraintType.Angle || type == ConstraintType.Radius ||
        type == ConstraintType.LineAngle || type == ConstraintType.PointLineDistance ||
        type == ConstraintType.DistanceX || type == ConstraintType.DistanceY

    val points: List<SketchPoint> get() = listOfNotNull(a, b, c, d)

    /** Same constraint on other points/entities (for copies and merges). */
    fun mapped(p: (SketchPoint) -> SketchPoint, e: (SketchEntity) -> SketchEntity) = Constraint(
        type, p(a), b?.let(p), circle?.let(e), value, owner?.let(e), c?.let(p), d?.let(p), circle2?.let(e), internal,
    ).also { it.labelU = labelU; it.labelV = labelV; it.expr = expr; it.exprHalf = exprHalf }
}

/** Outcome of a solve: degrees of freedom left, or why it failed. */
data class SolveOutcome(val ok: Boolean, val degreesOfFreedom: Int, val conflict: Boolean,
                        /** The constraints the solver found fighting each other (user ones, not built-in). */
                        val conflicts: List<Constraint> = emptyList())

/**
 * A 2D sketch on a plane. [frame] is the plane in component coordinates:
 * origin, u axis and v axis (9 numbers); the standard planes or a flat face.
 * The origin is a fixed point; anything snapped to it is anchored. Points
 * shared between entities are coincident by construction.
 */
class Sketch(val frame: DoubleArray, val label: String) {
    constructor(plane: SketchPlane) : this(plane.frame, plane.label)

    /**
     * Where the sketch's component sits: component -> world, 3x4 row-major.
     * Sketch geometry is in component coordinates and moves with it.
     */
    var placement: DoubleArray = NativeCore.IDENTITY

    /** Short name for titles: XY, XZ, YZ or Face. */
    val shortName get() = SketchPlane.entries.firstOrNull { it.frame.contentEquals(frame) }?.name ?: "Face"

    /** Sketch (u, v) to component coordinates. */
    fun toLocal(u: Double, v: Double) = doubleArrayOf(
        frame[0] + u * frame[3] + v * frame[6],
        frame[1] + u * frame[4] + v * frame[7],
        frame[2] + u * frame[5] + v * frame[8],
    )

    /** Sketch (u, v) to world mm, through the plane and the placement. */
    fun toWorld(u: Double, v: Double): DoubleArray = applyPlacement(placement, toLocal(u, v))

    /** The plane's normal (u x v), component coordinates. */
    val normal: DoubleArray get() = doubleArrayOf(
        frame[4] * frame[8] - frame[5] * frame[7],
        frame[5] * frame[6] - frame[3] * frame[8],
        frame[3] * frame[7] - frame[4] * frame[6],
    )

    /** Component point to sketch (u, v). */
    fun fromLocal(p: DoubleArray): DoubleArray {
        val dx = p[0] - frame[0]; val dy = p[1] - frame[1]; val dz = p[2] - frame[2]
        return doubleArrayOf(dx * frame[3] + dy * frame[4] + dz * frame[5], dx * frame[6] + dy * frame[7] + dz * frame[8])
    }

    val origin = SketchPoint(0.0, 0.0, fixed = true)
    val points = mutableListOf(origin)
    val entities = mutableListOf<SketchEntity>()
    val constraints = mutableListOf<Constraint>()
    var degreesOfFreedom = 0
        private set

    fun addPoint(x: Double, y: Double) = SketchPoint(x, y).also { points += it }

    /** Adds an arc with the constraints that keep its ends on its circle. */
    fun addArc(arc: SketchEntity.Arc) {
        entities += arc
        constraints += Constraint(ConstraintType.PointOnCircle, arc.start, arc.center, circle = arc, internal = true)
        constraints += Constraint(ConstraintType.PointOnCircle, arc.end, arc.center, circle = arc, internal = true)
    }

    /** Runs PlaneGCS. On failure nothing moves and the caller should undo. */
    fun solve(): SolveOutcome {
        val index = HashMap<SketchPoint, Int>()
        val params = ArrayList<Double>()
        for (p in points) {
            index[p] = params.size
            params += p.x; params += p.y
        }
        val rounds = entities.filter { it is SketchEntity.Circle || it is SketchEntity.Arc }
        val radiusIndex = HashMap<SketchEntity, Int>()
        for (c in rounds) {
            radiusIndex[c] = params.size
            params += radiusOf(c)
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
        fun pt(p: SketchPoint?) = p?.let { index[it] } ?: 0
        fun rad(e: SketchEntity?) = e?.let { radiusIndex[it] } ?: 0
        all.forEachIndexed { k, c ->
            val slots: IntArray = when (c.type) {
                ConstraintType.Radius -> intArrayOf(pt(c.a), rad(c.circle), 0, 0)
                ConstraintType.PointOnCircle -> intArrayOf(pt(c.a), pt(c.b), rad(c.circle), 0)
                ConstraintType.EqualRadius -> intArrayOf(rad(c.circle), rad(c.circle2), 0, 0)
                ConstraintType.Tangent -> intArrayOf(pt(c.a), pt(c.b), pt(c.c), rad(c.circle))
                else -> intArrayOf(pt(c.a), pt(c.b), pt(c.c), pt(c.d))
            }
            codes[5 * k] = c.type.code
            for (s in 0 until 4) codes[5 * k + 1 + s] = slots[s]
            values[k] = when (c.type) {
                ConstraintType.Angle, ConstraintType.LineAngle -> Math.toRadians(c.value)
                else -> c.value
            }
        }

        val out = NativeCore.solveSketch(params.toDoubleArray(), codes, values)
        val status = out[0].toInt()
        val dof = out[1].toInt()
        val nConflict = out[2].toInt()
        if (status != 0) {
            val fighting = (0 until nConflict).mapNotNull { all.getOrNull(out[3 + it].toInt() - 1) }
                .filter { !it.internal && it.type != ConstraintType.FixX && it.type != ConstraintType.FixY }.distinct()
            return SolveOutcome(false, dof, status == 2 || nConflict > 0, fighting)
        }

        val solved = 3 + nConflict
        for (p in points) {
            val i = index.getValue(p)
            p.x = out[solved + i]; p.y = out[solved + i + 1]
        }
        for (c in rounds) setRadius(c, out[solved + radiusIndex.getValue(c)])
        degreesOfFreedom = dof
        return SolveOutcome(true, dof, false)
    }

    /**
     * Works out dimensions that use parameters again. Returns false when a
     * value no longer works out or the sketch can't be solved with it.
     */
    fun reevaluate(): Boolean {
        var any = false
        for (c in constraints) {
            val text = c.expr ?: continue
            val v = (if (c.type == ConstraintType.Angle || c.type == ConstraintType.LineAngle) app.styluscad.model.Values.number(text) else app.styluscad.model.Values.length(text)) ?: return false
            c.value = if (c.exprHalf) v / 2 else v
            any = true
        }
        return !any || solve().ok
    }

    /** Removes entities and whatever only they used (points, constraints). */
    fun remove(gone: Collection<SketchEntity>) {
        if (gone.isEmpty()) return
        val goneSet = gone.toSet()
        entities.removeAll(goneSet)
        val used = entities.flatMap { it.allPoints }.toSet()
        // Points only the removed pieces used go too; standalone points (a rectangle's centre) stay.
        val orphans = goneSet.flatMap { it.allPoints }.filter { it !in used && !it.fixed }.toSet()
        constraints.removeAll { c ->
            c.owner in goneSet || c.circle in goneSet || c.circle2 in goneSet || c.points.any { it in orphans }
        }
        points.removeAll { it in orphans }
    }

    /** Puts [keep] wherever [drop] was used (coincident by sharing the point). */
    fun merge(keep: SketchPoint, drop: SketchPoint) {
        if (keep === drop) return
        fun p(x: SketchPoint) = if (x === drop) keep else x
        val emap = HashMap<SketchEntity, SketchEntity>()
        for (i in entities.indices) {
            val e = entities[i]
            val ne = when (e) {
                is SketchEntity.Line -> if (e.start === drop || e.end === drop) SketchEntity.Line(p(e.start), p(e.end)) else e
                is SketchEntity.Circle -> if (e.center === drop) SketchEntity.Circle(keep, e.radius) else e
                is SketchEntity.Arc -> if (drop in e.allPoints) SketchEntity.Arc(p(e.center), p(e.start), p(e.end), e.radius) else e
                is SketchEntity.Spline -> if (drop in e.points) SketchEntity.Spline(e.points.map(::p)) else e
            }
            if (ne !== e) { ne.construction = e.construction; emap[e] = ne; entities[i] = ne }
        }
        val list = constraints.map { it.mapped(::p) { e -> emap[e] ?: e } }
        constraints.clear()
        // A line made of one point is gone; so are constraints that now tie a point to itself.
        constraints += list.filter { c -> !(c.type == ConstraintType.Coincident && c.a === c.b) }
        points.remove(drop)
        val collapsed = entities.filter { it is SketchEntity.Line && it.start === it.end }
        remove(collapsed)
    }

    /** Deep copy, for undo and for editing a finished sketch. */
    fun copy(): Sketch {
        val s = Sketch(frame, label)
        s.placement = placement
        val map = HashMap<SketchPoint, SketchPoint>()
        map[origin] = s.origin
        for (p in points) if (p !== origin) map[p] = if (p.fixed) SketchPoint(p.x, p.y, fixed = true).also { s.points += it } else s.addPoint(p.x, p.y)
        val emap = HashMap<SketchEntity, SketchEntity>()
        for (e in entities) {
            val ne = when (e) {
                is SketchEntity.Line -> SketchEntity.Line(map.getValue(e.start), map.getValue(e.end))
                is SketchEntity.Circle -> SketchEntity.Circle(map.getValue(e.center), e.radius)
                is SketchEntity.Arc -> SketchEntity.Arc(map.getValue(e.center), map.getValue(e.start), map.getValue(e.end), e.radius)
                is SketchEntity.Spline -> SketchEntity.Spline(e.points.map { map.getValue(it) })
            }
            ne.construction = e.construction
            emap[e] = ne
            s.entities += ne
        }
        for (c in constraints) s.constraints += c.mapped({ map.getValue(it) }) { emap.getValue(it) }
        s.degreesOfFreedom = degreesOfFreedom
        return s
    }
}

/** A point on cubic piece [b] (as from Spline.beziers) at t in 0..1. */
fun bezierPoint(b: DoubleArray, t: Double): DoubleArray {
    val u = 1 - t
    val w0 = u * u * u; val w1 = 3 * u * u * t; val w2 = 3 * u * t * t; val w3 = t * t * t
    return doubleArrayOf(w0 * b[0] + w1 * b[2] + w2 * b[4] + w3 * b[6], w0 * b[1] + w1 * b[3] + w2 * b[5] + w3 * b[7])
}

fun radiusOf(e: SketchEntity): Double = when (e) {
    is SketchEntity.Circle -> e.radius
    is SketchEntity.Arc -> e.radius
    else -> 0.0
}

fun setRadius(e: SketchEntity, r: Double) {
    when (e) {
        is SketchEntity.Circle -> e.radius = r
        is SketchEntity.Arc -> e.radius = r
        else -> {}
    }
}

fun centerOf(e: SketchEntity): SketchPoint? = when (e) {
    is SketchEntity.Circle -> e.center
    is SketchEntity.Arc -> e.center
    else -> null
}

/** Applies a 3x4 row-major placement to a point. */
fun applyPlacement(m: DoubleArray, p: DoubleArray) = doubleArrayOf(
    m[0] * p[0] + m[1] * p[1] + m[2] * p[2] + m[3],
    m[4] * p[0] + m[5] * p[1] + m[6] * p[2] + m[7],
    m[8] * p[0] + m[9] * p[1] + m[10] * p[2] + m[11],
)

/** Direction from component to world coordinates (rotation only). */
fun rotate(m: DoubleArray, d: DoubleArray) = doubleArrayOf(
    m[0] * d[0] + m[1] * d[1] + m[2] * d[2],
    m[4] * d[0] + m[5] * d[1] + m[6] * d[2],
    m[8] * d[0] + m[9] * d[1] + m[10] * d[2],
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
