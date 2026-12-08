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

/** Named views, as on the view cube. Front looks along +Y (front plane = XZ). */
enum class StandardView(val yawDeg: Double, val pitchDeg: Double) {
    Home(-45.0, 35.26),
    Front(-90.0, 0.0),
    Back(90.0, 0.0),
    Right(0.0, 0.0),
    Left(180.0, 0.0),
    Top(-90.0, OrbitCamera.MAX_PITCH),
    Bottom(-90.0, -OrbitCamera.MAX_PITCH),
}

/** Arrows around the view cube. */
enum class ViewStep { Left, Right, Up, Down }

/**
 * Orbit camera around a target point. Z is up, like the Fusion setup.
 * Angles in degrees; yaw is where the eye sits around Z (0 = on +X).
 */
class OrbitCamera {
    companion object {
        /** Just short of straight down, so "Z up" stays well defined. */
        const val MAX_PITCH = 89.9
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

    fun orbit(dxPx: Float, dyPx: Float) {
        cancelAnimation()
        yawDeg -= dxPx * 0.3
        pitchDeg = (pitchDeg + dyPx * 0.3).coerceIn(-MAX_PITCH, MAX_PITCH)
    }

    fun zoom(factor: Float) {
        distance = (distance / factor).coerceIn(1.0, 10_000.0)
    }

    /** Moves the target so the model follows the fingers. */
    fun pan(dxPx: Float, dyPx: Float, viewHeightPx: Int) {
        val e = eye()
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
        val narrowest = min(halfFov, atan(tan(halfFov) * aspect))
        distance = radius / sin(narrowest) * 1.15
    }

    fun animateTo(view: StandardView) = animateTo(view.yawDeg, view.pitchDeg)

    /** Side arrows turn 90° around Z; up/down go to top/bottom or back to the side. */
    fun step(step: ViewStep) {
        val snappedYaw = snapYaw(yawDeg)
        when (step) {
            ViewStep.Left -> animateTo(snappedYaw - 90, 0.0)
            ViewStep.Right -> animateTo(snappedYaw + 90, 0.0)
            ViewStep.Up -> animateTo(snappedYaw, if (pitchDeg < -1) 0.0 else MAX_PITCH)
            ViewStep.Down -> animateTo(snappedYaw, if (pitchDeg > 1) 0.0 else -MAX_PITCH)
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
        // Turn the short way round.
        var delta = (yaw - yawDeg) % 360.0
        if (delta > 180) delta -= 360
        if (delta < -180) delta += 360
        animToYaw = yawDeg + delta
        animToPitch = pitch.coerceIn(-MAX_PITCH, MAX_PITCH)
        animPending = true
    }

    private fun cancelAnimation() {
        animStartNs = -1L
        animPending = false
    }

    /** Nearest of the four side views (front, right, back, left). */
    private fun snapYaw(yaw: Double): Double {
        val offset = yaw - StandardView.Front.yawDeg
        return StandardView.Front.yawDeg + (offset / 90.0).roundToInt() * 90.0
    }
}
