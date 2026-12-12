package app.styluscad.feature

import app.styluscad.scaledWidth
import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.sketch.Keypad
import app.styluscad.sketch.SketchColors
import app.styluscad.viewport.CameraState

/** A tapped spot on a component: joint origin and axis. */
data class PickHit(val componentId: Int, val kind: Int, val world: DoubleArray, val local: DoubleArray) {
    val kindLabel get() = when (kind) {
        1 -> tx(R.string.face_centre)
        2 -> tx(R.string.hole_pin_axis)
        3 -> tx(R.string.edge_middle)
        4 -> tx(R.string.circle_centre)
        5 -> "corner"
        else -> "face"
    }

    companion object {
        /** From NativeCore.pick's array; null when nothing was hit. */
        fun from(raw: DoubleArray): PickHit? = if (raw.isEmpty() || raw[0] == 0.0) null else PickHit(
            raw[1].toInt(), raw[2].toInt(), raw.copyOfRange(3, 9), raw.copyOfRange(9, 15),
        )
    }
}

enum class JointKind(val label: String, val valueLabel: String, val unit: String, val code: Int) {
    Rigid("Rigid", "Offset", "mm", 0),
    Revolute("Hinge", "Angle", "°", 1),
    Slider("Slider", "Distance", "mm", 2),
}

/** A joint between two components; the moving one follows the fixed one. */
data class JointRecord(
    val kind: JointKind,
    val movingId: Int,
    val movingFrame: DoubleArray, // component coordinates
    val fixedId: Int,
    val fixedFrame: DoubleArray,
    val flip: Boolean,
    val value: Double,
)

/** Joint panel state: picking (steps 1-2), then options and value (step 3). */
data class JointSettings(
    val step: Int = 1,
    val moving: PickHit? = null,
    val fixed: PickHit? = null,
    val kind: JointKind = JointKind.Rigid,
    val flip: Boolean = false,
    val valueText: String = "0",
    val fresh: Boolean = true,
    val editing: Int = -1, // index of the joint being edited, -1 = new
) {
    /** mm for offsets and distances, degrees for hinges. */
    val value get() = if (kind.unit == "mm") app.styluscad.model.Values.length(valueText) else app.styluscad.model.Values.number(valueText)
}

@Composable
fun JointPanel(
    settings: JointSettings,
    movingName: String?,
    fixedName: String?,
    error: String?,
    colors: SketchColors,
    onChange: (JointSettings) -> Unit,
    onKey: (String) -> Unit,
    onCancel: () -> Unit,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.scaledWidth(280.dp).background(colors.panel, shape).border(1.5.dp, colors.line, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(if (settings.editing >= 0) tx(R.string.edit_joint) else "Joint", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        val moving = settings.moving
        val fixed = settings.fixed
        Text(
            tx(R.string.n_1_moves) + if (moving == null) tx(R.string.tap_a_spot_on_the_part) else "$movingName · ${moving.kindLabel}",
            color = if (settings.step == 1) colors.text else colors.muted, fontSize = 13.sp,
        )
        Text(
            tx(R.string.n_2_goes_to) + if (fixed == null) tx(R.string.tap_where_it_should_go_on) else "$fixedName · ${fixed.kindLabel}",
            color = if (settings.step == 2) colors.text else colors.muted, fontSize = 13.sp,
        )
        if (settings.step < 3) {
            if (error != null) Text(app.styluscad.engineText(error) ?: error, color = Color(0xFFFF9F43), fontSize = 13.sp)
            TextButton(onClick = onCancel) { Text(tx(R.string.cancel), color = colors.line) }
            return@Column
        }

        Label("Type", colors)
        Segmented(JointKind.entries.map { it.label }, settings.kind.label, colors) { label ->
            onChange(settings.copy(kind = JointKind.entries.first { it.label == label }, valueText = "0", fresh = true))
        }
        Label("Direction", colors)
        Segmented(listOf("Facing", tx(R.string.same_way)), if (settings.flip) tx(R.string.same_way) else "Facing", colors) {
            onChange(settings.copy(flip = it == tx(R.string.same_way)))
        }
        Row {
            ValueBox(settings.kind.valueLabel, settings.valueText, true, colors, unit = settings.kind.unit) {}
        }
        if (error != null) Text(app.styluscad.engineText(error) ?: error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Keypad(colors = colors, onKey = onKey, onCancel = onCancel, onDone = onOk, doneLabel = "OK")
    }
}

/** Rings and axis stubs where the joint spots were tapped. */
@Composable
fun JointMarkers(cam: CameraState?, hits: List<PickHit>, colors: SketchColors) {
    cam ?: return
    Canvas(Modifier.fillMaxSize()) {
        hits.forEachIndexed { i, h ->
            val o = cam.project(h.world.copyOfRange(0, 3)) ?: return@forEachIndexed
            val mm = cam.mmPerPixelAt(h.world.copyOfRange(0, 3)) * 40
            val tip = cam.project(doubleArrayOf(h.world[0] + h.world[3] * mm, h.world[1] + h.world[4] * mm, h.world[2] + h.world[5] * mm))
            val color = if (i == 0) Color(0xFFFF9F43) else colors.line
            val c = Offset(o[0], o[1])
            drawCircle(color, radius = 14f, center = c, style = Stroke(3f))
            drawCircle(color, radius = 4f, center = c)
            if (tip != null) drawLine(color, c, Offset(tip[0], tip[1]), strokeWidth = 3f)
        }
    }
}
