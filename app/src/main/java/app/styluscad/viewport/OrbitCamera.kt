package app.styluscad.viewport

import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Named views (view navigator and Views menu). Front looks along +Y (front plane = XZ). */
enum class StandardView(val yawDeg: Double, val pitchDeg: Double) {
    Home(-45.0, 35.26),
    Front(-90.0, 0.0),
    Back(90.0, 0.0),
    Right(0.0, 0.0),
    Left(180.0, 0.0),
    Top(-90.0, 90.0),
    Bottom(-90.0, -90.0),
}

/** 90° view steps (Views menu). */
enum class ViewStep { Left, Right, Up, Down }

/**
 * Orbit camera around a target point, Z up like the Fusion setup.
 * Angles in degrees; yaw is where the eye sits around Z (0 = on +X).
 * Pitch is not limited: the camera can roll right over the top or bottom,
 * because its up vector is worked out from both angles.
 */
class OrbitCamera {
    companion object {
        private const val ANIMATION_NS = 350_000_000L
    }

    var targetX = 0.0
    var targetY = 0.0
    var targetZ = 0.0
    var distance = 100.0
    var yawDeg = StandardView.Home.yawDeg
    var pitchDeg = StandardView.Home.pitchDeg
    val fovDeg = 35.0

    // Running view change, if any.
    private var animFromYaw = 0.0
    private var animFromPitch = 0.0
    private var animToYaw = 0.0
    private var animToPitch = 0.0
    private var animStartNs = -1L
    private var animPending = false

    fun eye(): DoubleArray {
        val yaw = yawDeg * PI / 180
        val pitch = pitchDeg * PI / 180
        return doubleArrayOf(
            targetX + distance * cos(pitch) * cos(yaw),
            targetY + distance * cos(pitch) * sin(yaw),
            targetZ + distance * sin(pitch),
        )
    }

    /** Camera up direction (always at right angles to the view). */
    fun up(): DoubleArray {
        val yaw = yawDeg * PI / 180
        val pitch = pitchDeg * PI / 180
        return doubleArrayOf(-sin(pitch) * cos(yaw), -sin(pitch) * sin(yaw), cos(pitch))
    }

    fun orbit(dxPx: Float, dyPx: Float) {
        cancelAnimation()
        // Upside down, left and right swap, so keep following the finger.
        val upsideDown = cos(pitchDeg * PI / 180) < 0
        yawDeg -= dxPx * 0.3 * (if (upsideDown) -1 else 1)
        pitchDeg += dyPx * 0.3
    }

    fun zoom(factor: Float) {
        distance = (distance / factor).coerceIn(1.0, 10_000.0)
    }

    /** Moves the target so the model follows the fingers. */
    fun pan(dxPx: Float, dyPx: Float, viewHeightPx: Int) {
        // Screen right is (-sin yaw, cos yaw, 0) at any pitch; up from up().
        val yaw = yawDeg * PI / 180
        val rx = -sin(yaw); val ry = cos(yaw); val rz = 0.0
        val u = up()
        val ux = u[0]; val uy = u[1]; val uz = u[2]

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
        val narrowest = min(halfFov, atan(tan(halfFov) * aspect))
        distance = radius / sin(narrowest) * 1.15
    }

    fun animateTo(view: StandardView) = animateTo(view.yawDeg, view.pitchDeg)

    /** Turns so the eye looks back along a world direction (eye on that side), e.g. at a face. */
    fun lookFrom(nx: Double, ny: Double, nz: Double) {
        val len = sqrt(nx * nx + ny * ny + nz * nz)
        if (len < 1e-9) return
        val pitch = Math.toDegrees(kotlin.math.asin((nz / len).coerceIn(-1.0, 1.0)))
        val flat = sqrt(nx * nx + ny * ny) / len
        val yaw = if (flat < 1e-6) StandardView.Top.yawDeg else Math.toDegrees(kotlin.math.atan2(ny, nx))
        animateTo(yaw, pitch)
    }

    /** Each arrow turns the view 90°, with no end stop in any direction. */
    fun step(step: ViewStep) {
        val yaw = snap90(yawDeg - StandardView.Front.yawDeg) + StandardView.Front.yawDeg
        val pitch = snap90(pitchDeg)
        val upsideDown = cos(pitch * PI / 180) < 0
        val side = if (upsideDown) -90.0 else 90.0
        when (step) {
            ViewStep.Left -> animateTo(yaw - side, pitch)
            ViewStep.Right -> animateTo(yaw + side, pitch)
            ViewStep.Up -> animateTo(yaw, pitch + 90)
            ViewStep.Down -> animateTo(yaw, pitch - 90)
        }
    }

    /** Advances a running view change. Returns true while it's moving. */
    fun update(frameTimeNanos: Long): Boolean {
        if (animPending) {
            animStartNs = frameTimeNanos
            animPending = false
        }
        if (animStartNs < 0) return false
        val t = ((frameTimeNanos - animStartNs).toDouble() / ANIMATION_NS).coerceIn(0.0, 1.0)
        val ease = t * t * (3 - 2 * t)
        yawDeg = animFromYaw + (animToYaw - animFromYaw) * ease
        pitchDeg = animFromPitch + (animToPitch - animFromPitch) * ease
        if (t >= 1.0) animStartNs = -1L
        return true
    }

    private fun animateTo(yaw: Double, pitch: Double) {
        animFromYaw = yawDeg
        animFromPitch = pitchDeg
        animToYaw = yawDeg + shortest(yaw - yawDeg)
        animToPitch = pitchDeg + shortest(pitch - pitchDeg)
        animPending = true
    }

    private fun cancelAnimation() {
        animStartNs = -1L
        animPending = false
    }

    /** Turn the short way round: an angle change between -180 and 180. */
    private fun shortest(delta: Double): Double {
        var d = delta % 360.0
        if (d > 180) d -= 360
        if (d < -180) d += 360
        return d
    }

    private fun snap90(angle: Double) = (angle / 90.0).roundToInt() * 90.0
}
