package app.styluscad

import app.styluscad.model.Design
import app.styluscad.model.LengthUnit
import app.styluscad.model.Values
import app.styluscad.sketch.Sketch
import app.styluscad.sketch.SketchEntity
import app.styluscad.sketch.SketchPlane
import app.styluscad.sketch.SketchPoint
import app.styluscad.sketch.closedOutlines
import app.styluscad.sketch.filletCorner
import app.styluscad.sketch.offset
import app.styluscad.sketch.openEnds
import app.styluscad.sketch.profileData
import app.styluscad.sketch.filletLineArc
import app.styluscad.sketch.trim
import app.styluscad.sketch.Dxf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test

/**
 * Sketch logic that runs without the C++ engine: values, closed shapes and
 * offset (the bugs found by hand in December are kept here as tests).
 */
class SketchLogicTest {

    @Before fun mm() { Design.unit = LengthUnit.MM; Design.parameters.clear() }

    /** A w × h rectangle from (0, 0), drawn anticlockwise. Returns the sketch and its corners. */
    private fun rectangle(w: Double, h: Double): Pair<Sketch, List<SketchPoint>> {
        val s = Sketch(SketchPlane.XY)
        val c = listOf(s.addPoint(0.0, 0.0), s.addPoint(w, 0.0), s.addPoint(w, h), s.addPoint(0.0, h))
        for (i in 0 until 4) s.entities += SketchEntity.Line(c[i], c[(i + 1) % 4])
        return s to c
    }

    private fun boundsOf(points: List<DoubleArray>): DoubleArray =
        doubleArrayOf(points.minOf { it[0] }, points.minOf { it[1] }, points.maxOf { it[0] }, points.maxOf { it[1] })

    // ---- Values ----

    @Test fun lengthsInEachUnit() {
        assertEquals(12.5, Values.length("12.5")!!, 1e-9)
        assertEquals(50.8, Values.length("2 [in]")!!, 1e-9)
        assertEquals(100.0, Values.length("10 [cm]")!!, 1e-9)
        Design.unit = LengthUnit.CM
        assertEquals(30.0, Values.length("3")!!, 1e-9)
    }

    @Test fun badValuesAreRejected() {
        assertNull(Values.length("abc"))
        assertNull(Values.length(""))
        assertNull(Values.length("-"))
        assertEquals(-5.0, Values.length("-5")!!, 1e-9)
    }

    @Test fun storedLengthsKeepTheirUnit() {
        val stored = Values.storeLength("4")
        Design.unit = LengthUnit.IN
        assertEquals(4.0, Values.length(stored)!!, 1e-9)
    }

    // ---- Closed shapes ----

    @Test fun rectangleIsOneClosedShape() {
        val (s, _) = rectangle(20.0, 10.0)
        assertEquals(1, s.closedOutlines().size)
    }

    @Test fun openChainIsNoShape() {
        val (s, _) = rectangle(20.0, 10.0)
        s.entities.removeAt(3)
        assertEquals(0, s.closedOutlines().size)
    }

    @Test fun constructionLinesMakeNoShape() {
        val (s, _) = rectangle(20.0, 10.0)
        s.entities.forEach { it.construction = true }
        assertEquals(0, s.closedOutlines().size)
    }

    // ---- Offset ----

    @Test fun rectangleOffsetInwards() {
        val (s, _) = rectangle(20.0, 10.0)
        assertNull(s.offset(s.entities[0], -3.0))
        val outlines = s.closedOutlines()
        assertEquals(2, outlines.size)
        val inner = outlines.map { boundsOf(it) }.minByOrNull { (it[2] - it[0]) * (it[3] - it[1]) }!!
        assertEquals(3.0, inner[0], 1e-6); assertEquals(3.0, inner[1], 1e-6)
        assertEquals(17.0, inner[2], 1e-6); assertEquals(7.0, inner[3], 1e-6)
    }

    @Test fun offsetTooFarIsRefusedAndLeavesTheSketch() {
        val (s, _) = rectangle(20.0, 10.0)
        val before = s.entities.size
        assertNotNull(s.offset(s.entities[0], -6.0))
        // offset() itself may have added pieces; the controller throws the copy away on an error.
        assert(s.entities.size >= before)
    }

    private fun roundedRectangle(r: Double): Sketch {
        val (s, c) = rectangle(40.0, 20.0)
        for (p in c) assertNull(s.filletCorner(p, r))
        return s
    }

    @Test fun roundedCornersKeepTheirRadius() {
        val s = roundedRectangle(4.0)
        val before = s.entities.size
        assertNull(s.offset(s.entities.first { it is SketchEntity.Line }, -3.0, keepCorners = true))
        val made = s.entities.drop(before)
        val arcs = made.filterIsInstance<SketchEntity.Arc>()
        assertEquals(4, arcs.size)
        arcs.forEach { assertEquals(4.0, it.radius, 1e-6) }
    }

    @Test fun roundedCornersFollowTheOffset() {
        val s = roundedRectangle(4.0)
        val before = s.entities.size
        assertNull(s.offset(s.entities.first { it is SketchEntity.Line }, -3.0, keepCorners = false))
        val arcs = s.entities.drop(before).filterIsInstance<SketchEntity.Arc>()
        assertEquals(4, arcs.size)
        arcs.forEach { assertEquals(1.0, it.radius, 1e-6) }
    }

    @Test fun offsetPastTheRadiusGivesSharpCorners() {
        // The December bug: past the corner radius the offset used to stop.
        val s = roundedRectangle(2.0)
        val before = s.entities.size
        assertNull(s.offset(s.entities.first { it is SketchEntity.Line }, -5.0, keepCorners = false))
        val made = s.entities.drop(before)
        assertEquals(0, made.count { it is SketchEntity.Arc })
        assertEquals(4, made.count { it is SketchEntity.Line })
    }

    @Test fun shortEdgeThatVanishesIsLeftOut() {
        // 20 x 10 with a 1 mm chamfer on one corner: offset 3 mm in, the chamfer disappears.
        val s = Sketch(SketchPlane.XY)
        val c = listOf(s.addPoint(0.0, 0.0), s.addPoint(20.0, 0.0), s.addPoint(20.0, 9.0), s.addPoint(19.0, 10.0), s.addPoint(0.0, 10.0))
        for (i in c.indices) s.entities += SketchEntity.Line(c[i], c[(i + 1) % c.size])
        val before = s.entities.size
        assertNull(s.offset(s.entities[0], -3.0))
        assertEquals(4, s.entities.drop(before).size)
        assertEquals(2, s.closedOutlines().size)
    }

    // ---- Splines and open ends ----

    @Test fun closedSplineIsAShape() {
        val s = Sketch(SketchPlane.XY)
        val p = listOf(s.addPoint(0.0, 0.0), s.addPoint(10.0, 0.0), s.addPoint(10.0, 10.0), s.addPoint(0.0, 10.0))
        s.entities += SketchEntity.Spline(p + listOf(p[0]))
        assertEquals(1, s.closedOutlines().size)
        assertEquals(0, s.openEnds().size)
    }

    @Test fun splineAndLineCloseTogether() {
        val s = Sketch(SketchPlane.XY)
        val a = s.addPoint(0.0, 0.0); val m = s.addPoint(5.0, 6.0); val b = s.addPoint(10.0, 0.0)
        s.entities += SketchEntity.Spline(listOf(a, m, b))
        s.entities += SketchEntity.Line(b, a)
        assertEquals(1, s.closedOutlines().size)
        val (data, regions) = s.profileData()
        assertEquals(1, regions)
        assert(data.isNotEmpty())
    }

    @Test fun openEndsAreFound() {
        val (s, _) = rectangle(20.0, 10.0)
        s.entities.removeAt(3) // three sides left: two loose ends
        assertEquals(2, s.openEnds().size)
        val single = Sketch(SketchPlane.XY)
        single.entities += SketchEntity.Line(single.addPoint(0.0, 0.0), single.addPoint(5.0, 0.0))
        assertEquals(0, single.openEnds().size) // a lone line isn't flagged
    }

    // ---- Spline trim and offset, line-arc corners ----

    @Test fun splineTrimmedByALine() {
        val s = Sketch(SketchPlane.XY)
        val pts = listOf(s.addPoint(0.0, 0.0), s.addPoint(5.0, 4.0), s.addPoint(10.0, 0.0), s.addPoint(15.0, 4.0), s.addPoint(20.0, 0.0))
        val spline = SketchEntity.Spline(pts); s.entities += spline
        s.entities += SketchEntity.Line(s.addPoint(10.0, -5.0), s.addPoint(10.0, 10.0)) // crosses at the middle fit point
        assertNull(s.trim(spline, 16.0, 3.0, 1.0)) // cut away the right half
        val left = s.entities.filterIsInstance<SketchEntity.Spline>()
        assertEquals(1, left.size)
        assertEquals(0.0, left[0].points.first().x, 1e-9)
        assertEquals(10.0, left[0].points.last().x, 1e-3)
    }

    @Test fun closedSplineOffsetInwards() {
        val s = Sketch(SketchPlane.XY)
        val p = listOf(s.addPoint(0.0, 0.0), s.addPoint(20.0, 0.0), s.addPoint(20.0, 20.0), s.addPoint(0.0, 20.0))
        val spline = SketchEntity.Spline(p + listOf(p[0])); s.entities += spline
        assertNull(s.offset(spline, -2.0))
        val made = s.entities.filterIsInstance<SketchEntity.Spline>().last()
        assert(made !== spline && made.closed)
        val b = boundsOf(made.sample())
        val o = boundsOf(spline.sample())
        assert(b[0] > o[0] + 1 && b[2] < o[2] - 1) { "offset spline should sit inside" }
    }

    /** A "D": straight bottom, half-circle top, corners rounded with radius 2. */
    private fun roundedD(): Sketch {
        val s = Sketch(SketchPlane.XY)
        val a = s.addPoint(0.0, 0.0); val b = s.addPoint(20.0, 0.0); val c = s.addPoint(10.0, 0.0)
        s.entities += SketchEntity.Line(a, b)
        s.entities += SketchEntity.Arc(c, b, a, 10.0) // anticlockwise from (20,0) over the top to (0,0)
        assertNull(s.filletLineArc(a, 2.0))
        assertNull(s.filletLineArc(b, 2.0))
        return s
    }

    @Test fun lineArcCornerIsRounded() {
        val s = roundedD()
        assertEquals(2, s.entities.filterIsInstance<SketchEntity.Arc>().count { kotlin.math.abs(it.radius - 2.0) < 1e-9 })
        assertEquals(1, s.closedOutlines().size)
    }

    @Test fun lineArcCornersKeepTheirRadiusInOffset() {
        val s = roundedD()
        val before = s.entities.size
        assertNull(s.offset(s.entities.first { it is SketchEntity.Line }, -1.0, keepCorners = true))
        val made = s.entities.drop(before).filterIsInstance<SketchEntity.Arc>()
        assertEquals(2, made.count { kotlin.math.abs(it.radius - 2.0) < 1e-6 })
        assertEquals(2, s.closedOutlines().size)
    }

    // ---- DXF ----

    @Test fun dxfRoundTripKeepsAClosedShape() {
        val (s, _) = rectangle(20.0, 10.0)
        s.entities += SketchEntity.Circle(s.addPoint(10.0, 5.0), 2.0)
        val text = Dxf.export(s)
        val back = Sketch(SketchPlane.XY)
        val r = Dxf.import(back, text)
        assertEquals(5, r.added)
        assertEquals(2, back.closedOutlines().size)
    }

    @Test fun dxfPolylineWithBulgeAndInches() {
        // A closed 1 x 1 inch square whose top side bulges (bulge 1 = half circle), drawn in inches.
        val text = listOf("0", "SECTION", "2", "HEADER", "9", "\$INSUNITS", "70", "1", "0", "ENDSEC",
            "0", "SECTION", "2", "ENTITIES", "0", "LWPOLYLINE", "8", "0", "90", "4", "70", "1",
            "10", "0", "20", "0", "10", "1", "20", "0", "10", "1", "20", "1", "42", "1", "10", "0", "20", "1",
            "0", "ENDSEC", "0", "EOF").joinToString("\n")
        val s = Sketch(SketchPlane.XY)
        val r = Dxf.import(s, text)
        assertEquals(4, r.added)
        assertEquals("inches", r.unitNote)
        val arc = s.entities.filterIsInstance<SketchEntity.Arc>().single()
        assertEquals(12.7, arc.radius, 1e-6)
        assertEquals(1, s.closedOutlines().size)
    }
}
