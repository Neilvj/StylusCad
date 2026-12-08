package app.styluscad.viewport

import kotlin.math.PI
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Snapshot of the 3D camera, published every time it changes, so Compose
 * overlays (sketches, labels) can draw in step with the Filament view.
 * Positions in mm, sizes in pixels of the viewport.
 */
data class CameraState(
    val eye: DoubleArray,
    val target: DoubleArray,
    val up: DoubleArray,
    val fovDeg: Double,
    val widthPx: Int,
    val heightPx: Int,
    val yawDeg: Double,
    val pitchDeg: Double,
) {
    private val f = norm(sub(target, eye))
    private val r = norm(cross(f, up))
    private val u = cross(r, f)
    private val focal = (heightPx / 2.0) / tan(fovDeg * PI / 360)

    /** World point to screen pixels, or null when it's behind the camera. */
    fun project(p: DoubleArray): FloatArray? {
        val d = sub(p, eye)
        val z = dot(d, f)
        if (z <= 1e-6) return null
        return floatArrayOf(
            (widthPx / 2.0 + dot(d, r) * focal / z).toFloat(),
            (heightPx / 2.0 - dot(d, u) * focal / z).toFloat(),
        )
    }

    /** Ray from the eye through a screen pixel: origin and unit direction. */
    fun ray(sx: Float, sy: Float): Pair<DoubleArray, DoubleArray> {
        val dx = (sx - widthPx / 2.0) / focal
        val dy = -(sy - heightPx / 2.0) / focal
        val dir = norm(doubleArrayOf(
            f[0] + r[0] * dx + u[0] * dy,
            f[1] + r[1] * dx + u[1] * dy,
            f[2] + r[2] * dx + u[2] * dy,
        ))
        return eye to dir
    }

    /** Millimetres covered by one pixel at a given world point. */
    fun mmPerPixelAt(p: DoubleArray): Double {
        val z = dot(sub(p, eye), f).coerceAtLeast(1e-6)
        return z / focal
    }

    // data class equality on arrays is by reference; compare contents instead
    override fun equals(other: Any?): Boolean =
        other is CameraState && eye.contentEquals(other.eye) && target.contentEquals(other.target) &&
            up.contentEquals(other.up) && fovDeg == other.fovDeg && widthPx == other.widthPx &&
            heightPx == other.heightPx

    override fun hashCode(): Int = eye.contentHashCode() * 31 + target.contentHashCode()

    companion object {
        fun sub(a: DoubleArray, b: DoubleArray) = doubleArrayOf(a[0] - b[0], a[1] - b[1], a[2] - b[2])
        fun dot(a: DoubleArray, b: DoubleArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]
        fun cross(a: DoubleArray, b: DoubleArray) =
            doubleArrayOf(a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0])
        fun norm(a: DoubleArray): DoubleArray {
            val l = sqrt(dot(a, a)).coerceAtLeast(1e-12)
            return doubleArrayOf(a[0] / l, a[1] / l, a[2] / l)
        }
    }
}
