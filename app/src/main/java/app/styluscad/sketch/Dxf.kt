package app.styluscad.sketch

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * DXF, the open 2D drawing format (AutoCAD's exchange format, read by laser
 * cutters, CNC software, Fusion, FreeCAD, Inkscape…).
 *
 * Import reads LINE, CIRCLE, ARC, LWPOLYLINE and POLYLINE (with bulges as
 * arcs) and SPLINE (through its fit points, else its control points) into a
 * sketch, in mm. Export writes a sketch as R12 DXF in mm.
 */
object Dxf {
    /** What an import brought in: pieces added, and anything worth telling the user. */
    data class Result(val added: Int, val skipped: Map<String, Int>, val unitNote: String?)

    private class Pair2(val code: Int, val value: String)

    private fun pairs(text: String): List<Pair2> {
        val lines = text.lines()
        val out = ArrayList<Pair2>(lines.size / 2)
        var i = 0
        while (i + 1 < lines.size) {
            val code = lines[i].trim().toIntOrNull()
            if (code == null) { i++; continue }
            out += Pair2(code, lines[i + 1].trim())
            i += 2
        }
        return out
    }

    /** mm per drawing unit from $INSUNITS (unitless counts as mm). */
    private fun unitScale(p: List<Pair2>): Pair<Double, String?> {
        val at = p.indexOfFirst { it.code == 9 && it.value == "\$INSUNITS" }
        val u = if (at >= 0) p.getOrNull(at + 1)?.value?.toIntOrNull() ?: 0 else 0
        return when (u) {
            1 -> 25.4 to "inches"
            2 -> 304.8 to "feet"
            5 -> 10.0 to "centimetres"
            6 -> 1000.0 to "metres"
            8 -> 0.0000254 to "microinches"
            9 -> 0.0254 to "mils"
            else -> 1.0 to null
        }
    }

    fun import(sketch: Sketch, text: String): Result {
        val p = pairs(text)
        val (scale, unitName) = unitScale(p)
        val start = p.indexOfFirst { it.code == 2 && it.value == "ENTITIES" }
        if (start < 0) return Result(0, emptyMap(), null)
        val skipped = HashMap<String, Int>()
        var added = 0
        // Ends that land on the same place become one point, so outlines join up.
        fun point(x: Double, y: Double): SketchPoint {
            val sx = x * scale; val sy = y * scale
            return sketch.points.firstOrNull { hypot(it.x - sx, it.y - sy) < 1e-4 } ?: sketch.addPoint(sx, sy)
        }
        fun line(a: SketchPoint, b: SketchPoint) { if (a !== b) { sketch.entities += SketchEntity.Line(a, b); added++ } }
        fun arc(cx: Double, cy: Double, r: Double, a0: Double, a1: Double) {
            if (r <= 0) return
            val s = point(cx + r * cos(a0), cy + r * sin(a0)); val e = point(cx + r * cos(a1), cy + r * sin(a1))
            if (s === e) { sketch.entities += SketchEntity.Circle(point(cx, cy), r * scale); added++; return }
            sketch.addArc(SketchEntity.Arc(point(cx, cy), s, e, r * scale)); added++
        }
        /** A polyline segment from (x1,y1) to (x2,y2) with DXF bulge b (0 = straight). */
        fun segment(x1: Double, y1: Double, x2: Double, y2: Double, b: Double) {
            if (abs(b) < 1e-9) { line(point(x1, y1), point(x2, y2)); return }
            val s = (1 / b - b) / 2
            val cx = (x1 + x2) / 2 - s * (y2 - y1) / 2
            val cy = (y1 + y2) / 2 + s * (x2 - x1) / 2
            val r = hypot(x1 - cx, y1 - cy)
            val a1 = kotlin.math.atan2(y1 - cy, x1 - cx); val a2 = kotlin.math.atan2(y2 - cy, x2 - cx)
            if (b > 0) arc(cx, cy, r, a1, a2) else arc(cx, cy, r, a2, a1)
        }

        var i = start + 1
        while (i < p.size) {
            if (p[i].code != 0) { i++; continue }
            val type = p[i].value
            if (type == "ENDSEC" || type == "EOF") break
            // This entity's group codes, up to the next 0.
            var j = i + 1
            while (j < p.size && p[j].code != 0) j++
            val g = p.subList(i + 1, j)
            fun d(code: Int) = g.firstOrNull { it.code == code }?.value?.toDoubleOrNull() ?: 0.0
            fun all(code: Int) = g.filter { it.code == code }.mapNotNull { it.value.toDoubleOrNull() }
            when (type) {
                "LINE" -> line(point(d(10), d(20)), point(d(11), d(21)))
                "CIRCLE" -> if (d(40) > 0) { sketch.entities += SketchEntity.Circle(point(d(10), d(20)), d(40) * scale); added++ }
                "ARC" -> arc(d(10), d(20), d(40), d(50) * PI / 180, d(51) * PI / 180)
                "LWPOLYLINE" -> {
                    val closed = (d(70).toInt() and 1) != 0
                    // Vertices in order, each with the bulge that follows it.
                    val verts = ArrayList<DoubleArray>()
                    for (k in g.indices) when (g[k].code) {
                        10 -> verts += doubleArrayOf(g[k].value.toDouble(), 0.0, 0.0)
                        20 -> verts.lastOrNull()?.set(1, g[k].value.toDouble())
                        42 -> verts.lastOrNull()?.set(2, g[k].value.toDouble())
                    }
                    for (k in 0 until verts.size - 1) segment(verts[k][0], verts[k][1], verts[k + 1][0], verts[k + 1][1], verts[k][2])
                    if (closed && verts.size > 2) segment(verts.last()[0], verts.last()[1], verts[0][0], verts[0][1], verts.last()[2])
                }
                "POLYLINE" -> {
                    val closed = (d(70).toInt() and 1) != 0
                    val verts = ArrayList<DoubleArray>()
                    var k = j
                    while (k < p.size && !(p[k].code == 0 && p[k].value == "SEQEND")) {
                        if (p[k].code == 0 && p[k].value == "VERTEX") {
                            var m = k + 1
                            val v = doubleArrayOf(0.0, 0.0, 0.0)
                            while (m < p.size && p[m].code != 0) {
                                when (p[m].code) { 10 -> v[0] = p[m].value.toDouble(); 20 -> v[1] = p[m].value.toDouble(); 42 -> v[2] = p[m].value.toDouble() }
                                m++
                            }
                            verts += v; k = m
                        } else k++
                    }
                    for (q in 0 until verts.size - 1) segment(verts[q][0], verts[q][1], verts[q + 1][0], verts[q + 1][1], verts[q][2])
                    if (closed && verts.size > 2) segment(verts.last()[0], verts.last()[1], verts[0][0], verts[0][1], verts.last()[2])
                    j = k + 1
                }
                "SPLINE" -> {
                    // Through the fit points when there are any, otherwise near the control points.
                    val fx = all(11); val fy = all(21)
                    val xs = if (fx.size >= 2) fx else all(10)
                    val ys = if (fx.size >= 2) fy else all(20)
                    val n = minOf(xs.size, ys.size)
                    if (n >= 2) {
                        val closed = (d(70).toInt() and 1) != 0
                        val pts = (0 until n).map { point(xs[it], ys[it]) }.toMutableList()
                        if (closed && pts.first() !== pts.last()) pts += pts.first()
                        if (pts.size == 2) line(pts[0], pts[1]) else { sketch.entities += SketchEntity.Spline(pts); added++ }
                    }
                }
                else -> skipped[type] = (skipped[type] ?: 0) + 1
            }
            i = j
        }
        return Result(added, skipped, unitName)
    }

    /** The sketch as R12 DXF in mm (helper lines on a CONSTRUCTION layer, splines as polylines). */
    fun export(sketch: Sketch): String {
        val b = StringBuilder()
        fun pair(code: Int, value: Any) { b.append(code).append('\n').append(value).append('\n') }
        fun num(v: Double) = String.format(java.util.Locale.ROOT, "%.6f", v)
        pair(0, "SECTION"); pair(2, "HEADER")
        pair(9, "\$ACADVER"); pair(1, "AC1009")
        pair(9, "\$INSUNITS"); pair(70, 4)
        pair(0, "ENDSEC")
        pair(0, "SECTION"); pair(2, "ENTITIES")
        for (e in sketch.entities) {
            val layer = if (e.construction) "CONSTRUCTION" else "0"
            when (e) {
                is SketchEntity.Line -> {
                    pair(0, "LINE"); pair(8, layer)
                    pair(10, num(e.start.x)); pair(20, num(e.start.y)); pair(30, num(0.0))
                    pair(11, num(e.end.x)); pair(21, num(e.end.y)); pair(31, num(0.0))
                }
                is SketchEntity.Circle -> {
                    pair(0, "CIRCLE"); pair(8, layer)
                    pair(10, num(e.center.x)); pair(20, num(e.center.y)); pair(30, num(0.0)); pair(40, num(e.radius))
                }
                is SketchEntity.Arc -> {
                    val a0 = Math.toDegrees(e.startAngle)
                    pair(0, "ARC"); pair(8, layer)
                    pair(10, num(e.center.x)); pair(20, num(e.center.y)); pair(30, num(0.0)); pair(40, num(e.radius))
                    pair(50, num(a0)); pair(51, num(a0 + Math.toDegrees(e.sweep)))
                }
                is SketchEntity.Spline -> {
                    pair(0, "POLYLINE"); pair(8, layer); pair(66, 1); pair(70, 0)
                    for (q in e.sample(16)) { pair(0, "VERTEX"); pair(8, layer); pair(10, num(q[0])); pair(20, num(q[1])); pair(30, num(0.0)) }
                    pair(0, "SEQEND"); pair(8, layer)
                }
            }
        }
        pair(0, "ENDSEC"); pair(0, "EOF")
        return b.toString()
    }
}

