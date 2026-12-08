package app.styluscad.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.sketch.Keypad
import app.styluscad.sketch.SketchColors

/** The solid tools that work by tapping the model, plus Revolve. */
enum class SolidTool(val label: String, val selectKinds: Int) {
    Revolve("Revolve", 0),
    Fillet("Fillet", 2),
    Chamfer("Chamfer", 2),
    Shell("Shell", 1),
    Hole("Hole", 1),
    Pattern("Pattern", 1),
    Measure("Measure", 7),
}

/** A number the panel edits. */
data class ToolField(val label: String, val text: String, val unit: String)

/**
 * Everything a tool panel edits: typed values, option choices, what has been
 * tapped on the model, and which timeline step is being changed (-1 = new).
 */
data class ToolState(
    val tool: SolidTool,
    val fields: List<ToolField>,
    val options: Map<String, String> = emptyMap(),
    val refs: List<Ref> = emptyList(),
    val holeFrame: DoubleArray? = null,
    val componentId: Int = 0,
    val revolve: RevolveSettings = RevolveSettings(),
    val field: Int = 0,
    val fresh: Boolean = true,
    val editing: Int = -1,
    val measureText: String? = null,
) {
    /** A field's value: mm for lengths (unit "mm"), plain otherwise. */
    fun value(i: Int): Double? = fields.getOrNull(i)?.let {
        if (it.unit == "mm") app.styluscad.model.Values.length(it.text) else app.styluscad.model.Values.number(it.text)
    }
    /** A field's text as kept in the timeline. */
    fun stored(i: Int): String = fields[i].let { if (it.unit == "mm") app.styluscad.model.Values.storeLength(it.text) else it.text }
    fun option(key: String) = options[key] ?: ""

    fun withKey(key: String, input: (String, Boolean, String) -> String): ToolState {
        if (fields.isEmpty()) return this
        val list = fields.toMutableList()
        list[field] = list[field].copy(text = input(list[field].text, fresh, key))
        return copy(fields = list, fresh = false)
    }

    /** The option rows shown: key, choices. */
    val optionRows: List<Pair<String, List<String>>> get() = when (tool) {
        SolidTool.Revolve -> listOf("Operation" to emptyList(), "Axis" to listOf("U axis", "V axis", "Sketch line"))
        SolidTool.Hole -> listOf("Depth" to listOf("Distance", "Through all"), "Type" to listOf("Plain", "Counterbore"))
        SolidTool.Pattern -> listOf("Type" to listOf("Row", "Round"), "Axis" to listOf("X", "Y", "Z"), "Result" to listOf("New bodies", "Join"))
        else -> emptyList()
    }

    /** Fields that apply with the current options. */
    val shownFields: List<Int> get() = when (tool) {
        SolidTool.Hole -> buildList {
            add(0)
            if (option("Depth") != "Through all") add(1)
            if (option("Type") == "Counterbore") { add(2); add(3) }
        }
        else -> fields.indices.toList()
    }

    /** What to tap next, or null when nothing is needed. */
    val prompt: String? get() = when (tool) {
        SolidTool.Revolve -> if (revolve.axis == 2 && revolve.line == null) "Tap a line of the sketch to turn round." else null
        SolidTool.Fillet, SolidTool.Chamfer -> if (refs.isEmpty()) "Tap the edges to ${if (tool == SolidTool.Fillet) "round" else "bevel"}." else "${refs.size} edge(s) · tap more, or tap one again to drop it"
        SolidTool.Shell -> if (refs.isEmpty()) "Tap faces to leave open (none = closed hollow)." else "${refs.size} open face(s)"
        SolidTool.Hole -> if (holeFrame == null) "Tap the face where the hole goes." else "Tap again to move it."
        SolidTool.Pattern -> if (refs.isEmpty()) "Tap the body to copy." else "Body chosen · tap another to change"
        SolidTool.Measure -> if (refs.isEmpty()) "Tap a face, edge or corner. Tap a second to measure between them." else null
    }

    companion object {
        fun start(tool: SolidTool, componentId: Int): ToolState = when (tool) {
            SolidTool.Revolve -> ToolState(tool, listOf(ToolField("Angle", "360", "°")), componentId = componentId)
            SolidTool.Fillet -> ToolState(tool, listOf(ToolField("Radius", "2", "mm")), componentId = componentId)
            SolidTool.Chamfer -> ToolState(tool, listOf(ToolField("Distance", "1", "mm")), componentId = componentId)
            SolidTool.Shell -> ToolState(tool, listOf(ToolField("Wall", "2", "mm")), componentId = componentId)
            SolidTool.Hole -> ToolState(tool, listOf(
                ToolField("Diameter", "5", "mm"), ToolField("Depth", "10", "mm"),
                ToolField("Bore ⌀", "9", "mm"), ToolField("Bore depth", "3", "mm"),
            ), options = mapOf("Depth" to "Distance", "Type" to "Plain"), componentId = componentId)
            SolidTool.Pattern -> ToolState(tool, listOf(ToolField("Count", "3", ""), ToolField("Spacing", "20", "mm")),
                options = mapOf("Type" to "Row", "Axis" to "X", "Result" to "New bodies"), componentId = componentId)
            SolidTool.Measure -> ToolState(tool, emptyList(), componentId = componentId)
        }
    }
}

/**
 * Panel for Revolve, Fillet, Chamfer, Shell, Hole, Pattern and Measure:
 * what to tap, options, values with a keypad, Cancel/OK.
 */
@Composable
fun ToolPanel(
    state: ToolState,
    title: String,
    operations: List<ExtrudeOp>,
    error: String?,
    colors: SketchColors,
    onChange: (ToolState) -> Unit,
    onKey: (String) -> Unit,
    onCancel: () -> Unit,
    onOk: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.width(290.dp).background(colors.panel, shape).border(1.5.dp, colors.line, shape).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        state.prompt?.let { Text(it, color = colors.muted, fontSize = 12.sp) }

        for ((key, choices) in state.optionRows) {
            if (state.tool == SolidTool.Revolve && key == "Operation") {
                Label("Operation", colors)
                Segmented(operations.map { it.label }, state.revolve.operation.label, colors) { label ->
                    onChange(state.copy(revolve = state.revolve.copy(operation = ExtrudeOp.entries.first { it.label == label })))
                }
                continue
            }
            Label(key, colors)
            val selected = if (state.tool == SolidTool.Revolve) choices[state.revolve.axis] else state.option(key)
            Segmented(choices, selected, colors) { choice ->
                if (state.tool == SolidTool.Revolve) {
                    onChange(state.copy(revolve = state.revolve.copy(axis = choices.indexOf(choice))))
                } else {
                    var next = state.copy(options = state.options + (key to choice))
                    // Round patterns spread over an angle, rows over a distance.
                    if (state.tool == SolidTool.Pattern && key == "Type") {
                        val f = next.fields.toMutableList()
                        f[1] = if (choice == "Round") ToolField("Total angle", "360", "°") else ToolField("Spacing", "20", "mm")
                        next = next.copy(fields = f, options = axisDefault(choice, next), field = 0, fresh = true)
                    }
                    onChange(next)
                }
            }
        }

        if (state.tool == SolidTool.Measure) {
            state.measureText?.let { Text(it, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onChange(state.copy(refs = emptyList(), measureText = null)) }) { Text("Clear") }
                TextButton(onClick = onCancel) { Text("Close") }
            }
            return@Column
        }

        val shown = state.shownFields
        for (row in shown.chunked(2)) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in row) {
                    val f = state.fields[i]
                    ValueBox(f.label, f.text, state.field == i, colors, unit = f.unit) {
                        onChange(state.copy(field = i, fresh = true))
                    }
                }
            }
        }
        if (error != null) Text(error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Keypad(true, colors, onKey = onKey, onCancel = onCancel, onDone = onOk, doneLabel = "OK")
    }
}

/** Round patterns usually turn round Z. */
@Suppress("UNUSED_PARAMETER")
private fun axisDefault(type: String, s: ToolState): Map<String, String> =
    if (type == "Round") s.options + ("Axis" to "Z") else s.options
