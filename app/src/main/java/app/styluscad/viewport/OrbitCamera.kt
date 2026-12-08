package app.styluscad.viewport

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Orbit camera around a target point. Z is up, like the Fusion setup.
 * Angles in degrees; yaw 0 looks along +X.
 */
class OrbitCamera {
    var targetX = 0.0
    var targetY = 0.0
    var targetZ = 0.0
    var distance = 100.0
    var yawDeg = -60.0
    var pitchDeg = 28.0
    val fovDeg = 35.0

    fun eye(): DoubleArray {
        val yaw = yawDeg * PI / 180
        val pitch = pitchDeg * PI / 180
        return doubleArrayOf(
            targetX + distance * cos(pitch) * cos(yaw),
            targetY + distance * cos(pitch) * sin(yaw),
            targetZ + distance * sin(pitch),
        )
    }

    fun orbit(dxPx: Float, dyPx: Float) {
        yawDeg -= dxPx * 0.3
        pitchDeg = (pitchDeg + dyPx * 0.3).coerceIn(-89.0, 89.0)
    }

    fun zoom(factor: Float) {
        distance = (distance / factor).coerceIn(1.0, 10_000.0)
    }

    /** Moves the target so the model follows the fingers. */
    fun pan(dxPx: Float, dyPx: Float, viewHeightPx: Int) {
        val e = eye()
        // Forward, right and up vectors of the camera.
        var fx = targetX - e[0]; var fy = targetY - e[1]; var fz = targetZ - e[2]
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        var rx = fy; var ry = -fx; val rz = 0.0                     // f x Z
        val rl = sqrt(rx * rx + ry * ry); rx /= rl; ry /= rl
        val ux = ry * fz - rz * fy; val uy = rz * fx - rx * fz; val uz = rx * fy - ry * fx

        val mmPerPx = 2 * distance * tan(fovDeg * PI / 360) / max(viewHeightPx, 1)
        targetX += (-rx * dxPx + ux * dyPx) * mmPerPx
        targetY += (-ry * dxPx + uy * dyPx) * mmPerPx
        targetZ += (-rz * dxPx + uz * dyPx) * mmPerPx
    }

    /** Centres the box and backs off until it fits the view. */
    fun fit(bounds: FloatArray, aspect: Double) {
        targetX = ((bounds[0] + bounds[3]) / 2).toDouble()
        targetY = ((bounds[1] + bounds[4]) / 2).toDouble()
        targetZ = ((bounds[2] + bounds[5]) / 2).toDouble()
        val dx = bounds[3] - bounds[0]; val dy = bounds[4] - bounds[1]; val dz = bounds[5] - bounds[2]
        val radius = sqrt((dx * dx + dy * dy + dz * dz).toDouble()) / 2
        val halfFov = fovDeg * PI / 360
        val narrowest = min(halfFov, kotlin.math.atan(tan(halfFov) * aspect))
        distance = radius / sin(narrowest) * 1.15
    }
}
