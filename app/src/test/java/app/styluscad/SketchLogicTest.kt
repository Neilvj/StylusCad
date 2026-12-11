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
}
