package app.styluscad.sketch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/** A closed outline in sketch coordinates. */
private sealed class Loop {
    /** The outline as a polygon (arcs sampled), for area and inside tests. */
    abstract val outline: List<DoubleArray>
    val area: Double by lazy {
        var a = 0.0
        val pts = outline
        for (i in pts.indices) {
            val p = pts[i]; val q = pts[(i + 1) % pts.size]
            a += p[0] * q[1] - q[0] * p[1]
        }
        abs(a) / 2
    }
    val sample get() = outline[0]
    open fun contains(x: Double, y: Double): Boolean {
        val pts = outline
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val a = pts[i]; val b = pts[j]
            if ((a[1] > y) != (b[1] > y) && x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]) inside = !inside
            j = i
        }
        return inside
    }

    /** One step along a path: a line or an arc, walked from [from] to [to]. */
    class Step(val entity: SketchEntity, val from: SketchPoint, val to: SketchPoint)

    class Path(val steps: List<Step>) : Loop() {
        override val outline: List<DoubleArray> by lazy {
            val pts = ArrayList<DoubleArray>()
            for (s in steps) {
                pts += doubleArrayOf(s.from.x, s.from.y)
                val e = s.entity
                if (e is SketchEntity.Arc) {
                    val forward = s.from === e.start
                    for (k in 1 until 16) {
                        val t = k / 16.0
                        pts += e.pointAt(if (forward) t else 1 - t)
                    }
                } else if (e is SketchEntity.Spline) {
                    val along = e.sample()
                    val inner = along.subList(1, along.size - 1)
                    pts += if (s.from === e.points.first()) inner else inner.asReversed()
                }
            }
            pts
        }
    }

    class Circle(val c: SketchEntity.Circle) : Loop() {
        override val outline: List<DoubleArray> by lazy {
            (0 until 48).map { i ->
                val a = 2 * PI * i / 48
                doubleArrayOf(c.center.x + c.radius * kotlin.math.cos(a), c.center.y + c.radius * kotlin.math.sin(a))
            }
        }
        override fun contains(x: Double, y: Double) = hypot(x - c.center.x, y - c.center.y) < c.radius
    }
}

/** Every closed outline of the sketch (circles and joined lines/arcs). */
private fun Sketch.loops(): List<Loop> {
    val loops = ArrayList<Loop>()
    // Construction geometry never makes a shape.
    entities.filterIsInstance<SketchEntity.Circle>().filter { !it.construction }.forEach { loops += Loop.Circle(it) }

    // Loops of lines and arcs: connected groups where every spot joins exactly
    // two of them. Ends on the same spot count as joined even as separate points.
    val edges = entities.filter { (it is SketchEntity.Line || it is SketchEntity.Arc || it is SketchEntity.Spline) && !it.construction }
    val canon = HashMap<SketchPoint, SketchPoint>()
    val reps = ArrayList<SketchPoint>()
    for (x in edges) for (p in x.ends) if (p !in canon) {
        canon[p] = reps.firstOrNull { hypot(it.x - p.x, it.y - p.y) < 1e-6 } ?: p.also { reps += it }
    }
    fun spot(p: SketchPoint) = canon.getValue(p)
    val byPoint = HashMap<SketchPoint, MutableList<SketchEntity>>()
    for (e in edges) for (p in e.ends) byPoint.getOrPut(spot(p)) { mutableListOf() } += e
    val used = HashSet<SketchEntity>()
    for (first in edges) {
        if (first in used) continue
        val group = HashSet<SketchEntity>()
        val stack = ArrayDeque(listOf(first))
        while (stack.isNotEmpty()) {
            val e = stack.removeLast()
            if (!group.add(e)) continue
            for (p in e.ends) byPoint[spot(p)]?.forEach { if (it !in group) stack.addLast(it) }
        }
        used += group
        val groupSpots = group.flatMap { it.ends }.map(::spot).toSet()
        if (groupSpots.any { p -> byPoint.getValue(p).count { it in group } != 2 }) continue
        // Two arcs (or an arc and a line) can close a loop; a lone line can't.
        // A lone spline closed on itself is a shape too.
        val selfClosed = group.size == 1 && (group.first() as? SketchEntity.Spline)?.closed == true
        if (!selfClosed && (group.size < 2 || (group.size == 2 && group.all { it is SketchEntity.Line }))) continue

        // Trace the loop in order, with each entity's own end points.
        val steps = ArrayList<Loop.Step>()
        var current = first
        var at = first.ends[0]
        repeat(group.size) {
            val from = if (spot(current.ends[0]) === spot(at)) current.ends[0] else current.ends[1]
            val to = if (from === current.ends[0]) current.ends[1] else current.ends[0]
            steps += Loop.Step(current, from, to)
            at = to
            current = byPoint.getValue(spot(at)).firstOrNull { it !== current && it in group } ?: current
        }
        loops += Loop.Path(steps)
    }
    return loops
}

/** Outlines of the closed shapes (sketch u, v), for shading them; fill even-odd so holes stay open. */
fun Sketch.closedOutlines(): List<List<DoubleArray>> = loops().map { it.outline }

/**
 * Closed shapes of a sketch as extrude profiles, in the layout of
 * scad::designExtrude (core.h). Loops inside loops become holes (and loops
 * inside those, islands again). Returns the data and the number of regions.
 */
fun Sketch.profileData(): Pair<DoubleArray, Int> {
    val loops = loops()

    // Nesting: how many loops contain each one.
    fun inside(a: Loop, b: Loop) = a !== b && a.area < b.area && b.contains(a.sample[0], a.sample[1])
    val depth = loops.associateWith { a -> loops.count { b -> inside(a, b) } }
    val data = ArrayList<Double>()
    val outers = loops.filter { depth.getValue(it) % 2 == 0 }
    data += outers.size.toDouble()
    for (outer in outers) {
        val holes = loops.filter { h -> depth.getValue(h) == depth.getValue(outer) + 1 && inside(h, outer) }
        data += (1 + holes.size).toDouble()
        for (loop in listOf(outer) + holes) {
            when (loop) {
                is Loop.Path -> {
                    data += 2.0
                    data += loop.steps.sumOf { st -> (st.entity as? SketchEntity.Spline)?.let { it.points.size - 1 } ?: 1 }.toDouble()
                    data += loop.steps[0].from.x; data += loop.steps[0].from.y
                    for (s in loop.steps) {
                        val e = s.entity
                        if (e is SketchEntity.Arc) {
                            val mid = e.pointAt(0.5)
                            data += 1.0; data += mid[0]; data += mid[1]
                            data += s.to.x; data += s.to.y
                        } else if (e is SketchEntity.Spline) {
                            // Kind 2: cubic piece (control 1, control 2, end), walked in the loop's direction.
                            val forward = s.from === e.points.first()
                            val pieces = if (forward) e.beziers() else e.beziers().asReversed()
                            for (b in pieces) {
                                if (forward) { data += 2.0; data += b[2]; data += b[3]; data += b[4]; data += b[5]; data += b[6]; data += b[7] }
                                else { data += 2.0; data += b[4]; data += b[5]; data += b[2]; data += b[3]; data += b[0]; data += b[1] }
                            }
                        } else {
                            data += 0.0
                            data += s.to.x; data += s.to.y
                        }
                    }
                }
                is Loop.Circle -> {
                    data += 1.0
                    data += loop.c.center.x; data += loop.c.center.y; data += loop.c.radius
                }
            }
        }
    }
    return data.toDoubleArray() to outers.size
}

/**
 * Loose ends that keep a shape from closing: spots where only one piece of
 * a chain of two or more ends (construction geometry ignored). Shown so it's
 * clear why a shape won't shade or extrude.
 */
fun Sketch.openEnds(): List<DoubleArray> {
    val edges = entities.filter { (it is SketchEntity.Line || it is SketchEntity.Arc || (it is SketchEntity.Spline && !it.closed)) && !it.construction }
    if (edges.isEmpty()) return emptyList()
    // Spots by position, so ends on the same place count as joined.
    val reps = ArrayList<SketchPoint>()
    fun spot(p: SketchPoint) = reps.firstOrNull { hypot(it.x - p.x, it.y - p.y) < 1e-6 } ?: p.also { reps += it }
    val byPoint = HashMap<SketchPoint, MutableList<SketchEntity>>()
    for (e in edges) for (p in e.ends) byPoint.getOrPut(spot(p)) { mutableListOf() } += e
    // Chain sizes, to leave single lines alone.
    val chainSize = HashMap<SketchEntity, Int>()
    for (first in edges) {
        if (first in chainSize) continue
        val group = HashSet<SketchEntity>()
        val stack = ArrayDeque(listOf(first))
        while (stack.isNotEmpty()) {
            val e = stack.removeLast()
            if (!group.add(e)) continue
            for (p in e.ends) byPoint[spot(p)]?.forEach { if (it !in group) stack.addLast(it) }
        }
        for (e in group) chainSize[e] = group.size
    }
    return byPoint.filter { (_, list) -> list.size == 1 && chainSize.getValue(list[0]) >= 2 }.keys.map { doubleArrayOf(it.x, it.y) }
}

/**
 * A path for Sweep: the chain of pieces joined to [e], as [start u, start v,
 * segment count, segments...] with segment kinds 0 line, 1 arc through mid, 2 cubic.
 */
fun Sketch.pathData(e: SketchEntity): DoubleArray? {
    if (e is SketchEntity.Circle) return null
    val (steps, _) = chainOf(e)
    if (steps.isEmpty()) return null
    val data = ArrayList<Double>()
    val start = steps.first().second
    data += start.x; data += start.y
    val countAt = data.size; data += 0.0
    var count = 0
    for ((piece, from, to) in steps) when (piece) {
        is SketchEntity.Arc -> {
            val m = piece.pointAt(0.5)
            data += 1.0; data += m[0]; data += m[1]; data += to.x; data += to.y; count++
        }
        is SketchEntity.Spline -> {
            val forward = from === piece.points.first()
            val pieces = if (forward) piece.beziers() else piece.beziers().asReversed()
            for (b in pieces) {
                if (forward) { data += 2.0; data += b[2]; data += b[3]; data += b[4]; data += b[5]; data += b[6]; data += b[7] }
                else { data += 2.0; data += b[4]; data += b[5]; data += b[2]; data += b[3]; data += b[0]; data += b[1] }
                count++
            }
        }
        else -> { data += 0.0; data += to.x; data += to.y; count++ }
    }
    data[countAt] = count.toDouble()
    return data.toDoubleArray()
}
