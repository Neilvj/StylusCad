package app.styluscad

/** Kotlin side of the JNI bridge (app/src/main/cpp/jni_bridge.cpp). */
object NativeCore {

    data class Check(val name: String, val passed: Boolean, val message: String)

    /** Loads the native libraries. Returns an error text, or null when all loaded. */
    fun load(): String? = try {
        System.loadLibrary("scadjni")
        null
    } catch (e: UnsatisfiedLinkError) {
        e.message ?: "UnsatisfiedLinkError"
    }

    /** Leaves a marker file if the C++ side crashes (read by CrashLog next start). */
    external fun installCrashMarker(path: String)
    external fun occtVersion(): String
    external fun checkSolidModelling(): String
    external fun checkMeshing(): String
    external fun checkSketchSolver(): String

    // ---- The model on screen (call from a worker thread) ----

    /** Makes the built-in test bracket the design (a solid). */
    external fun loadTestPart()

    /** Empty design. */
    external fun newDesign()

    /** Shows the last committed design again (after a preview). */
    external fun showCommittedDesign()

    /** Steps the design back one change. False when there's nothing to undo. */
    external fun undoDesign(): Boolean
    /** A point in the engine's undo history; [undoTo] goes back to it (0 nothing to do, 1 done, -1 too far back). */
    external fun undoMark(): Long
    external fun undoTo(mark: Long): Int

    /**
     * Extrudes sketch profiles (layout in core.h). operation: 0 new body,
     * 1 join, 2 cut. startOffset (mm) moves the start off the sketch plane.
     * commit = false shows a preview only.
     * Returns "" on success, otherwise a message for the user.
     */
    external fun extrude(
        plane: Int, profile: DoubleArray, distance: Double, startOffset: Double,
        symmetric: Boolean, flip: Boolean, operation: Int, commit: Boolean,
    ): String

    /** Opens a .step/.stp/.stl file. Returns "" or an error message. */
    external fun loadModelFile(path: String): String

    /** 7 floats per vertex: x, y, z (mm), then orientation quaternion. */
    external fun modelVertices(): FloatArray
    external fun modelIndices(): IntArray
    /** min x, y, z, max x, y, z in mm. */
    external fun modelBounds(): FloatArray
    /** Edge segments, 6 floats each. Empty for STL. */
    external fun modelEdges(): FloatArray

    /** Everything the viewer needs, read in one go. */
    class ModelData(val vertices: FloatArray, val indices: IntArray, val bounds: FloatArray, val edges: FloatArray)

    /**
     * Solves a sketch (see scad::solveSketch in core.h for the layout).
     * Returns [status, degreesOfFreedom, nConflicting, conflicting..., params...].
     */
    external fun solveSketch(params: DoubleArray, constraints: IntArray, values: DoubleArray): DoubleArray

    /** The orange see-through tool of the last Cut preview (empty if none). */
    external fun cutToolVertices(): FloatArray
    external fun cutToolIndices(): IntArray

    // ---- Export (call from a worker thread). Each returns "" or an error. ----
    external fun exportStep(path: String): String
    external fun exportStl(path: String): String
    /** Writes only the 3D/3dmodel.model XML; Exporter zips the 3MF. */
    external fun export3mfModel(path: String): String

    external fun exportObj(path: String): String

    /** Number of separate solid bodies in the committed design. */
    external fun bodyCount(): Int

    // ---- Project files ----
    external fun designHasShape(): Boolean
    external fun designIsMeshOnly(): Boolean
    /** One component's bodies as an OCCT .brep file. "", "empty" or an error. */
    external fun saveComponentBrep(id: Int, path: String): String
    /** Replaces the design with these components (undoable). "" or an error. Empty path = no bodies. */
    external fun loadComponents(
        names: Array<String>, paths: Array<String>, visible: BooleanArray, placements: DoubleArray, activeIndex: Int,
    ): String

    // ---- Components ----
    /** placement: component -> world, 3x4 row-major (rotation | translation mm). */
    data class ComponentInfo(
        val id: Int, val name: String, val bodies: Int, val visible: Boolean, val active: Boolean,
        val placement: DoubleArray = IDENTITY,
    )

    val IDENTITY = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0)

    /** Rotates (angleDeg about world axis 0=X 1=Y 2=Z, through its centre), then moves. "" or an error. */
    external fun moveComponent(id: Int, dx: Double, dy: Double, dz: Double, axis: Int, angleDeg: Double, commit: Boolean): String

    /** Tab-separated lines: id, name, bodies, visible, active. */
    external fun components(): String
    /** Adds an empty component and makes it active. Returns its id. */
    external fun addComponent(name: String): Int
    external fun deleteComponent(id: Int): Boolean
    external fun setActiveComponent(id: Int)
    external fun setComponentVisible(id: Int, visible: Boolean)
    external fun renameComponent(id: Int, name: String)

    /** Inserts another design (its .brep files and placements) as one new component. "" or an error. */
    external fun insertBrepComponent(name: String, paths: Array<String>, placements: DoubleArray): String
    /** Inserts a STEP file as a new component. "" or an error. */
    external fun insertStepComponent(path: String, name: String): String

    // ---- Selection and joints ----

    /** [found, componentId, kind, world origin+axis (6), local origin+axis (6)] */
    external fun pick(origin: DoubleArray, direction: DoubleArray, toleranceMm: Double): DoubleArray

    /** type: 0 rigid, 1 revolute (value degrees), 2 slider (value mm). "" or an error. */
    external fun joint(
        movingId: Int, movingFrame: DoubleArray, fixedId: Int, fixedFrame: DoubleArray,
        type: Int, flip: Boolean, value: Double, commit: Boolean,
    ): String

    /** Overlapping components: lines "name A\tname B\tvolume". */
    external fun checkFit(): String

    // ---- Sketch planes, revolve, selection, features, timeline ----

    /** Extrude on any sketch plane. frame: origin, u, v (9 numbers, component coordinates). */
    external fun extrudeOn(
        frame: DoubleArray, profile: DoubleArray, distance: Double, startOffset: Double,
        symmetric: Boolean, flip: Boolean, operation: Int, commit: Boolean,
    ): String

    /** Revolve about the sketch line axis (u0, v0, u1, v1) by angle degrees. */
    external fun revolve(frame: DoubleArray, profile: DoubleArray, axis: DoubleArray, angle: Double, operation: Int, commit: Boolean): String

    /**
     * kinds: bit 0 faces, bit 1 edges, bit 2 corners.
     * [found, componentId, kind, local xyz, world xyz, planar, frame (9), normal (3)]
     */
    external fun select(origin: DoubleArray, direction: DoubleArray, toleranceMm: Double, kinds: Int): DoubleArray
    /** World line segments outlining one ref (5 numbers: id, kind, x, y, z). */
    external fun refOutline(ref: DoubleArray): FloatArray
    external fun measureText(refs: DoubleArray): String
    /** [hasLine, from xyz, to xyz] (world). */
    external fun measureLine(refs: DoubleArray): DoubleArray

    external fun fillet(id: Int, edges: DoubleArray, radius: Double, commit: Boolean): String
    external fun chamfer(id: Int, edges: DoubleArray, distance: Double, commit: Boolean): String
    external fun shell(id: Int, faces: DoubleArray, thickness: Double, commit: Boolean): String
    /** frame: point xyz + outward normal xyz (component coordinates). depth <= 0: through all. */
    external fun hole(id: Int, frame: DoubleArray, diameter: Double, depth: Double, cbDiameter: Double, cbDepth: Double, commit: Boolean): String
    /** kind 0 row (spacing mm), 1 round (spacing = total degrees); axis 0 X, 1 Y, 2 Z. */
    external fun pattern(id: Int, body: DoubleArray, kind: Int, axis: Int, count: Int, spacing: Double, join: Boolean, commit: Boolean): String
    external fun componentVolume(id: Int): Double

    /**
     * A part's edge, face or corner flattened onto a sketch plane. Items:
     * 0 line u0 v0 u1 v1 · 1 circle cu cv r · 2 arc u0 v0 um vm u1 v1 · 3 point u v.
     */
    external fun project(sketchComponent: Int, frame: DoubleArray, ref: DoubleArray): DoubleArray
    /** operation 0 join, 1 cut, 2 intersect. */
    external fun combine(targetId: Int, targetPoint: DoubleArray, tools: DoubleArray, operation: Int, keepTools: Boolean, commit: Boolean): String
    external fun draft(id: Int, faces: DoubleArray, axis: Int, angle: Double, commit: Boolean): String
    external fun pressPull(id: Int, face: DoubleArray, distance: Double, commit: Boolean): String
    /** plane: origin, u, v (component coordinates). */
    external fun split(id: Int, body: DoubleArray, plane: DoubleArray, commit: Boolean): String
    /** Mirror a body through a plane (frame), as a new body or [join]ed to it. */
    external fun mirror(id: Int, body: DoubleArray, plane: DoubleArray, join: Boolean, commit: Boolean): String
    /** Sweep a profile along a path (see core.h designSweep). */
    external fun sweep(frame: DoubleArray, profile: DoubleArray, pathFrame: DoubleArray, path: DoubleArray, operation: Int, commit: Boolean): String
    /** Loft through sections: frames 9 numbers each, one profile per section. */
    external fun loft(frames: DoubleArray, profiles: Array<DoubleArray>, operation: Int, commit: Boolean): String
    /** Suggested print turn: 9 numbers (world -> print) and the overhang area left, or empty. */
    external fun printSuggest(threshold: Double): DoubleArray
    /** Turns an opened STL mesh into an editable solid. */
    external fun meshToSolid(): String
    /** Section view (display only); then read currentModel(). */
    external fun setSection(on: Boolean, axis: Int, offset: Double, flip: Boolean)
    external fun computeCoarse()
    external fun coarseVertices(): FloatArray
    external fun coarseIndices(): IntArray

    // ---- Print view ----
    /** rot: 3x3 row-major (design -> print). Returns [height, size x, y, z, overhang faces, overhang area]. */
    external fun printView(on: Boolean, rot: DoubleArray, threshold: Double): DoubleArray
    /** settings: thickness, gap, spacing, tooth width, tooth spacing, pad height, pad width, min area. only: tapped xyz points. */
    external fun printSupports(settings: DoubleArray, only: DoubleArray): String
    external fun printClearSupports()
    external fun overhangVertices(): FloatArray
    external fun overhangIndices(): IntArray
    external fun supportVertices(): FloatArray
    external fun supportIndices(): IntArray

    external fun checkpoint(): Int
    external fun restoreCheckpoint(id: Int): Boolean
    external fun forgetCheckpoints()
    external fun beginBatch()
    external fun endBatch()

    fun componentList(): List<ComponentInfo> = components().lines().filter { it.isNotBlank() }.map { line ->
        val f = line.split('\t')
        ComponentInfo(f[0].toInt(), f[1], f[2].toInt(), f[3] == "1", f[4] == "1",
            if (f.size >= 17) DoubleArray(12) { f[5 + it].toDouble() } else IDENTITY)
    }

    fun currentModel() = ModelData(modelVertices(), modelIndices(), modelBounds(), modelEdges())

    /** Runs every core check. Call from a background thread. */
    fun runChecks(): List<Check> = listOf(
        parse("Solid modelling (OCCT)", checkSolidModelling()),
        parse("Meshing (OCCT)", checkMeshing()),
        parse("Sketch solver (PlaneGCS)", checkSketchSolver()),
    )

    private fun parse(name: String, raw: String) =
        Check(name, raw.startsWith("PASS: "), raw.substringAfter(": "))
}
