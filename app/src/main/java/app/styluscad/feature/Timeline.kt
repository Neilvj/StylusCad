package app.styluscad.feature

import app.styluscad.tx
import app.styluscad.R
import app.styluscad.NativeCore
import app.styluscad.model.Values
import app.styluscad.sketch.Sketch
import app.styluscad.sketch.profileData
import app.styluscad.sketch.pathData

/**
 * A face, edge or corner of a component, found again by a point on it
 * (component coordinates). kind: 0 face, 1 edge, 2 corner.
 */
class Ref(val componentId: Int, val kind: Int, val point: DoubleArray) {
    fun encode() = doubleArrayOf(componentId.toDouble(), kind.toDouble(), point[0], point[1], point[2])
    fun sameAs(o: Ref) = componentId == o.componentId && kind == o.kind &&
        (0..2).all { kotlin.math.abs(point[it] - o.point[it]) < 1e-3 }
}

fun List<Ref>.encode(): DoubleArray = flatMap { it.encode().toList() }.toDoubleArray()

/** Result of a tap with NativeCore.select. */
class Selection(
    val ref: Ref,
    val world: DoubleArray,
    val planar: Boolean,
    val frame: DoubleArray,  // sketch plane (origin, u, v), component coordinates
    val normal: DoubleArray, // outward, component coordinates
) {
    companion object {
        fun from(raw: DoubleArray): Selection? = if (raw.isEmpty() || raw[0] == 0.0) null else Selection(
            Ref(raw[1].toInt(), raw[2].toInt(), raw.copyOfRange(3, 6)),
            raw.copyOfRange(6, 9), raw[9] != 0.0, raw.copyOfRange(10, 19), raw.copyOfRange(19, 22),
        )
    }
}

/**
 * One step of the design's history. Each knows how to apply itself to the
 * C++ design, so the timeline can be rebuilt after an earlier step changes.
 * [checkpoint] is the core's saved design from just before the step;
 * [error] is set when the step failed in the last rebuild.
 */
sealed class Feature {
    abstract val label: String
    abstract val checkpoint: Int
    abstract val error: String?
    abstract fun with(checkpoint: Int, error: String?): Feature

    /** The sketch this step uses, if any. */
    open val sketch: Sketch? get() = null

    /** Applies the step to the design (worker thread). "" or an error. */
    abstract fun apply(commit: Boolean): String

    /** True for steps that can be opened again to change values. */
    open val editable: Boolean get() = true

    /** Switched off for now: skipped in rebuilds, kept in the timeline. */
    var suppressed = false

    /** The user's own name for the step (shown in the timeline), or null. */
    var customName: String? = null

    /** What the timeline shows: the user's name, or the standard label. */
    val shownLabel: String get() = customName ?: label

    /** Takes over the switched-off state and name of the step this replaces. */
    fun carry(from: Feature): Feature = also { it.suppressed = from.suppressed; it.customName = from.customName }

    /** [with], keeping [suppressed] and the name. */
    fun withState(checkpoint: Int, error: String?): Feature = with(checkpoint, error).carry(this)

    /** A copy switched off or on. */
    fun suppressedCopy(on: Boolean): Feature = with(checkpoint, error).carry(this).also { it.suppressed = on }

    /** A copy with another name (blank = the standard label). */
    fun renamed(name: String?): Feature = with(checkpoint, error).carry(this).also { it.customName = name?.trim()?.ifEmpty { null } }
}

data class TestPartFeature(override val checkpoint: Int = 0, override val error: String? = null) : Feature() {
    override val label get() = tx(R.string.test_bracket)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String { NativeCore.loadTestPart(); return "" }
    override val editable get() = false
}

/** A STEP file opened as the design; kept as a .brep copy so the timeline can rebuild. */
data class ImportFeature(val name: String, val brepPath: String, override val checkpoint: Int = 0, override val error: String? = null) : Feature() {
    override val label get() = tx(R.string.step_import, name)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) = NativeCore.loadComponents(arrayOf(name), arrayOf(brepPath), booleanArrayOf(true), NativeCore.IDENTITY, 0)
    override val editable get() = false
}

/** Another design or STEP file inserted as a component (.brep copy). */
data class InsertFeature(val name: String, val brepPath: String, override val checkpoint: Int = 0, override val error: String? = null) : Feature() {
    override val label get() = tx(R.string.step_insert, name)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) = NativeCore.insertBrepComponent(name, arrayOf(brepPath), NativeCore.IDENTITY)
    override val editable get() = false
}

data class AddComponentFeature(val name: String, override val checkpoint: Int = 0, override val error: String? = null) : Feature() {
    override val label get() = tx(R.string.step_new, name)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String { NativeCore.addComponent(name); return "" }
    override val editable get() = false
}

data class DeleteComponentFeature(val id: Int, val name: String, override val checkpoint: Int = 0, override val error: String? = null) : Feature() {
    override val label get() = tx(R.string.step_delete, name)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) = if (NativeCore.deleteComponent(id)) "" else tx(R.string.that_component_couldn_t_be_deleted)
    override val editable get() = false
}

data class SketchFeature(
    override val sketch: Sketch, val componentId: Int, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_sketch, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) = ""
}

data class ExtrudeFeature(
    override val sketch: Sketch, val componentId: Int, val settings: ExtrudeSettings, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_extrude, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        NativeCore.setActiveComponent(componentId)
        val (profile, regions) = sketch.profileData()
        if (regions == 0) return tx(R.string.the_sketch_has_no_closed_shapes)
        return NativeCore.extrudeOn(sketch.frame, profile, settings.absoluteDistance, settings.offset, settings.symmetric,
            settings.effectiveFlip, settings.operation.code, commit)
    }
}

/** Which line a revolve turns round: the sketch's u or v axis, or a line of the sketch. */
data class RevolveSettings(
    val operation: ExtrudeOp = ExtrudeOp.NewBody,
    val axis: Int = 1,              // 0 u axis, 1 v axis, 2 a sketch line
    val line: DoubleArray? = null,  // u0, v0, u1, v1 when axis = 2
    val angleText: String = "360",
    val fresh: Boolean = true,
) {
    val angle get() = app.styluscad.model.Values.number(angleText)
    val axisData: DoubleArray? get() = when (axis) {
        0 -> doubleArrayOf(0.0, 0.0, 1.0, 0.0)
        1 -> doubleArrayOf(0.0, 0.0, 0.0, 1.0)
        else -> line
    }
}

data class RevolveFeature(
    override val sketch: Sketch, val componentId: Int, val settings: RevolveSettings, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_revolve, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        NativeCore.setActiveComponent(componentId)
        val (profile, regions) = sketch.profileData()
        if (regions == 0) return tx(R.string.the_sketch_has_no_closed_shapes)
        val axis = settings.axisData ?: return tx(R.string.tap_a_line_of_the_sketch)
        val angle = settings.angle ?: return tx(R.string.the_angle_isn_t_a_number)
        return NativeCore.revolve(sketch.frame, profile, axis, angle, settings.operation.code, commit)
    }
}

/** Fillet (round) or chamfer (bevel) of edges. */
data class EdgeFeature(
    val chamfer: Boolean, val componentId: Int, val edges: List<Ref>, val sizeText: String, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = if (chamfer) tx(R.string.step_chamfer, number) else tx(R.string.step_fillet, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val size = Values.length(sizeText) ?: return tx(R.string.the_size_isn_t_a_value, (sizeText))
        return if (chamfer) NativeCore.chamfer(componentId, edges.encode(), size, commit)
        else NativeCore.fillet(componentId, edges.encode(), size, commit)
    }
}

data class ShellFeature(
    val componentId: Int, val faces: List<Ref>, val thicknessText: String, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_shell, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val t = Values.length(thicknessText) ?: return tx(R.string.the_wall_isn_t_a_value, (thicknessText))
        return NativeCore.shell(componentId, faces.encode(), t, commit)
    }
}

data class HoleFeature(
    /** Depth "" = through all; counterbore "" = none. */
    val componentId: Int, val frame: DoubleArray, val diameterText: String, val depthText: String,
    val counterboreDiameterText: String, val counterboreDepthText: String, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_hole, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        fun v(t: String) = if (t.isBlank()) 0.0 else Values.length(t)
        val d = v(diameterText) ?: return tx(R.string.the_diameter_isn_t_a_value)
        val depth = v(depthText) ?: return tx(R.string.the_depth_isn_t_a_value)
        val cbd = v(counterboreDiameterText) ?: return tx(R.string.the_counterbore_diameter_isn_t_a)
        val cbh = v(counterboreDepthText) ?: return tx(R.string.the_counterbore_depth_isn_t_a)
        return NativeCore.hole(componentId, frame, d, depth, cbd, cbh, commit)
    }
}

data class PatternFeature(
    val componentId: Int, val body: Ref, val round: Boolean, val axis: Int, val countText: String, val spacingText: String,
    val join: Boolean, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_pattern, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val count = Values.number(countText)?.toInt() ?: return tx(R.string.the_count_isn_t_a_value)
        val spacing = (if (round) Values.number(spacingText) else Values.length(spacingText)) ?: return tx(R.string.the_spacing_isn_t_a_value)
        return NativeCore.pattern(componentId, body.encode(), if (round) 1 else 0, axis, count, spacing, join, commit)
    }
}

data class MoveFeature(
    val componentId: Int, val name: String, val settings: MoveSettings,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_move, name)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) =
        NativeCore.moveComponent(componentId, settings.dx, settings.dy, settings.dz, settings.axis, settings.angle, commit)
}

data class JointFeature(
    val record: JointRecord, val name: String,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = "${record.kind.label}: $name"
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) = NativeCore.joint(record.movingId, record.movingFrame, record.fixedId, record.fixedFrame,
        record.kind.code, record.flip, record.value, commit)
}

/** Rebuilding the design from the feature list (worker thread). */
object Timeline {
    /**
     * Applies [features] from index [from] on, starting from the design as it
     * was before that step ([startCheckpoint]). When that saved design is gone,
     * rebuilds everything from an empty design. Returns the list with fresh
     * checkpoints and errors. Call between NativeCore.beginBatch/endBatch.
     */
    fun replay(
        features: List<Feature>, from: Int, startCheckpoint: Int, until: Int = features.size,
        progress: ((done: Int, total: Int) -> Unit)? = null,
    ): List<Feature> {
        val list = features.toMutableList()
        var begin = from
        if (startCheckpoint <= 0 || !NativeCore.restoreCheckpoint(startCheckpoint)) {
            NativeCore.newDesign()
            begin = 0
        }
        val end = until.coerceIn(0, list.size)
        for (i in begin until end) {
            progress?.invoke(i - begin, end - begin)
            val cp = NativeCore.checkpoint()
            // A switched-off step is skipped, but still knows the design before it.
            val error = if (list[i].suppressed) "" else try { list[i].apply(true) } catch (e: Exception) { e.message ?: "Failed" }
            list[i] = list[i].withState(cp, error.ifEmpty { null })
        }
        progress?.invoke(end - begin, end - begin)
        return list
    }
}

// ---- Combine, press/pull, draft, split, construction planes ----

/** Plane maths on frames (origin, u, v: 9 numbers). */
object Frames {
    fun standard(name: String): DoubleArray? = app.styluscad.sketch.SketchPlane.entries.firstOrNull { it.name == name }?.frame

    fun normal(f: DoubleArray) = doubleArrayOf(
        f[4] * f[8] - f[5] * f[7], f[5] * f[6] - f[3] * f[8], f[3] * f[7] - f[4] * f[6],
    )

    /** Moved [offset] mm along its normal, then tilted [angleDeg] about its u axis. */
    fun shifted(f: DoubleArray, offset: Double, angleDeg: Double): DoubleArray {
        val n = normal(f)
        val a = Math.toRadians(angleDeg)
        val c = kotlin.math.cos(a); val s = kotlin.math.sin(a)
        return doubleArrayOf(
            f[0] + n[0] * offset, f[1] + n[1] * offset, f[2] + n[2] * offset,
            f[3], f[4], f[5],
            f[6] * c + n[0] * s, f[7] * c + n[1] * s, f[8] * c + n[2] * s,
        )
    }

    /** A frame from one component's coordinates into another's (placements 3x4). */
    fun moved(f: DoubleArray, from: DoubleArray, to: DoubleArray): DoubleArray {
        val o = app.styluscad.sketch.unapplyPlacement(to, app.styluscad.sketch.applyPlacement(from, f.copyOfRange(0, 3)))
        val u = app.styluscad.sketch.unrotate(to, app.styluscad.sketch.rotate(from, f.copyOfRange(3, 6)))
        val v = app.styluscad.sketch.unrotate(to, app.styluscad.sketch.rotate(from, f.copyOfRange(6, 9)))
        return o + u + v
    }
}

data class CombineFeature(
    val targetId: Int, val targetPoint: DoubleArray, val tools: List<Ref>, val operation: Int, val keepTools: Boolean, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_combine, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean) = NativeCore.combine(targetId, targetPoint, tools.encode(), operation, keepTools, commit)
}

data class PressPullFeature(
    val componentId: Int, val face: Ref, val distanceText: String, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_press_pull, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val d = Values.length(distanceText) ?: return tx(R.string.the_distance_isn_t_a_value)
        return NativeCore.pressPull(componentId, face.encode(), d, commit)
    }
}

data class DraftFeature(
    val componentId: Int, val faces: List<Ref>, val axis: Int, val angleText: String, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_draft, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val a = Values.number(angleText) ?: return tx(R.string.the_angle_isn_t_a_value)
        return NativeCore.draft(componentId, faces.encode(), axis, a, commit)
    }
}

/** base: XY, XZ or YZ (moved by offset), or a construction plane's frame kept in [frame]. */
data class SplitFeature(
    val componentId: Int, val body: Ref, val base: String, val offsetText: String, val frame: DoubleArray?, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_split, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val plane = Frames.standard(base)?.let { f ->
            Frames.shifted(f, Values.length(offsetText) ?: return tx(R.string.the_offset_isn_t_a_value), 0.0)
        } ?: frame ?: return tx(R.string.the_split_plane_is_missing)
        return NativeCore.split(componentId, body.encode(), plane, commit)
    }
}

/** A mirrored copy of a body through a plane, as a new body or joined to it. */
data class MirrorFeature(
    val componentId: Int, val body: Ref, val base: String, val offsetText: String, val frame: DoubleArray?, val join: Boolean, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_mirror, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        val plane = Frames.standard(base)?.let { f ->
            Frames.shifted(f, Values.length(offsetText) ?: return tx(R.string.the_offset_isn_t_a_value), 0.0)
        } ?: frame ?: return tx(R.string.the_mirror_plane_is_missing)
        return NativeCore.mirror(componentId, body.encode(), plane, join, commit)
    }
}

/** A profile sketch's closed shapes moved along a path in another sketch. */
data class SweepFeature(
    override val sketch: Sketch, val path: Sketch, val pathPiece: Int, val componentId: Int, val operation: ExtrudeOp, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = tx(R.string.step_sweep, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        NativeCore.setActiveComponent(componentId)
        val (profile, regions) = sketch.profileData()
        if (regions == 0) return tx(R.string.the_profile_sketch_has_no_closed)
        val piece = path.entities.getOrNull(pathPiece) ?: return tx(R.string.the_path_is_gone_from_its)
        val data = path.pathData(piece) ?: return tx(R.string.the_path_can_t_be_a)
        return NativeCore.sweep(sketch.frame, profile, path.frame, data, operation.code, commit)
    }
}

/** A smooth solid through the closed shapes of two or more sketches, in order. */
data class LoftFeature(
    val sections: List<Sketch>, val componentId: Int, val operation: ExtrudeOp, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val sketch: Sketch get() = sections.first()
    override val label get() = tx(R.string.step_loft, number)
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        NativeCore.setActiveComponent(componentId)
        if (sections.size < 2) return tx(R.string.a_loft_needs_two_or_more)
        val profiles = sections.map { s -> s.profileData().also { if (it.second == 0) return tx(R.string.has_no_closed_shape_any_more, (s.label)) }.first }
        val frames = sections.flatMap { it.frame.toList() }.toDoubleArray()
        return NativeCore.loft(frames, profiles.toTypedArray(), operation.code, commit)
    }
}

/** A plane to sketch on or split with: a standard plane or a face, moved and tilted. */
data class PlaneFeature(
    val componentId: Int, val base: String, val baseFrame: DoubleArray, val offsetText: String, val angleText: String, val number: Int,
    override val checkpoint: Int = 0, override val error: String? = null,
) : Feature() {
    override val label get() = "Plane $number"
    override fun with(checkpoint: Int, error: String?) = copy(checkpoint = checkpoint, error = error)
    override fun apply(commit: Boolean): String {
        if (frame() == null) return tx(R.string.the_plane_s_values_don_t)
        return ""
    }
    /** The plane in its component's coordinates. */
    fun frame(): DoubleArray? {
        val off = Values.length(offsetText) ?: return null
        val angle = Values.number(angleText) ?: return null
        return Frames.shifted(baseFrame, off, angle)
    }
}
