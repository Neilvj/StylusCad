package app.styluscad.sketch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Sketch geometry helpers: arcs from three points, intersections, trim and offset. */

private const val EPS = 1e-7

/** Centre and radius of the circle through three points; null when they're in a line. */
fun circleThrough(ax: Double, ay: Double, bx: Double, by: Double, cx: Double, cy: Double): DoubleArray? {
    val d = 2 * (ax * (by - cy) + bx * (cy - ay) + cx * (ay - by))
    if (abs(d) < 1e-9 * (1 + hypot(bx - ax, by - ay) * hypot(cx - ax, cy - ay))) return null
    val a2 = ax * ax + ay * ay; val b2 = bx * bx + by * by; val c2 = cx * cx + cy * cy
    val ux = (a2 * (by - cy) + b2 * (cy - ay) + c2 * (ay - by)) / d
    val uy = (a2 * (cx - bx) + b2 * (ax - cx) + c2 * (bx - ax)) / d
    return doubleArrayOf(ux, uy, hypot(ax - ux, ay - uy))
}

private fun norm(a: Double): Double {
    var x = a % (2 * PI)
    if (x < 0) x += 2 * PI
    return x
}

/**
 * Where along an entity a point lies: 0..1 for lines and arcs (start to
 * end), 0..2pi angle for circles. Null when the point is off an arc's sweep.
 */
fun paramOf(e: SketchEntity, x: Double, y: Double): Double? = when (e) {
    is SketchEntity.Line -> {
        val dx = e.end.x - e.start.x; val dy = e.end.y - e.start.y
        val len2 = dx * dx + dy * dy
        if (len2 < EPS) 0.0 else ((x - e.start.x) * dx + (y - e.start.y) * dy) / len2
    }
    is SketchEntity.Circle -> norm(atan2(y - e.center.y, x - e.center.x))
    is SketchEntity.Arc -> {
        val a = norm(atan2(y - e.center.y, x - e.center.x) - e.startAngle)
        val t = a / e.sweep
        when {
            t <= 1 + 1e-9 -> t.coerceAtMost(1.0)
            a > 2 * PI - 1e-6 -> 0.0
            else -> null
        }
    }
}

fun pointOf(e: SketchEntity, t: Double): DoubleArray = when (e) {
    is SketchEntity.Line -> doubleArrayOf(e.start.x + (e.end.x - e.start.x) * t, e.start.y + (e.end.y - e.start.y) * t)
    is SketchEntity.Circle -> doubleArrayOf(e.center.x + e.radius * cos(t), e.center.y + e.radius * sin(t))
    is SketchEntity.Arc -> e.pointAt(t)
}

/** Shortest distance from a point to an entity (sketch mm). */
fun distanceTo(e: SketchEntity, x: Double, y: Double): Double = when (e) {
    is SketchEntity.Line -> {
        val t = (paramOf(e, x, y) ?: 0.0).coerceIn(0.0, 1.0)
        val p = pointOf(e, t)
        hypot(x - p[0], y - p[1])
    }
    is SketchEntity.Circle -> abs(hypot(x - e.center.x, y - e.center.y) - e.radius)
    is SketchEntity.Arc -> {
        val t = paramOf(e, x, y)
        if (t != null) abs(hypot(x - e.center.x, y - e.center.y) - e.radius)
        else minOf(hypot(x - e.start.x, y - e.start.y), hypot(x - e.end.x, y - e.end.y))
    }
}

/** Crossing points of two entities (on both of them). */
fun intersections(a: SketchEntity, b: SketchEntity): List<DoubleArray> {
    val raw: List<DoubleArray> = when {
        a is SketchEntity.Line && b is SketchEntity.Line -> lineLine(a, b)
        a is SketchEntity.Line -> lineCircle(a.start.x, a.start.y, a.end.x, a.end.y, centerOf(b)!!, radiusOf(b))
        b is SketchEntity.Line -> lineCircle(b.start.x, b.start.y, b.end.x, b.end.y, centerOf(a)!!, radiusOf(a))
        else -> circleCircle(centerOf(a)!!, radiusOf(a), centerOf(b)!!, radiusOf(b))
    }
    fun on(e: SketchEntity, p: DoubleArray): Boolean = when (e) {
        is SketchEntity.Line -> (paramOf(e, p[0], p[1]) ?: -1.0) in -1e-9..(1 + 1e-9)
        is SketchEntity.Arc -> paramOf(e, p[0], p[1]) != null
        is SketchEntity.Circle -> true
    }
    return raw.filter { on(a, it) && on(b, it) }
}

private fun lineLine(a: SketchEntity.Line, b: SketchEntity.Line): List<DoubleArray> {
    val p = infiniteLines(a.start.x, a.start.y, a.end.x, a.end.y, b.start.x, b.start.y, b.end.x, b.end.y) ?: return emptyList()
    return listOf(p)
}

/** Where two endless lines through (a0, a1) and (b0, b1) cross; null when parallel. */
fun infiniteLines(
    ax0: Double, ay0: Double, ax1: Double, ay1: Double,
    bx0: Double, by0: Double, bx1: Double, by1: Double,
): DoubleArray? {
    val dax = ax1 - ax0; val day = ay1 - ay0
    val dbx = bx1 - bx0; val dby = by1 - by0
    val den = dax * dby - day * dbx
    if (abs(den) < 1e-12 * (1 + hypot(dax, day) * hypot(dbx, dby))) return null
    val t = ((bx0 - ax0) * dby - (by0 - ay0) * dbx) / den
    return doubleArrayOf(ax0 + dax * t, ay0 + day * t)
}

/** An endless line against a circle. */
private fun lineCircle(x0: Double, y0: Double, x1: Double, y1: Double, c: SketchPoint, r: Double): List<DoubleArray> =
    lineCircleAt(x0, y0, x1, y1, c.x, c.y, r)

fun lineCircleAt(x0: Double, y0: Double, x1: Double, y1: Double, cx: Double, cy: Double, r: Double): List<DoubleArray> {
    val dx = x1 - x0; val dy = y1 - y0
    val a = dx * dx + dy * dy
    if (a < EPS) return emptyList()
    val fx = x0 - cx; val fy = y0 - cy
    val b = 2 * (fx * dx + fy * dy)
    val cc = fx * fx + fy * fy - r * r
    val disc = b * b - 4 * a * cc
    if (disc < -1e-9) return emptyList()
    val s = sqrt(disc.coerceAtLeast(0.0))
    val ts = if (s < 1e-12) listOf(-b / (2 * a)) else listOf((-b - s) / (2 * a), (-b + s) / (2 * a))
    return ts.map { doubleArrayOf(x0 + dx * it, y0 + dy * it) }
}

private fun circleCircle(c1: SketchPoint, r1: Double, c2: SketchPoint, r2: Double): List<DoubleArray> =
    circleCircleAt(c1.x, c1.y, r1, c2.x, c2.y, r2)

fun circleCircleAt(x1: Double, y1: Double, r1: Double, x2: Double, y2: Double, r2: Double): List<DoubleArray> {
    val d = hypot(x2 - x1, y2 - y1)
    if (d < EPS || d > r1 + r2 + 1e-9 || d < abs(r1 - r2) - 1e-9) return emptyList()
    val a = (r1 * r1 - r2 * r2 + d * d) / (2 * d)
    val h = sqrt((r1 * r1 - a * a).coerceAtLeast(0.0))
    val mx = x1 + a * (x2 - x1) / d; val my = y1 + a * (y2 - y1) / d
    if (h < 1e-12) return listOf(doubleArrayOf(mx, my))
    return listOf(
        doubleArrayOf(mx + h * (y2 - y1) / d, my - h * (x2 - x1) / d),
        doubleArrayOf(mx - h * (y2 - y1) / d, my + h * (x2 - x1) / d),
    )
}

// ---- Trim ----

/**
 * The piece a trim at (x, y) would remove, as a polyline in sketch (u, v);
 * null if nothing would be removed. Used to preview the trim.
 */
fun Sketch.trimPiece(e: SketchEntity, x: Double, y: Double, tolerance: Double): List<DoubleArray>? {
    val ts = ArrayList<Double>()
    for (o in entities) {
        if (o === e) continue
        for (p in intersections(e, o)) paramOf(e, p[0], p[1])?.let { ts += it }
    }
    for (p in points) {
        if (p in e.allPoints) continue
        if (distanceTo(e, p.x, p.y) < tolerance * 0.05 + 1e-6) paramOf(e, p.x, p.y)?.let { ts += it }
    }
    val tap = paramOf(e, x, y) ?: return null
    fun sample(a: Double, b: Double) = (0..32).map { pointOf(e, a + (b - a) * it / 32.0) }
    return when (e) {
        is SketchEntity.Circle -> {
            val angles = ts.distinctBy { (it * 1e6).toLong() }.sorted()
            if (angles.isEmpty()) return sample(0.0, 2 * Math.PI)
            if (angles.size < 2) return null
            val after = angles.firstOrNull { it > tap } ?: (angles.first() + 2 * Math.PI)
            val before = angles.lastOrNull { it < tap } ?: (angles.last() - 2 * Math.PI)
            sample(before, after)
        }
        else -> {
            val inside = ts.filter { it > 1e-6 && it < 1 - 1e-6 }
            sample(inside.filter { it < tap }.maxOrNull() ?: 0.0, inside.filter { it > tap }.minOrNull() ?: 1.0)
        }
    }
}

/**
 * Removes the piece of [e] around the tapped point (x, y), between the
 * nearest crossings with other geometry. Returns an error, or null when done.
 */
fun Sketch.trim(e: SketchEntity, x: Double, y: Double, tolerance: Double): String? {
    // Cut places along e: crossings with other entities, and other entities' ends lying on e.
    data class Cut(val t: Double, val at: DoubleArray, val by: SketchEntity?)
    val cuts = ArrayList<Cut>()
    for (o in entities) {
        if (o === e) continue
        for (p in intersections(e, o)) paramOf(e, p[0], p[1])?.let { cuts += Cut(it, p, o) }
    }
    for (p in points) {
        if (p in e.allPoints) continue
        if (distanceTo(e, p.x, p.y) < tolerance * 0.05 + 1e-6) paramOf(e, p.x, p.y)?.let { cuts += Cut(it, doubleArrayOf(p.x, p.y), null) }
    }
    val tap = paramOf(e, x, y) ?: return "Tap on the part to trim."

    fun pointAt(cut: Cut): SketchPoint {
        // Reuse a point already there (e.g. from trimming the other line first).
        points.firstOrNull { hypot(it.x - cut.at[0], it.y - cut.at[1]) < 1e-6 }?.let { return it }
        val p = addPoint(cut.at[0], cut.at[1])
        // Keep it on whatever it was cut by.
        when (val o = cut.by) {
            is SketchEntity.Line -> constraints += Constraint(ConstraintType.PointOnLine, p, o.start, c = o.end)
            is SketchEntity.Circle -> constraints += Constraint(ConstraintType.PointOnCircle, p, o.center, circle = o)
            is SketchEntity.Arc -> constraints += Constraint(ConstraintType.PointOnCircle, p, o.center, circle = o)
            null -> {}
        }
        return p
    }

    when (e) {
        is SketchEntity.Circle -> {
            val angles = cuts.map { it }.distinctBy { (it.t * 1e6).toLong() }.sortedBy { it.t }
            if (angles.isEmpty()) { remove(listOf(e)); return null }
            if (angles.size < 2) return "A circle needs two crossings to be trimmed. Delete it with Select instead."
            // The gap is between the crossings either side of the tap (going round).
            val after = angles.firstOrNull { it.t > tap } ?: angles.first()
            val before = angles.lastOrNull { it.t < tap } ?: angles.last()
            val start = pointAt(after)
            val end = pointAt(before)
            val arc = SketchEntity.Arc(e.center, start, end, e.radius)
            addArc(arc)
            for (c in constraints.filter { it.owner === e && it.type == ConstraintType.Radius }) {
                constraints += Constraint(ConstraintType.Radius, arc.center, circle = arc, value = c.value, owner = arc)
            }
            remove(listOf(e))
        }
        else -> {
            val inside = cuts.filter { it.t > 1e-6 && it.t < 1 - 1e-6 }
            val lo = inside.filter { it.t < tap }.maxByOrNull { it.t }
            val hi = inside.filter { it.t > tap }.minByOrNull { it.t }
            val (s, en) = e.ends
            val added = ArrayList<SketchEntity>()
            if (lo != null) {
                val p = pointAt(lo)
                added += if (e is SketchEntity.Arc) SketchEntity.Arc(e.center, s, p, e.radius) else SketchEntity.Line(s, p)
            }
            if (hi != null) {
                val p = pointAt(hi)
                added += if (e is SketchEntity.Arc) SketchEntity.Arc(e.center, p, en, e.radius) else SketchEntity.Line(p, en)
            }
            for (n in added) {
                if (n is SketchEntity.Arc) addArc(n) else entities += n
                if (n is SketchEntity.Line) {
                    for (c in constraints.filter { it.owner === e && (it.type == ConstraintType.Horizontal || it.type == ConstraintType.Vertical) }) {
                        constraints += Constraint(c.type, n.start, n.end, owner = n)
                    }
                }
            }
            remove(listOf(e))
        }
    }
    return null
}

// ---- Offset ----

/**
 * The whole connected shape [e] is part of: lines and arcs joined end to
 * end, in drawing order, as (entity, from, to) with the entity's own end
 * points. Ends that sit on the same spot count as joined even when they
 * are separate points. Returns the steps and whether the shape is closed.
 */
internal fun Sketch.chainOf(e: SketchEntity): Pair<List<Triple<SketchEntity, SketchPoint, SketchPoint>>, Boolean> {
    if (e is SketchEntity.Circle) return listOf(Triple(e, e.center, e.center)) to true
    val edges = entities.filter { it is SketchEntity.Line || it is SketchEntity.Arc }
    // One representative point per spot.
    val canon = HashMap<SketchPoint, SketchPoint>()
    val reps = ArrayList<SketchPoint>()
    for (x in edges) for (p in x.ends) if (p !in canon) {
        canon[p] = reps.firstOrNull { hypot(it.x - p.x, it.y - p.y) < 1e-6 } ?: p.also { reps += it }
    }
    val byPoint = HashMap<SketchPoint, MutableList<SketchEntity>>()
    for (x in edges) for (p in x.ends) byPoint.getOrPut(canon.getValue(p)) { mutableListOf() } += x
    fun spot(p: SketchPoint) = canon.getValue(p)
    fun other(x: SketchEntity, at: SketchPoint) = if (spot(x.ends[0]) === spot(at)) x.ends[1] else x.ends[0]
    fun own(x: SketchEntity, at: SketchPoint) = if (spot(x.ends[0]) === spot(at)) x.ends[0] else x.ends[1]
    // Where several pieces meet, carry on along the one that turns least.
    fun nextAt(at: SketchPoint, from: SketchEntity): SketchEntity? {
        val options = byPoint[spot(at)]?.filter { it !== from } ?: return null
        if (options.size <= 1) return options.firstOrNull()
        val back = other(from, at)
        val inX = at.x - back.x; val inY = at.y - back.y
        return options.maxByOrNull { o ->
            val n = other(o, at)
            val outX = n.x - at.x; val outY = n.y - at.y
            (inX * outX + inY * outY) / (hypot(inX, inY) * hypot(outX, outY) + 1e-12)
        }
    }

    // Walk back to the chain's start (or round once if closed).
    var cur = e
    var p = e.ends[0]
    var closed = false
    val seen = HashSet<SketchEntity>()
    while (true) {
        seen += cur
        val prev = nextAt(p, cur) ?: break
        if (prev === e) { closed = true; break }
        if (prev in seen) break
        p = other(prev, p)
        cur = prev
    }
    // Now walk forward from there.
    val steps = ArrayList<Triple<SketchEntity, SketchPoint, SketchPoint>>()
    var at = if (closed) e.ends[0] else p
    var entity: SketchEntity? = if (closed) e else cur
    val walked = HashSet<SketchEntity>()
    while (entity != null && entity !in walked) {
        walked += entity
        val from = own(entity, at)
        val to = other(entity, at)
        steps += Triple(entity, from, to)
        at = to
        val next = nextAt(to, entity)
        if (next === steps.first().first && steps.size > 1) { closed = true; break }
        entity = next
    }
    return steps to closed
}

/** The pieces an offset of [e] would copy (for highlighting). */
fun Sketch.chainEntities(e: SketchEntity): List<SketchEntity> = chainOf(e).first.map { it.first }

/**
 * Adds a copy of the shape [e] belongs to, [distance] mm away: outwards for
 * closed shapes and circles (negative = inwards), to the left of the
 * drawing direction for open chains. Returns an error, or null when done.
 */
fun Sketch.offset(e: SketchEntity, distance: Double): String? {
    if (abs(distance) < 1e-9) return "Use a distance other than zero."
    if (e is SketchEntity.Circle) {
        val r = e.radius + distance
        if (r <= 1e-6) return "That's further in than the circle's radius."
        entities += SketchEntity.Circle(e.center, r)
        return null
    }
    val (steps, closed) = chainOf(e)
    if (steps.isEmpty()) return "Nothing to offset."

    // Orientation of a closed loop: positive area = anticlockwise.
    var area = 0.0
    if (closed) {
        for ((entity, from, to) in steps) {
            if (entity is SketchEntity.Arc) {
                val forward = from === entity.start
                for (k in 0 until 8) {
                    val p = entity.pointAt(if (forward) k / 8.0 else 1 - k / 8.0)
                    val q = entity.pointAt(if (forward) (k + 1) / 8.0 else 1 - (k + 1) / 8.0)
                    area += p[0] * q[1] - q[0] * p[1]
                }
            } else {
                area += from.x * to.y - to.x * from.y
            }
        }
    }
    // s: how far to the left of travel. Outwards on an anticlockwise loop is to the right.
    val s = if (closed && area > 0) -distance else distance

    // Each step offset: a line (two points) or a circle (centre point + radius).
    class Off(val entity: SketchEntity, val p0: DoubleArray, val p1: DoubleArray, val radius: Double)
    val offs = steps.map { (entity, from, to) ->
        when (entity) {
            is SketchEntity.Arc -> {
                val forward = from === entity.start
                val r = if (forward) entity.radius - s else entity.radius + s
                if (r <= 1e-6) return "An arc is too small for that offset."
                fun along(p: SketchPoint): DoubleArray {
                    val a = atan2(p.y - entity.center.y, p.x - entity.center.x)
                    return doubleArrayOf(entity.center.x + r * cos(a), entity.center.y + r * sin(a))
                }
                Off(entity, along(from), along(to), r)
            }
            else -> {
                val dx = to.x - from.x; val dy = to.y - from.y
                val len = hypot(dx, dy).coerceAtLeast(1e-12)
                val nx = -dy / len * s; val ny = dx / len * s
                Off(entity, doubleArrayOf(from.x + nx, from.y + ny), doubleArrayOf(to.x + nx, to.y + ny), 0.0)
            }
        }
    }

    // Joints between neighbouring offsets.
    fun join(a: Off, b: Off, original: SketchPoint): DoubleArray {
        if (hypot(a.p1[0] - b.p0[0], a.p1[1] - b.p0[1]) < 1e-6) return a.p1
        val ca = centerOf(a.entity); val cb = centerOf(b.entity)
        val candidates: List<DoubleArray> = when {
            ca == null && cb == null -> listOfNotNull(infiniteLines(a.p0[0], a.p0[1], a.p1[0], a.p1[1], b.p0[0], b.p0[1], b.p1[0], b.p1[1]))
            ca == null -> lineCircleAt(a.p0[0], a.p0[1], a.p1[0], a.p1[1], cb!!.x, cb.y, b.radius)
            cb == null -> lineCircleAt(b.p0[0], b.p0[1], b.p1[0], b.p1[1], ca.x, ca.y, a.radius)
            else -> circleCircleAt(ca.x, ca.y, a.radius, cb.x, cb.y, b.radius)
        }
        val guess = doubleArrayOf((a.p1[0] + b.p0[0]) / 2, (a.p1[1] + b.p0[1]) / 2)
        return candidates.minByOrNull { hypot(it[0] - original.x, it[1] - original.y) } ?: guess
    }

    val n = offs.size
    val jointPoints = ArrayList<SketchPoint>()
    // Point k is where step k starts.
    for (k in 0 until n) {
        val at = when {
            k == 0 && !closed -> offs[0].p0
            else -> join(offs[(k - 1 + n) % n], offs[k], steps[k].second)
        }
        jointPoints += addPoint(at[0], at[1])
    }
    val endPoint = if (closed) jointPoints[0] else addPoint(offs[n - 1].p1[0], offs[n - 1].p1[1])
    for (k in 0 until n) {
        val from = jointPoints[k]
        val to = if (k == n - 1) endPoint else jointPoints[k + 1]
        val src = steps[k].first
        if (src is SketchEntity.Arc) {
            val forward = steps[k].second === src.start
            addArc(if (forward) SketchEntity.Arc(src.center, from, to, offs[k].radius) else SketchEntity.Arc(src.center, to, from, offs[k].radius))
        } else {
            val line = SketchEntity.Line(from, to)
            entities += line
            for (c in constraints.filter { it.owner === src && (it.type == ConstraintType.Horizontal || it.type == ConstraintType.Vertical) }) {
                constraints += Constraint(c.type, from, to, owner = line)
            }
        }
    }
    return null
}
