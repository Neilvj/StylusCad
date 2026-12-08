package app.styluscad.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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

enum class ExtrudeOp(val label: String, val code: Int) { NewBody("New body", 0), Join("Join", 1), Cut("Cut", 2) }

/** Everything the extrude panel edits. */
data class ExtrudeSettings(
    val operation: ExtrudeOp = ExtrudeOp.NewBody,
    val symmetric: Boolean = false,
    val flip: Boolean = false,
    val distanceText: String = "10",
    val fresh: Boolean = true, // first key replaces the distance
)

/**
 * Extrude options and distance, with a keypad. Every change is previewed
 * by the caller; OK keeps it, Cancel throws it away.
 */
@Composable
fun ExtrudePanel(
    title: String,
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
            .width(260.dp)
            .background(colors.panel, shape)
            .border(1.5.dp, colors.line, shape)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)

        Label("Operation", colors)
        Segmented(ExtrudeOp.entries.map { it.label }, settings.operation.label, colors) { label ->
            onChange(settings.copy(operation = ExtrudeOp.entries.first { it.label == label }))
        }

        Label("Direction", colors)
        Segmented(listOf("One side", "Symmetric"), if (settings.symmetric) "Symmetric" else "One side", colors) {
            onChange(settings.copy(symmetric = it == "Symmetric"))
        }
        if (!settings.symmetric) {
            Segmented(listOf("Normal", "Flipped"), if (settings.flip) "Flipped" else "Normal", colors) {
                onChange(settings.copy(flip = it == "Flipped"))
            }
        }

        Label(if (settings.symmetric) "Total distance" else "Distance", colors)
        Box(
            Modifier.fillMaxWidth().background(colors.border.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text("${settings.distanceText.ifEmpty { "0" }} mm", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        }
        if (error != null) Text(error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Keypad(allowNegative = false, colors = colors, onKey = onKey, onCancel = onCancel, onDone = onOk, doneLabel = "OK")
    }
}

@Composable
private fun Label(text: String, colors: SketchColors) {
    Text(text.uppercase(), color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
private fun Segmented(options: List<String>, selected: String, colors: SketchColors, onSelect: (String) -> Unit) {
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
                    .height(44.dp)
                    .background(if (on) colors.panel else Color.Transparent, RoundedCornerShape(8.dp))
                    .then(if (on) Modifier.border(1.dp, colors.line, RoundedCornerShape(8.dp)) else Modifier)
                    .clickable { onSelect(option) },
            ) {
                Text(option, color = if (on) colors.text else colors.muted, fontSize = 13.sp,
                    fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
    }
}
