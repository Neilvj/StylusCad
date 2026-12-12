package app.styluscad.feature

import androidx.compose.foundation.layout.heightIn
import app.styluscad.scaledWidth
import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.sketch.Keypad
import app.styluscad.sketch.SketchColors

enum class ExtrudeOp(val label: String, val code: Int) { NewBody(tx(R.string.new_body), 0), Join("Join", 1), Cut("Cut", 2) }

/**
 * Part: one component with any number of bodies.
 * Assembly: several components positioned together (being built step by
 * step: components, positioning, insert, joints). Saved in projects as
 * "part" / "assembly".
 */
enum class DesignKind(val label: String, val description: String, val fileName: String) {
    Part("Part", tx(R.string.one_component_any_number_of_bodies), "part"),
    Assembly("Assembly", tx(R.string.several_components_positioned_together_l) +
        tx(R.string.components_moving_and_joints_are_being), "assembly"),
}

/** Operations offered: a first extrude always makes a new body. */
@Suppress("UNUSED_PARAMETER")
fun allowedOperations(kind: DesignKind, bodies: Int): List<ExtrudeOp> =
    if (bodies == 0) listOf(ExtrudeOp.NewBody) else ExtrudeOp.entries

/** Which value the keypad is typing into. */
enum class ExtrudeField { Distance, Offset }

/** Everything the extrude panel edits. */
data class ExtrudeSettings(
    val operation: ExtrudeOp = ExtrudeOp.NewBody,
    val symmetric: Boolean = false,
    val flip: Boolean = false,
    val distanceText: String = "10",
    val offsetText: String = "0",
    val field: ExtrudeField = ExtrudeField.Distance,
    val fresh: Boolean = true, // first key replaces the value of the selected field
) {
    val distance get() = app.styluscad.model.Values.length(distanceText)

    /** A negative distance extrudes the other way, as if Flipped were toggled. */
    val effectiveFlip get() = flip xor ((distance ?: 0.0) < 0)
    val absoluteDistance get() = kotlin.math.abs(distance ?: 0.0)
    val offset get() = app.styluscad.model.Values.length(offsetText) ?: 0.0
    val offsetValid get() = offsetText.isEmpty() || offsetText == "-" || app.styluscad.model.Values.length(offsetText) != null

    /** For keeping in the timeline: tagged with the unit they were typed in. */
    fun stored() = copy(distanceText = app.styluscad.model.Values.storeLength(distanceText),
        offsetText = app.styluscad.model.Values.storeLength(offsetText.ifEmpty { "0" }))
    /** Back in the current unit, for editing. */
    fun shown() = copy(distanceText = app.styluscad.model.Values.showLength(distanceText),
        offsetText = app.styluscad.model.Values.showLength(offsetText))

    /** Applies a keypad key to whichever field is selected. */
    fun withKey(key: String, input: (String, Boolean, String) -> String): ExtrudeSettings = when (field) {
        ExtrudeField.Distance -> copy(distanceText = input(distanceText, fresh, key), fresh = false)
        ExtrudeField.Offset -> copy(offsetText = input(offsetText, fresh, key), fresh = false)
    }
}

/**
 * Extrude options and distance, with a keypad. Every change is previewed
 * by the caller; OK keeps it, Cancel throws it away.
 */
@Composable
fun ExtrudePanel(
    title: String,
    operations: List<ExtrudeOp>,
    settings: ExtrudeSettings,
    error: String?,
    colors: SketchColors,
    onChange: (ExtrudeSettings) -> Unit,
    onKey: (String) -> Unit,
    onCancel: () -> Unit,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .scaledWidth(280.dp)
            .background(colors.panel, shape)
            .border(1.5.dp, colors.line, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

        Label("Operation", colors)
        Segmented(operations.map { it.label }, settings.operation.label, colors) { label ->
            onChange(settings.copy(operation = ExtrudeOp.entries.first { it.label == label }))
        }

        Label("Direction", colors)
        Segmented(listOf(tx(R.string.one_side), "Symmetric"), if (settings.symmetric) "Symmetric" else tx(R.string.one_side), colors) {
            onChange(settings.copy(symmetric = it == "Symmetric"))
        }
        if (!settings.symmetric) {
            Segmented(listOf("Normal", "Flipped"), if (settings.flip) "Flipped" else "Normal", colors) {
                onChange(settings.copy(flip = it == "Flipped"))
            }
        }

        // Tap a value to type into it.
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            ValueBox(
                label = if (settings.symmetric) tx(R.string.total_distance) else "Distance",
                text = settings.distanceText,
                selected = settings.field == ExtrudeField.Distance,
                colors = colors,
            ) { onChange(settings.copy(field = ExtrudeField.Distance, fresh = true)) }
            ValueBox(
                label = tx(R.string.start_offset),
                text = settings.offsetText,
                selected = settings.field == ExtrudeField.Offset,
                colors = colors,
            ) { onChange(settings.copy(field = ExtrudeField.Offset, fresh = true)) }
        }
        if (error != null) Text(app.styluscad.engineText(error) ?: error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Keypad(
            allowNegative = true,
            colors = colors, onKey = onKey, onCancel = onCancel, onDone = onOk, doneLabel = "OK",
        )
    }
}

@Composable
internal fun RowScope.ValueBox(
    label: String,
    text: String,
    selected: Boolean,
    colors: SketchColors,
    unit: String = "mm",
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    val shownUnit = if (unit == "mm") app.styluscad.model.Design.unit.label else unit
    Column(
        Modifier
            .weight(1f)
            .background(if (selected) colors.panel else colors.border.copy(alpha = 0.35f), shape)
            .border(if (selected) 2.dp else 0.dp, if (selected) colors.line else Color.Transparent, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label.uppercase(), color = colors.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Text("${text.ifEmpty { "0" }} $shownUnit".trimEnd(), color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun Label(text: String, colors: SketchColors) {
    Text(app.styluscad.shown(text).uppercase(), color = colors.text, fontSize = 11.sp, fontWeight = FontWeight.Bold)
}

@Composable
internal fun Segmented(options: List<String>, selected: String, colors: SketchColors, onSelect: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(colors.border.copy(alpha = 0.35f), RoundedCornerShape(10.dp)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        for (option in options) {
            val on = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .background(if (on) colors.panel else Color.Transparent, RoundedCornerShape(8.dp))
                    .then(if (on) Modifier.border(1.dp, colors.line, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable { onSelect(option) },
            ) {
                Text(app.styluscad.shown(option), color = colors.text, fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
