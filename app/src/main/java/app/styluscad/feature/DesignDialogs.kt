package app.styluscad.feature

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.model.Design
import app.styluscad.model.LengthUnit
import app.styluscad.model.Parameter
import app.styluscad.model.Values
import app.styluscad.sketch.SketchColors

/** One editable row of the parameter table. */
private class ParamRow(name: String, value: String, length: Boolean, comment: String) {
    var name by mutableStateOf(name)
    var value by mutableStateOf(value)
    var length by mutableStateOf(length)
    var comment by mutableStateOf(comment)
}

/**
 * The parameter table: names and values (lengths in the current unit, or
 * plain numbers), with comments. Values may use other parameters. Apply
 * rebuilds everything that uses them.
 */
@Composable
fun ParametersDialog(colors: SketchColors, onDismiss: () -> Unit, onApply: (List<Parameter>) -> Unit) {
    val rows = remember {
        mutableStateListOf<ParamRow>().apply {
            Design.parameters.forEach { p ->
                add(ParamRow(p.name, if (p.length) Values.showLength(p.text) else p.text, p.length, p.comment))
            }
        }
    }
    var error by remember { mutableStateOf<String?>(null) }

    fun check(): List<Parameter>? {
        val names = HashSet<String>()
        val list = ArrayList<Parameter>()
        for (r in rows) {
            val n = r.name.trim()
            if (n.isEmpty() && r.value.isBlank()) continue
            if (!Regex("[A-Za-z][A-Za-z0-9_]*").matches(n)) { error = "\"$n\": names start with a letter and use letters, digits or _."; return null }
            if (!names.add(n)) { error = "\"$n\" is used twice."; return null }
            list += Parameter(n, if (r.length) Values.storeLength(r.value.trim()) else r.value.trim(), r.length, r.comment.trim())
        }
        // Every value must work out (with the new table in place).
        val old = Design.parameters.toList()
        Design.parameters.clear(); Design.parameters.addAll(list)
        val bad = list.firstOrNull { p -> (if (p.length) Values.length(p.text) else Values.number(p.text)) == null }
        Design.parameters.clear(); Design.parameters.addAll(old)
        if (bad != null) { error = "\"${bad.name}\" doesn't work out to a number. Check its value and the names it uses."; return null }
        return list
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { check()?.let(onApply) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Parameters") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Use a name instead of a number in any value box (ƒx key), e.g. wall or wall*2. " +
                    "Lengths are in ${Design.unit.label}.", fontSize = 13.sp)
                rows.forEachIndexed { i, r ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(r.name, { r.name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.width(130.dp))
                            OutlinedTextField(r.value, { r.value = it }, label = { Text(if (r.length) "Value (${Design.unit.label})" else "Value") },
                                singleLine = true, modifier = Modifier.width(150.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(r.comment, { r.comment = it }, label = { Text("Comment") }, singleLine = true, modifier = Modifier.width(180.dp))
                            Text(if (r.length) "Length" else "Number", fontSize = 13.sp)
                            Switch(r.length, { r.length = it })
                            TextButton(onClick = { rows.removeAt(i) }) { Text("Delete", color = Color(0xFFE5534B)) }
                        }
                    }
                }
                TextButton(onClick = { rows += ParamRow("", "", true, "") }) { Text("+ Add parameter") }
                error?.let { Text(it, color = Color(0xFFFF9F43), fontSize = 13.sp) }
            }
        },
    )
}

/** App settings: units, grid, theme, autosave and where files are saved. */
@Composable
fun SettingsDialog(
    colors: SketchColors,
    saveLocation: String,
    onPickFolder: () -> Unit,
    onResetFolder: () -> Unit,
    onDismiss: () -> Unit,
) {
    val settings = app.styluscad.model.AppSettings
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Settings") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Label("Units", colors)
                Segmented(LengthUnit.entries.map { it.title }, Design.unit.title, colors) { title ->
                    val u = LengthUnit.entries.first { it.title == title }
                    Design.unit = u
                    Design.gridStep = 0.0
                    settings.updateUnit(u)
                }
                Text("Values you've already typed keep their size; only how they're shown changes. New designs start in this unit.",
                    color = colors.muted, fontSize = 12.sp)

                Label("Sketch grid", colors)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Snap pen points to the grid", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(Design.gridSnap, { Design.gridSnap = it })
                }
                val steps: List<Pair<String, Double>> = when (Design.unit) {
                    LengthUnit.MM -> listOf("Auto" to 0.0, "0.5" to 0.5, "1" to 1.0, "5" to 5.0, "10" to 10.0)
                    LengthUnit.CM -> listOf("Auto" to 0.0, "0.1" to 1.0, "0.5" to 5.0, "1" to 10.0, "5" to 50.0)
                    LengthUnit.IN -> listOf("Auto" to 0.0, "1/16" to 25.4 / 16, "1/8" to 25.4 / 8, "1/4" to 6.35, "1" to 25.4)
                }
                Segmented(steps.map { it.first }, steps.firstOrNull { kotlin.math.abs(it.second - Design.gridStep) < 1e-9 }?.first ?: "Auto", colors) { label ->
                    Design.gridStep = steps.first { it.first == label }.second
                }
                Text("Auto follows the zoom. Step in ${Design.unit.label}.", color = colors.muted, fontSize = 12.sp)

                Label("Theme", colors)
                Segmented(listOf("Dark", "Light"), if (settings.dark) "Dark" else "Light", colors) { settings.updateDark(it == "Dark") }

                Label("Pen", colors)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Side button undoes the last step", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Switch(settings.penButtonUndo, { settings.updatePenButtonUndo(it) })
                }

                Label("Autosave", colors)
                Segmented(settings.autosaveChoices.map { if (it == 0) "Off" else "$it min" },
                    if (settings.autosaveMinutes == 0) "Off" else "${settings.autosaveMinutes} min", colors) { label ->
                    settings.updateAutosave(if (label == "Off") 0 else label.removeSuffix(" min").toInt())
                }
                Text(
                    if (settings.autosaveMinutes == 0) "Off: after a crash, unsaved work is lost."
                    else "Unsaved work is kept inside the app and offered back after a crash. Your own files aren't touched.",
                    color = colors.muted, fontSize = 12.sp,
                )

                Label("Save location", colors)
                Text(saveLocation, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onPickFolder) { Text("Change folder…") }
                    if (settings.saveFolder != null) TextButton(onClick = onResetFolder) { Text("Use Downloads") }
                }
                Text("Projects and exports go here. Pick any folder, on the phone or an SD card. Save project as… still lets you choose each time.",
                    color = colors.muted, fontSize = 12.sp)
            }
        },
    )
}
