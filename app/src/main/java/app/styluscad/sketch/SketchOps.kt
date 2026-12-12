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
    is SketchEntity.Spline -> {
        // Along the sampled curve: 0 at the first fit point, 1 at the last.
        val pts = e.sample()
        var best = 0.0; var bestD = Double.MAX_VALUE
        for (i in 0 until pts.size - 1) {
            val a = pts[i]; val b = pts[i + 1]
            val dx = b[0] - a[0]; val dy = b[1] - a[1]; val l2 = dx * dx + dy * dy
            val u = if (l2 < EPS) 0.0 else (((x - a[0]) * dx + (y - a[1]) * dy) / l2).coerceIn(0.0, 1.0)
            val d = hypot(x - (a[0] + dx * u), y - (a[1] + dy * u))
            if (d < bestD) { bestD = d; best = (i + u) / (pts.size - 1) }
        }
        best
    }
}

/** The spline as short straight pieces (for picking, crossings and snapping). */
private fun polyline(e: SketchEntity.Spline): List<SketchEntity.Line> =
    e.sample().zipWithNext { a, b -> SketchEntity.Line(SketchPoint(a[0], a[1]), SketchPoint(b[0], b[1])) }

fun pointOf(e: SketchEntity, t: Double): DoubleArray = when (e) {
    is SketchEntity.Line -> doubleArrayOf(e.start.x + (e.end.x - e.start.x) * t, e.start.y + (e.end.y - e.start.y) * t)
    is SketchEntity.Circle -> doubleArrayOf(e.center.x + e.radius * cos(t), e.center.y + e.radius * sin(t))
    is SketchEntity.Arc -> e.pointAt(t)
    is SketchEntity.Spline -> {
        val pts = e.sample()
        val f = (t.coerceIn(0.0, 1.0) * (pts.size - 1)); val i = f.toInt().coerceAtMost(pts.size - 2); val u = f - i
        doubleArrayOf(pts[i][0] + (pts[i + 1][0] - pts[i][0]) * u, pts[i][1] + (pts[i + 1][1] - pts[i][1]) * u)
    }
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
    is SketchEntity.Spline -> polyline(e).minOf { distanceTo(it, x, y) }
}

/** Crossing points of two entities (on both of them). */
fun intersections(a: SketchEntity, b: SketchEntity): List<DoubleArray> {
    // Splines: crossings of their short straight pieces (close enough for snapping).
    if (a is SketchEntity.Spline) return polyline(a).flatMap { intersections(it, b) }
    if (b is SketchEntity.Spline) return polyline(b).flatMap { intersections(a, it) }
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
        is SketchEntity.Spline -> false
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
        is SketchEntity.Spline -> if (e.closed) {
            val cuts = ts.distinctBy { (it * 1e6).toLong() }.sorted()
            if (cuts.size < 2) return if (cuts.isEmpty()) sample(0.0, 1.0) else null
            val after = cuts.firstOrNull { it > tap } ?: (cuts.first() + 1)
            val before = cuts.lastOrNull { it < tap } ?: (cuts.last() - 1)
            (0..32).map { pointOf(e, ((before + (after - before) * it / 32.0) % 1.0 + 1.0) % 1.0) }
        } else {
            val inside = ts.filter { it > 1e-6 && it < 1 - 1e-6 }
            sample(inside.filter { it < tap }.maxOrNull() ?: 0.0, inside.filter { it > tap }.minOrNull() ?: 1.0)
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
            is SketchEntity.Spline, null -> {}
        }
        return p
    }

    when (e) {
        is SketchEntity.Spline -> {
            // Fit point k sits at k/(n-1) along the spline; a kept piece keeps the
            // fit points inside it plus the cut points as its new ends.
            val n = e.points.size
            fun fitBetween(a: Double, b: Double): List<SketchPoint> =
                (1 until n - 1).filter { k -> val t = k / (n - 1.0); t > a + 1e-6 && t < b - 1e-6 }.map { e.points[it] }
            fun piece(list: List<SketchPoint>) { if (list.size >= 2) entities += if (list.size == 2) SketchEntity.Line(list[0], list[1]) else SketchEntity.Spline(list) }
            if (e.closed) {
                val sorted = cuts.distinctBy { (it.t * 1e6).toLong() }.sortedBy { it.t }
                if (sorted.isEmpty()) { remove(listOf(e)); return null }
                if (sorted.size < 2) return "A closed spline needs two crossings to be trimmed. Delete it with Select instead."
                val after = sorted.firstOrNull { it.t > tap } ?: sorted.first()
                val before = sorted.lastOrNull { it.t < tap } ?: sorted.last()
                // Keep from 'after' round to 'before' (the long way, past the joint).
                val ring = e.points.dropLast(1)
                val start = pointAt(after); val end = pointAt(before)
                val keepFits = if (after.t < before.t) fitBetween(after.t, before.t)
                    else (1..ring.size).map { it % ring.size }.map { k -> k / (n - 1.0) to ring[k] }
                        .filter { (t, _) -> t > after.t + 1e-6 || t < before.t - 1e-6 }
                        .sortedBy { (t, _) -> if (t > after.t) t else t + 1 }.map { it.second }
                piece(listOf(start) + keepFits + listOf(end))
                remove(listOf(e))
            } else {
                val inside = cuts.filter { it.t > 1e-6 && it.t < 1 - 1e-6 }
                val lo = inside.filter { it.t < tap }.maxByOrNull { it.t }
                val hi = inside.filter { it.t > tap }.minByOrNull { it.t }
                if (lo != null) piece(listOf(e.points.first()) + fitBetween(0.0, lo.t) + listOf(pointAt(lo)))
                if (hi != null) piece(listOf(pointAt(hi)) + fitBetween(hi.t, 1.0) + listOf(e.points.last()))
                remove(listOf(e))
            }
        }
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
    // A spline closed on itself is a whole shape by itself.
    if (e is SketchEntity.Spline && e.closed) return listOf(Triple<SketchEntity, SketchPoint, SketchPoint>(e, e.points.first(), e.points.first())) to true
    val edges = entities.filter { it is SketchEntity.Line || it is SketchEntity.Arc || it is SketchEntity.Spline }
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
fun Sketch.offset(e: SketchEntity, distance: Double, keepCorners: Boolean = true): String? {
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
            } else if (entity is SketchEntity.Spline) {
                val pts = entity.sample().let { if (from === entity.points.first()) it else it.asReversed() }
                for (k in 0 until pts.size - 1) area += pts[k][0] * pts[k + 1][1] - pts[k + 1][0] * pts[k][1]
            } else {
                area += from.x * to.y - to.x * from.y
            }
        }
    }
    // s: how far to the left of travel. Outwards on an anticlockwise loop is to the right.
    val s = if (closed && area > 0) -distance else distance

    // Each step offset: a line (two points) or a circle (centre point + radius).
    class Off(val entity: SketchEntity, val p0: DoubleArray, val p1: DoubleArray, val radius: Double, val step: Int,
              /** Spline: every fit point moved out (travel order). */
              val fit: List<DoubleArray> = emptyList())
    // Rounded corners between two lines can keep their radius: the lines are
    // offset to a sharp corner, which is then rounded again with the same radius.
    val cornerRadius = HashMap<Int, Double>() // step index of the arc -> its radius
    if (keepCorners) for ((index, step) in steps.withIndex()) {
        val arc = step.first as? SketchEntity.Arc ?: continue
        val prev = if (index > 0) steps[index - 1].first else if (closed) steps.last().first else null
        val next = if (index < steps.lastIndex) steps[index + 1].first else if (closed) steps.first().first else null
        // Between two lines, or a line and an arc (rounded again with filletCorner / filletLineArc).
        val straightish = { e: SketchEntity? -> e is SketchEntity.Line || e is SketchEntity.Arc }
        if ((prev is SketchEntity.Line && straightish(next)) || (next is SketchEntity.Line && straightish(prev))) cornerRadius[index] = arc.radius
    }
    val allOffs = steps.mapIndexed { index, (entity, from, to) ->
        when (entity) {
            is SketchEntity.Arc -> {
                if (index in cornerRadius) return@mapIndexed null
                val forward = from === entity.start
                val r = if (forward) entity.radius - s else entity.radius + s
                // A rounded corner smaller than the offset disappears: its
                // neighbours meet in a sharp corner instead (as in Fusion).
                if (r <= 1e-6) return@mapIndexed null
                fun along(p: SketchPoint): DoubleArray {
                    val a = atan2(p.y - entity.center.y, p.x - entity.center.x)
                    return doubleArrayOf(entity.center.x + r * cos(a), entity.center.y + r * sin(a))
                }
                Off(entity, along(from), along(to), r, index)
            }
            is SketchEntity.Spline -> {
                // Each fit point moved sideways along the curve's normal there (in travel order).
                val travel = if (from === entity.points.first()) entity.points else entity.points.asReversed()
                val pieces = SketchEntity.Spline(travel).beziers()
                val moved = travel.indices.map { k ->
                    val tx: Double; val ty: Double
                    if (k < pieces.size) { tx = pieces[k][2] - pieces[k][0]; ty = pieces[k][3] - pieces[k][1] }
                    else { val b = pieces.last(); tx = b[6] - b[4]; ty = b[7] - b[5] }
                    val len = hypot(tx, ty).coerceAtLeast(1e-12)
                    doubleArrayOf(travel[k].x - ty / len * s, travel[k].y + tx / len * s)
                }
                Off(entity, moved.first(), moved.last(), 0.0, index, moved)
            }
            else -> {
                val dx = to.x - from.x; val dy = to.y - from.y
                val len = hypot(dx, dy).coerceAtLeast(1e-12)
                val nx = -dy / len * s; val ny = dx / len * s
                Off(entity, doubleArrayOf(from.x + nx, from.y + ny), doubleArrayOf(to.x + nx, to.y + ny), 0.0, index)
            }
        }
    }
    val offs = allOffs.filterNotNull().toMutableList()
    if (offs.isEmpty() || (closed && offs.size < 2 && offs[0].entity !is SketchEntity.Spline)) return "That offset is more than the shape allows. Try a smaller distance."

    // Joints between neighbouring offsets.
    fun join(a: Off, b: Off, original: SketchPoint): DoubleArray {
        if (hypot(a.p1[0] - b.p0[0], a.p1[1] - b.p0[1]) < 1e-6) return a.p1
        // A spline next to it: meet halfway (exact where they joined smoothly).
        if (a.entity is SketchEntity.Spline || b.entity is SketchEntity.Spline)
            return doubleArrayOf((a.p1[0] + b.p0[0]) / 2, (a.p1[1] + b.p0[1]) / 2)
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

    // Where each step starts (and the open end), worked out before anything is added.
    fun startsOf(): List<DoubleArray> = offs.indices.map { k ->
        if (k == 0 && !closed) offs[0].p0 else join(offs[(k - 1 + offs.size) % offs.size], offs[k], steps[offs[k].step].second)
    }
    fun endOf(at: List<DoubleArray>) = if (closed) at[0] else offs.last().p1
    // Short straight pieces that vanish in a big offset (they'd turn round) are
    // left out, and their neighbours joined directly, as CAD programs do.
    while (true) {
        val at = startsOf(); val endAt = endOf(at)
        val gone = offs.indices.firstOrNull { k ->
            val (src, from, to) = steps[offs[k].step]
            if (src is SketchEntity.Arc || src is SketchEntity.Spline) return@firstOrNull false
            val a0 = at[k]; val a1 = if (k == offs.size - 1) endAt else at[k + 1]
            (to.x - from.x) * (a1[0] - a0[0]) + (to.y - from.y) * (a1[1] - a0[1]) <= 1e-9
        } ?: break
        val left = offs.size - 1
        if ((closed && left < 3) || (!closed && left < 1)) break
        offs.removeAt(gone)
    }
    val n = offs.size
    val at = startsOf()
    val endAt = endOf(at)
    // Too far: a piece turns round or vanishes when the shape can't shrink that much.
    val tooFar = "That offset is more than the shape allows. Try a smaller distance."
    for (k in 0 until n) {
        val a0 = at[k]; val a1 = if (k == n - 1) endAt else at[k + 1]
        if (a0.any { !it.isFinite() } || a1.any { !it.isFinite() }) return tooFar
        val (src, from, to) = steps[offs[k].step]
        if (src is SketchEntity.Spline) continue
        if (src !is SketchEntity.Arc) {
            val ox = to.x - from.x; val oy = to.y - from.y
            val nx = a1[0] - a0[0]; val ny = a1[1] - a0[1]
            if (ox * nx + oy * ny <= 1e-9) return tooFar
        } else if (hypot(a1[0] - a0[0], a1[1] - a0[1]) < 1e-6) return tooFar
    }
    val jointPoints = at.map { addPoint(it[0], it[1]) }
    // Joints that had a kept rounded corner before them: round them again afterwards.
    val roundAgain = offs.indices.mapNotNull { k ->
        val before = offs[k].step - 1
        val arcStep = if (before >= 0) before else if (closed) steps.lastIndex else -1
        cornerRadius[arcStep]?.let { jointPoints[k] to it }
    }
    val endPoint = if (closed) jointPoints[0] else addPoint(endAt[0], endAt[1])
    for (k in 0 until n) {
        val from = jointPoints[k]
        val to = if (k == n - 1) endPoint else jointPoints[k + 1]
        val src = steps[offs[k].step].first
        if (src is SketchEntity.Arc) {
            val forward = steps[offs[k].step].second === src.start
            addArc(if (forward) SketchEntity.Arc(src.center, from, to, offs[k].radius) else SketchEntity.Arc(src.center, to, from, offs[k].radius))
        } else if (src is SketchEntity.Spline) {
            val inner = offs[k].fit.subList(1, offs[k].fit.size - 1).map { addPoint(it[0], it[1]) }
            entities += SketchEntity.Spline(listOf(from) + inner + listOf(to))
        } else {
            val line = SketchEntity.Line(from, to)
            entities += line
            for (c in constraints.filter { it.owner === src && (it.type == ConstraintType.Horizontal || it.type == ConstraintType.Vertical) }) {
                constraints += Constraint(c.type, from, to, owner = line)
            }
        }
    }
    for ((point, radius) in roundAgain) roundCorner(point, radius) // too tight: stays sharp
    return null
}

// ---- Mirror, pattern, corner fillet, projected geometry ----

/** An existing point at (x, y), or a new one. */
private fun Sketch.pointNear(x: Double, y: Double): SketchPoint =
    points.firstOrNull { hypot(it.x - x, it.y - y) < 1e-6 } ?: addPoint(x, y)

/** Copies pieces through a point mapping (arcs flipped when [flips]). */
private fun Sketch.copyPieces(items: List<SketchEntity>, flips: Boolean, m: (SketchPoint) -> SketchPoint) {
    for (e in items) {
        val n = when (e) {
            is SketchEntity.Line -> SketchEntity.Line(m(e.start), m(e.end)).also { entities += it }
            is SketchEntity.Circle -> SketchEntity.Circle(m(e.center), e.radius).also { entities += it }
            is SketchEntity.Arc -> (if (flips) SketchEntity.Arc(m(e.center), m(e.end), m(e.start), e.radius)
                else SketchEntity.Arc(m(e.center), m(e.start), m(e.end), e.radius)).also { addArc(it) }
            is SketchEntity.Spline -> SketchEntity.Spline(e.points.map { m(it) }).also { entities += it }
        }
        n.construction = e.construction
    }
}

/**
 * Mirrors pieces across a line. Points on the line are shared, so a half
 * outline mirrored becomes one closed shape.
 */
fun Sketch.mirror(items: List<SketchEntity>, axis: SketchEntity.Line): String? {
    val dx0 = axis.end.x - axis.start.x; val dy0 = axis.end.y - axis.start.y
    val len = hypot(dx0, dy0)
    if (len < 1e-9) return "That line has no length."
    val dx = dx0 / len; val dy = dy0 / len
    val pieces = items.filter { it !== axis }
    if (pieces.isEmpty()) return "Select what to mirror first, then tap the mirror line."
    val map = HashMap<SketchPoint, SketchPoint>()
    copyPieces(pieces, flips = true) { p ->
        map.getOrPut(p) {
            val rx = p.x - axis.start.x; val ry = p.y - axis.start.y
            val along = rx * dx + ry * dy
            val off = -rx * dy + ry * dx
            if (kotlin.math.abs(off) < 1e-6) p
            else pointNear(axis.start.x + along * dx + off * dy, axis.start.y + along * dy - off * dx)
        }
    }
    return null
}

/**
 * Copies pieces in a row along u (or v), [spacing] mm apart, or round the
 * sketch origin over [spacing] degrees (360 = evenly all round). [count]
 * includes the originals.
 */
fun Sketch.pattern(items: List<SketchEntity>, round: Boolean, alongV: Boolean, count: Int, spacing: Double): String? {
    if (items.isEmpty()) return "Select what to copy first."
    if (count < 2) return "Use a count of 2 or more."
    if (count > 100) return "Use a count of 100 or fewer."
    val step = if (!round) spacing else if (kotlin.math.abs(kotlin.math.abs(spacing) - 360) < 1e-9) spacing / count else spacing / (count - 1)
    for (k in 1 until count) {
        val map = HashMap<SketchPoint, SketchPoint>()
        copyPieces(items, flips = false) { p ->
            map.getOrPut(p) {
                if (round) {
                    val a = Math.toRadians(step * k)
                    pointNear(p.x * cos(a) - p.y * sin(a), p.x * sin(a) + p.y * cos(a))
                } else {
                    pointNear(p.x + if (alongV) 0.0 else step * k, p.y + if (alongV) step * k else 0.0)
                }
            }
        }
    }
    return null
}

/** Rounds the corner at [p] where two lines meet with an arc of radius [r]. */
/** Rounds the corner at [p]: two lines, or a line and an arc. */
fun Sketch.roundCorner(p: SketchPoint, r: Double): String? {
    val meeting = entities.filter { (it is SketchEntity.Line || it is SketchEntity.Arc) && p in it.ends }
    return if (meeting.size == 2 && meeting.all { it is SketchEntity.Line }) filletCorner(p, r)
    else if (meeting.size == 2 && meeting.count { it is SketchEntity.Line } == 1) filletLineArc(p, r)
    else "Tap a corner where two pieces (lines, or a line and an arc) meet."
}

/**
 * Rounds the corner where a line and an arc meet at [p] with radius [r]:
 * a new arc touching both, the line and arc shortened to it.
 */
fun Sketch.filletLineArc(p: SketchPoint, r: Double): String? {
    if (r <= 0) return "Use a radius above zero."
    val line = entities.filterIsInstance<SketchEntity.Line>().singleOrNull { p === it.start || p === it.end } ?: return "No line at that corner."
    val arc = entities.filterIsInstance<SketchEntity.Arc>().singleOrNull { p === it.start || p === it.end } ?: return "No arc at that corner."
    val a = if (line.start === p) line.end else line.start
    val la = hypot(a.x - p.x, a.y - p.y)
    if (la < 1e-9) return "That line has no length."
    val dx = (a.x - p.x) / la; val dy = (a.y - p.y) / la
    // The arc's direction leaving p (along its sweep).
    val c = arc.center; val R = arc.radius
    val rx = p.x - c.x; val ry = p.y - c.y
    val ccw = if (arc.start === p) 1.0 else -1.0 // start→end runs anticlockwise
    val tx = -ry / R * ccw; val ty = rx / R * ccw
    val cross = dx * ty - dy * tx
    if (kotlin.math.abs(cross) < 1e-3) return "The line and arc already meet smoothly; there's no corner to round."
    // Fillet centre: r from the line, on the arc's side, and R ± r from the arc's centre.
    val nx = -dy * kotlin.math.sign(cross); val ny = dx * kotlin.math.sign(cross)
    val probe = doubleArrayOf(p.x + (dx + tx) * 1e-3 * R, p.y + (dy + ty) * 1e-3 * R)
    val inside = hypot(probe[0] - c.x, probe[1] - c.y) < R
    val rr = if (inside) R - r else R + r
    if (rr <= 1e-9) return "That radius is too big for this arc."
    // Points q = p + n r + d s with |q - c| = rr.
    val ox = p.x + nx * r - c.x; val oy = p.y + ny * r - c.y
    val b = 2 * (ox * dx + oy * dy); val cc = ox * ox + oy * oy - rr * rr
    val disc = b * b - 4 * cc
    if (disc < 0) return "That radius is too big for these pieces."
    val sq = kotlin.math.sqrt(disc)
    val sOk = listOf((-b - sq) / 2, (-b + sq) / 2).filter { it > 1e-9 && it < la - 1e-9 }.minOrNull()
        ?: return "That radius is too big for these pieces."
    val ocx = p.x + nx * r + dx * sOk; val ocy = p.y + ny * r + dy * sOk
    val t1x = p.x + dx * sOk; val t1y = p.y + dy * sOk
    val ux = (ocx - c.x) / rr; val uy = (ocy - c.y) / rr
    val t2x = c.x + ux * R; val t2y = c.y + uy * R
    if (paramOf(arc, t2x, t2y) == null) return "That radius is too big for this arc."
    val t1 = addPoint(t1x, t1y); val t2 = addPoint(t2x, t2y); val oc = addPoint(ocx, ocy)
    val newLine = SketchEntity.Line(a, t1).also { it.construction = line.construction }
    entities += newLine
    for (k in constraints.filter { it.owner === line && (it.type == ConstraintType.Horizontal || it.type == ConstraintType.Vertical) }) {
        constraints += Constraint(k.type, newLine.start, newLine.end, owner = newLine)
    }
    val newArc = if (arc.start === p) SketchEntity.Arc(c, t2, arc.end, R) else SketchEntity.Arc(c, arc.start, t2, R)
    newArc.construction = arc.construction
    addArc(newArc)
    for (k in constraints.filter { it.owner === arc && it.type == ConstraintType.Radius }) {
        constraints += Constraint(ConstraintType.Radius, c, circle = newArc, value = k.value, owner = newArc)
    }
    val crossF = (t1.x - oc.x) * (t2.y - oc.y) - (t1.y - oc.y) * (t2.x - oc.x)
    val fillet = if (crossF > 0) SketchEntity.Arc(oc, t1, t2, r) else SketchEntity.Arc(oc, t2, t1, r)
    addArc(fillet)
    constraints += Constraint(ConstraintType.Tangent, newLine.start, newLine.end, circle = fillet, c = oc)
    constraints += Constraint(ConstraintType.Radius, oc, circle = fillet, value = r, owner = fillet)
    remove(listOf(line, arc))
    return null
}

fun Sketch.filletCorner(p: SketchPoint, r: Double): String? {
    if (r <= 0) return "Use a radius above zero."
    val lines = entities.filterIsInstance<SketchEntity.Line>().filter { it.start === p || it.end === p }
    if (lines.size != 2) return "Tap a corner where exactly two lines meet."
    val (l1, l2) = lines
    val a = if (l1.start === p) l1.end else l1.start
    val b = if (l2.start === p) l2.end else l2.start
    val la = hypot(a.x - p.x, a.y - p.y); val lb = hypot(b.x - p.x, b.y - p.y)
    val d1x = (a.x - p.x) / la; val d1y = (a.y - p.y) / la
    val d2x = (b.x - p.x) / lb; val d2y = (b.y - p.y) / lb
    val theta = kotlin.math.acos((d1x * d2x + d1y * d2y).coerceIn(-1.0, 1.0))
    if (theta < Math.toRadians(1.0) || theta > Math.toRadians(179.0)) return "Those lines are (almost) in line; there's no corner to round."
    val t = r / kotlin.math.tan(theta / 2)
    if (t >= la - 1e-6 || t >= lb - 1e-6) return "That radius is too big for these lines."
    val bx = d1x + d2x; val by = d1y + d2y
    val bl = hypot(bx, by)
    val dist = r / sin(theta / 2)
    val t1 = addPoint(p.x + d1x * t, p.y + d1y * t)
    val t2 = addPoint(p.x + d2x * t, p.y + d2y * t)
    val c = addPoint(p.x + bx / bl * dist, p.y + by / bl * dist)
    val n1 = SketchEntity.Line(a, t1).also { it.construction = l1.construction }
    val n2 = SketchEntity.Line(t2, b).also { it.construction = l2.construction }
    entities += n1; entities += n2
    for ((old, new) in listOf(l1 to n1, l2 to n2)) {
        for (k in constraints.filter { it.owner === old && (it.type == ConstraintType.Horizontal || it.type == ConstraintType.Vertical) }) {
            constraints += Constraint(k.type, new.start, new.end, owner = new)
        }
    }
    val cross = (t1.x - c.x) * (t2.y - c.y) - (t1.y - c.y) * (t2.x - c.x)
    val arc = if (cross > 0) SketchEntity.Arc(c, t1, t2, r) else SketchEntity.Arc(c, t2, t1, r)
    addArc(arc)
    constraints += Constraint(ConstraintType.Tangent, n1.start, n1.end, circle = arc, c = c)
    constraints += Constraint(ConstraintType.Tangent, n2.start, n2.end, circle = arc, c = c)
    constraints += Constraint(ConstraintType.Radius, c, circle = arc, value = r, owner = arc)
    remove(listOf(l1, l2))
    return null
}

/**
 * Adds geometry projected from the model (see NativeCore.project): fixed
 * in place, so it can be snapped to and used in closed shapes.
 */
fun Sketch.addProjected(items: DoubleArray, construction: Boolean = false): Int {
    val tol = 1e-4
    fun same(p: SketchPoint, x: Double, y: Double) = hypot(p.x - x, p.y - y) < tol
    fun fixed(x: Double, y: Double): SketchPoint =
        points.firstOrNull { it.fixed && same(it, x, y) } ?: SketchPoint(x, y, fixed = true).also { points += it }
    // Geometry already in the sketch is not added twice: a doubled line breaks
    // the closed shape it sits on (and the steps built from it).
    fun hasLine(x0: Double, y0: Double, x1: Double, y1: Double) = entities.any {
        it is SketchEntity.Line && ((same(it.start, x0, y0) && same(it.end, x1, y1)) || (same(it.start, x1, y1) && same(it.end, x0, y0)))
    }
    fun hasRound(cx: Double, cy: Double, r: Double, arc: Boolean, x0: Double = 0.0, y0: Double = 0.0, x1: Double = 0.0, y1: Double = 0.0) = entities.any {
        when {
            !arc && it is SketchEntity.Circle -> same(it.center, cx, cy) && abs(it.radius - r) < tol
            arc && it is SketchEntity.Arc -> same(it.center, cx, cy) && abs(it.radius - r) < tol &&
                ((same(it.start, x0, y0) && same(it.end, x1, y1)) || (same(it.start, x1, y1) && same(it.end, x0, y0)))
            else -> false
        }
    }
    var i = 0
    var added = 0
    while (i < items.size) {
        when (items[i].toInt()) {
            0 -> {
                if (i + 4 >= items.size) break
                val x0 = items[i + 1]; val y0 = items[i + 2]; val x1 = items[i + 3]; val y1 = items[i + 4]
                if (hypot(x1 - x0, y1 - y0) > tol && !hasLine(x0, y0, x1, y1)) {
                    entities += SketchEntity.Line(fixed(x0, y0), fixed(x1, y1)).also { it.construction = construction }
                    added++
                }
                i += 5
            }
            1 -> {
                if (i + 3 >= items.size) break
                if (items[i + 3] > tol && !hasRound(items[i + 1], items[i + 2], items[i + 3], arc = false)) {
                    val circle = SketchEntity.Circle(fixed(items[i + 1], items[i + 2]), items[i + 3]).also { it.construction = construction }
                    entities += circle
                    constraints += Constraint(ConstraintType.Radius, circle.center, circle = circle, value = circle.radius, internal = true)
                    added++
                }
                i += 4
            }
            2 -> {
                if (i + 6 >= items.size) break
                val c = circleThrough(items[i + 1], items[i + 2], items[i + 3], items[i + 4], items[i + 5], items[i + 6])
                if (c != null && !hasRound(c[0], c[1], c[2], arc = true, items[i + 1], items[i + 2], items[i + 5], items[i + 6])) {
                    val s0 = fixed(items[i + 1], items[i + 2]); val e0 = fixed(items[i + 5], items[i + 6])
                    val center = fixed(c[0], c[1])
                    val cross = (items[i + 5] - items[i + 1]) * (items[i + 4] - items[i + 2]) - (items[i + 6] - items[i + 2]) * (items[i + 3] - items[i + 1])
                    val arc = if (cross < 0) SketchEntity.Arc(center, s0, e0, c[2]) else SketchEntity.Arc(center, e0, s0, c[2])
                    arc.construction = construction
                    addArc(arc)
                    added++
                }
                i += 7
            }
            3 -> {
                if (i + 2 >= items.size) break
                if (points.none { same(it, items[i + 1], items[i + 2]) }) { fixed(items[i + 1], items[i + 2]); added++ }
                i += 3
            }
            else -> i = items.size
        }
    }
    return added
}

/**
 * An arc that leaves (px, py) in direction (tx, ty) and ends at (ex, ey):
 * [centre x, centre y, radius, +1 anticlockwise / -1 clockwise], or null
 * when the end lies straight ahead (no bend).
 */
fun tangentArc(px: Double, py: Double, tx0: Double, ty0: Double, ex: Double, ey: Double): DoubleArray? {
    val tl = hypot(tx0, ty0)
    if (tl < 1e-12) return null
    val tx = tx0 / tl; val ty = ty0 / tl
    val dx = ex - px; val dy = ey - py
    var nx = -ty; var ny = tx // left of the direction
    var dn = dx * nx + dy * ny
    val d2 = dx * dx + dy * dy
    if (d2 < 1e-12 || abs(dn) < 1e-6 * sqrt(d2)) return null
    val turn = if (dn > 0) 1.0 else -1.0
    if (dn < 0) { nx = -nx; ny = -ny; dn = -dn }
    val r = d2 / (2 * dn)
    return doubleArrayOf(px + nx * r, py + ny * r, r, turn)
}
