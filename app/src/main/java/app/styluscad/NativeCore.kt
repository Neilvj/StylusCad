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

    external fun occtVersion(): String
    external fun checkSolidModelling(): String
    external fun checkMeshing(): String
    external fun checkSketchSolver(): String

    /** 7 floats per vertex: x, y, z (mm), then orientation quaternion. */
    external fun testPartVertices(): FloatArray
    external fun testPartIndices(): IntArray
    /** min x, y, z, max x, y, z in mm. */
    external fun testPartBounds(): FloatArray

    /** Runs every core check. Call from a background thread. */
    fun runChecks(): List<Check> = listOf(
        parse("Solid modelling (OCCT)", checkSolidModelling()),
        parse("Meshing (OCCT)", checkMeshing()),
        parse("Sketch solver (PlaneGCS)", checkSketchSolver()),
    )

    private fun parse(name: String, raw: String) =
        Check(name, raw.startsWith("PASS: "), raw.substringAfter(": "))
}
