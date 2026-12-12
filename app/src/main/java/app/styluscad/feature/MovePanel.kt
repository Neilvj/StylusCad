package app.styluscad.feature

import app.styluscad.scaledWidth
import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.sketch.Keypad
import app.styluscad.sketch.SketchColors

enum class MoveField { X, Y, Z, Angle }

/** A move of the active component: turn first (about its centre), then shift. */
data class MoveSettings(
    val xText: String = "0",
    val yText: String = "0",
    val zText: String = "0",
    val angleText: String = "0",
    val axis: Int = 2, // 0 = X, 1 = Y, 2 = Z
    val field: MoveField = MoveField.X,
    val fresh: Boolean = true,
) {
    private fun len(t: String) = if (t.isEmpty() || t == "-") 0.0 else app.styluscad.model.Values.length(t)
    val dx get() = len(xText) ?: 0.0
    val dy get() = len(yText) ?: 0.0
    val dz get() = len(zText) ?: 0.0
    val angle get() = (if (angleText.isEmpty() || angleText == "-") 0.0 else app.styluscad.model.Values.number(angleText)) ?: 0.0
    val valid get() = listOf(xText, yText, zText).all { len(it) != null } &&
        (angleText.isEmpty() || angleText == "-" || app.styluscad.model.Values.number(angleText) != null)

    /** For keeping in the timeline: lengths tagged with the unit they were typed in. */
    fun stored() = copy(xText = app.styluscad.model.Values.storeLength(xText.ifEmpty { "0" }),
        yText = app.styluscad.model.Values.storeLength(yText.ifEmpty { "0" }), zText = app.styluscad.model.Values.storeLength(zText.ifEmpty { "0" }))
    /** Back in the current unit, for editing. */
    fun shown() = copy(xText = app.styluscad.model.Values.showLength(xText), yText = app.styluscad.model.Values.showLength(yText),
        zText = app.styluscad.model.Values.showLength(zText))

    fun withKey(key: String, input: (String, Boolean, String) -> String): MoveSettings = when (field) {
        MoveField.X -> copy(xText = input(xText, fresh, key), fresh = false)
        MoveField.Y -> copy(yText = input(yText, fresh, key), fresh = false)
        MoveField.Z -> copy(zText = input(zText, fresh, key), fresh = false)
        MoveField.Angle -> copy(angleText = input(angleText, fresh, key), fresh = false)
    }
}

/** Move/rotate panel: X, Y, Z in mm and an angle, previewed as you type. */
@Composable
fun MovePanel(
    title: String,
    settings: MoveSettings,
    error: String?,
    colors: SketchColors,
    onChange: (MoveSettings) -> Unit,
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
        Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Label(tx(R.string.move_by_mm), colors)
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for ((field, text) in listOf(MoveField.X to settings.xText, MoveField.Y to settings.yText, MoveField.Z to settings.zText)) {
                ValueBox(field.name, text, settings.field == field, colors, unit = "") {
                    onChange(settings.copy(field = field, fresh = true))
                }
            }
        }
        Label(tx(R.string.rotate_about_its_centre), colors)
        Segmented(listOf(tx(R.string.x_axis), tx(R.string.y_axis), tx(R.string.z_axis)), listOf(tx(R.string.x_axis), tx(R.string.y_axis), tx(R.string.z_axis))[settings.axis], colors) {
            onChange(settings.copy(axis = listOf(tx(R.string.x_axis), tx(R.string.y_axis), tx(R.string.z_axis)).indexOf(it)))
        }
        Row {
            ValueBox("Angle", settings.angleText, settings.field == MoveField.Angle, colors, unit = "°") {
                onChange(settings.copy(field = MoveField.Angle, fresh = true))
            }
        }
        if (error != null) Text(app.styluscad.engineText(error) ?: error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Keypad(colors = colors, onKey = onKey, onCancel = onCancel, onDone = onOk, doneLabel = "OK")
    }
}
