package app.styluscad.sketch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot

/** A closed outline in sketch coordinates. */
private sealed class Loop {
    abstract val area: Double
    abstract val sample: DoubleArray            // a point on the outline
    abstract fun contains(x: Double, y: Double): Boolean

    class Polygon(val pts: List<SketchPoint>) : Loop() {
        override val area: Double get() {
            var a = 0.0
            for (i in pts.indices) {
                val p = pts[i]; val q = pts[(i + 1) % pts.size]
                a += p.x * q.y - q.x * p.y
            }
            return abs(a) / 2
        }
        override val sample get() = doubleArrayOf(pts[0].x, pts[0].y)
        override fun contains(x: Double, y: Double): Boolean {
            var inside = false
            var j = pts.size - 1
            for (i in pts.indices) {
                val a = pts[i]; val b = pts[j]
                if ((a.y > y) != (b.y > y) && x < (b.x - a.x) * (y - a.y) / (b.y - a.y) + a.x) inside = !inside
                j = i
            }
            return inside
        }
    }

    class Circle(val c: SketchEntity.Circle) : Loop() {
        override val area get() = PI * c.radius * c.radius
        override val sample get() = doubleArrayOf(c.center.x + c.radius, c.center.y)
        override fun contains(x: Double, y: Double) = hypot(x - c.center.x, y - c.center.y) < c.radius
    }
}

/**
 * Closed shapes of a sketch as extrude profiles, in the layout of
 * scad::designExtrude (core.h). Circles, and lines that join up into simple
 * closed loops, count; loops inside loops become holes (and loops inside
 * those, islands again). Returns the data and the number of regions.
 */
fun Sketch.profileData(): Pair<DoubleArray, Int> {
    val loops = ArrayList<Loop>()
    entities.filterIsInstance<SketchEntity.Circle>().forEach { loops += Loop.Circle(it) }

    // Line loops: connected groups where every point joins exactly two lines.
    val lines = entities.filterIsInstance<SketchEntity.Line>()
    val byPoint = HashMap<SketchPoint, MutableList<SketchEntity.Line>>()
    for (l in lines) {
        byPoint.getOrPut(l.start) { mutableListOf() } += l
        byPoint.getOrPut(l.end) { mutableListOf() } += l
    }
    val used = HashSet<SketchEntity.Line>()
    for (first in lines) {
        if (first in used) continue
        // Walk the group this line belongs to.
        val group = HashSet<SketchEntity.Line>()
        val stack = ArrayDeque(listOf(first))
        while (stack.isNotEmpty()) {
            val l = stack.removeLast()
            if (!group.add(l)) continue
            for (p in listOf(l.start, l.end)) byPoint[p]?.forEach { if (it !in group) stack.addLast(it) }
        }
        used += group
        val groupPoints = group.flatMap { listOf(it.start, it.end) }.toSet()
        if (group.size < 3 || groupPoints.any { p -> byPoint.getValue(p).count { it in group } != 2 }) continue

        // Trace the loop in order.
        val order = ArrayList<SketchPoint>()
        var prevLine = first
        var point = first.start
        repeat(group.size) {
            order += point
            val nextPoint = if (prevLine.start === point) prevLine.end else prevLine.start
            point = nextPoint
            prevLine = byPoint.getValue(point).first { it !== prevLine && it in group }
        }
        loops += Loop.Polygon(order)
    }

    // Nesting: how many loops contain each one.
    fun inside(a: Loop, b: Loop) = a !== b && a.area < b.area && b.contains(a.sample[0], a.sample[1])
    val depth = loops.associateWith { a -> loops.count { b -> inside(a, b) } }
    val data = ArrayList<Double>()
    val outers = loops.filter { depth.getValue(it) % 2 == 0 }
    data += outers.size.toDouble()
    for (outer in outers) {
        val holes = loops.filter { h ->
            depth.getValue(h) == depth.getValue(outer) + 1 && inside(h, outer)
        }
        data += (1 + holes.size).toDouble()
        for (loop in listOf(outer) + holes) {
            when (loop) {
                is Loop.Polygon -> {
                    data += 0.0
                    data += loop.pts.size.toDouble()
                    loop.pts.forEach { data += it.x; data += it.y }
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
