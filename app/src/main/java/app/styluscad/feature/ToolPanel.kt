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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.heightIn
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
    Combine("Combine", 1),
    PressPull("Press/pull", 1),
    Draft("Draft", 1),
    Split("Split", 1),
    Mirror("Mirror", 1),
    Sweep("Sweep", 0),
    Loft("Loft", 0),
    Plane("Plane", 1),
    Measure("Measure", 7),
}

/** Hole sizes for metric screws (mm): clearance, tap drill, heat-set insert hole and depth, cap screw counterbore and depth. */
data class HoleSize(val name: String, val clearance: Double, val tap: Double, val insert: Double?, val insertDepth: Double?,
                    val bore: Double, val boreDepth: Double)

val HoleSizes = listOf(
    HoleSize("M2", 2.4, 1.6, 3.2, 4.0, 4.4, 2.3),
    HoleSize("M2.5", 2.9, 2.05, 3.6, 5.0, 5.5, 2.8),
    HoleSize("M3", 3.4, 2.5, 4.0, 5.7, 6.5, 3.4),
    HoleSize("M4", 4.5, 3.3, 5.6, 8.1, 8.0, 4.4),
    HoleSize("M5", 5.5, 4.2, 6.4, 9.5, 9.5, 5.4),
    HoleSize("M6", 6.6, 5.0, 8.0, 12.7, 11.0, 6.4),
    HoleSize("M8", 9.0, 6.8, null, null, 14.0, 8.6),
    HoleSize("M10", 11.0, 8.5, null, null, 17.5, 10.6),
)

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
    /** Combine: the body to keep (component and a point on it). */
    val target: Ref? = null,
    /** Plane on a face: the face's plane (component coordinates). */
    val planeBase: DoubleArray? = null,
    /** Split: construction planes to offer, by name. */
    val planeNames: List<String> = emptyList(),
    /** Sweep (profile, then path) and Loft (sections in order): the sketches tapped. */
    val sketches: List<app.styluscad.sketch.Sketch> = emptyList(),
    /** Sweep: the tapped piece of the path sketch (its chain is the path). */
    val pathPiece: Int = -1,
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
        SolidTool.Revolve -> listOf("Operation" to emptyList(), "Axis" to listOf(tx(R.string.u_axis), tx(R.string.v_axis), tx(R.string.sketch_line)))
        SolidTool.Hole -> listOf("Depth" to listOf("Distance", tx(R.string.through_all)), "Type" to listOf("Plain", "Counterbore"))
        SolidTool.Pattern -> listOf("Type" to listOf("Row", "Round"), "Axis" to listOf("X", "Y", "Z"), "Result" to listOf(tx(R.string.new_bodies), "Join"))
        SolidTool.Combine -> listOf("Operation" to listOf("Join", "Cut", "Intersect"), "Tools" to listOf(tx(R.string.use_up), "Keep"))
        SolidTool.Draft -> listOf("Pull" to listOf("X", "Y", "Z"))
        SolidTool.Split -> listOf("Plane" to (listOf("XY", "XZ", "YZ") + planeNames))
        SolidTool.Mirror -> listOf("Plane" to (listOf("XY", "XZ", "YZ") + planeNames), "Result" to listOf(tx(R.string.new_body), "Join"))
        SolidTool.Sweep, SolidTool.Loft -> listOf("Result" to listOf(tx(R.string.new_body), "Join", "Cut"))
        SolidTool.Plane -> listOf("Base" to listOf("XY", "XZ", "YZ", "Face"))
        else -> emptyList()
    }

    /** Fields that apply with the current options. */
    val shownFields: List<Int> get() = when (tool) {
        SolidTool.Split, SolidTool.Mirror -> if (option("Plane") in listOf("XY", "XZ", "YZ")) listOf(0) else emptyList()
        SolidTool.Hole -> buildList {
            add(0)
            if (option("Depth") != tx(R.string.through_all)) add(1)
            if (option("Type") == "Counterbore") { add(2); add(3) }
        }
        else -> fields.indices.toList()
    }

    /** What to tap next, or null when nothing is needed. */
    val prompt: String? get() = when (tool) {
        SolidTool.Revolve -> if (revolve.axis == 2 && revolve.line == null) tx(R.string.tap_a_line_of_the_sketch_2) else null
        SolidTool.Fillet, SolidTool.Chamfer -> if (refs.isEmpty()) if (tool == SolidTool.Fillet) tx(R.string.tap_the_edges_to_round) else tx(R.string.tap_the_edges_to_bevel) else tx(R.string.edge_s_tap_more_or_tap, (refs.size))
        SolidTool.Shell -> if (refs.isEmpty()) tx(R.string.tap_faces_to_leave_open_none) else tx(R.string.open_face_s, (refs.size))
        SolidTool.Hole -> if (holeFrame == null) tx(R.string.tap_the_face_where_the_hole) else tx(R.string.tap_again_to_move_it)
        SolidTool.Pattern -> if (refs.isEmpty()) tx(R.string.tap_the_body_to_copy) else tx(R.string.body_chosen_tap_another_to_change)
        SolidTool.Measure -> if (refs.isEmpty()) tx(R.string.tap_a_face_edge_or_corner) else null
        SolidTool.Combine -> if (target == null) tx(R.string.tap_the_body_to_keep_the) else tx(R.string.tool_body_s_tap_bodies_to, (refs.size))
        SolidTool.PressPull -> if (refs.isEmpty()) tx(R.string.tap_a_flat_face_positive_pulls) else tx(R.string.face_chosen_tap_another_to_change)
        SolidTool.Draft -> if (refs.isEmpty()) tx(R.string.tap_the_side_faces_to_tilt) else "${refs.size} face(s)"
        SolidTool.Split -> if (refs.isEmpty()) tx(R.string.tap_the_body_to_split) else tx(R.string.body_chosen_tap_another_to_change)
        SolidTool.Mirror -> if (refs.isEmpty()) tx(R.string.tap_the_body_to_mirror) else tx(R.string.body_chosen_tap_another_to_change)
        SolidTool.Sweep -> when {
            sketches.isEmpty() -> tx(R.string.tap_the_profile_sketch_a_closed)
            sketches.size == 1 -> tx(R.string.now_tap_the_path_a_line)
            else -> tx(R.string.profile_along_tap_again_to_start, (sketches[0].label), (sketches[1].label))
        }
        SolidTool.Loft -> if (sketches.size < 2) tx(R.string.tap_the_sketches_to_loft_through, (sketches.size))
            else tx(R.string.loft_sections, sketches.size, sketches.joinToString(" → ") { it.label })
        SolidTool.Plane -> if (option("Base") == "Face" && planeBase == null) tx(R.string.tap_a_flat_face_to_start) else null
    }

    companion object {
        /** A field starting at the value the tool was last used with. */
        private fun f(tool: SolidTool, label: String, default: String, unit: String) =
            ToolField(label, app.styluscad.model.LastValues.get("tool:${tool.name}:$label", unit, default), unit)

        /** Keeps the typed values for next time. */
        fun remember(t: ToolState) = t.fields.forEach { app.styluscad.model.LastValues.keep("tool:${t.tool.name}:${it.label}", it.unit, it.text) }

        fun start(tool: SolidTool, componentId: Int): ToolState = when (tool) {
            SolidTool.Revolve -> ToolState(tool, listOf(f(tool, "Angle", "360", "°")), componentId = componentId)
            SolidTool.Fillet -> ToolState(tool, listOf(f(tool, "Radius", "2", "mm")), componentId = componentId)
            SolidTool.Chamfer -> ToolState(tool, listOf(f(tool, "Distance", "1", "mm")), componentId = componentId)
            SolidTool.Shell -> ToolState(tool, listOf(f(tool, "Wall", "2", "mm")), componentId = componentId)
            SolidTool.Hole -> ToolState(tool, listOf(
                f(tool, "Diameter", "5", "mm"), f(tool, "Depth", "10", "mm"),
                f(tool, tx(R.string.bore), "9", "mm"), f(tool, tx(R.string.bore_depth), "3", "mm"),
            ), options = mapOf("Depth" to "Distance", "Type" to "Plain"), componentId = componentId)
            SolidTool.Pattern -> ToolState(tool, listOf(f(tool, "Count", "3", ""), f(tool, "Spacing", "20", "mm")),
                options = mapOf("Type" to "Row", "Axis" to "X", "Result" to tx(R.string.new_bodies)), componentId = componentId)
            SolidTool.Measure -> ToolState(tool, emptyList(), componentId = componentId)
            SolidTool.Combine -> ToolState(tool, emptyList(), options = mapOf("Operation" to "Join", "Tools" to tx(R.string.use_up)), componentId = componentId)
            SolidTool.PressPull -> ToolState(tool, listOf(f(tool, "Distance", "5", "mm")), componentId = componentId)
            SolidTool.Draft -> ToolState(tool, listOf(f(tool, "Angle", "3", "°")), options = mapOf("Pull" to "Z"), componentId = componentId)
            SolidTool.Split -> ToolState(tool, listOf(f(tool, "Offset", "0", "mm")), options = mapOf("Plane" to "XY"), componentId = componentId)
            SolidTool.Mirror -> ToolState(tool, listOf(f(tool, "Offset", "0", "mm")), options = mapOf("Plane" to "YZ", "Result" to tx(R.string.new_body)), componentId = componentId)
            SolidTool.Sweep, SolidTool.Loft -> ToolState(tool, emptyList(), options = mapOf("Result" to tx(R.string.new_body)), componentId = componentId)
            SolidTool.Plane -> ToolState(tool, listOf(f(tool, "Offset", "10", "mm"), f(tool, "Tilt", "0", "°")),
                options = mapOf("Base" to "XY"), componentId = componentId)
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
        modifier.scaledWidth(290.dp).background(colors.panel, shape).border(1.5.dp, colors.line, shape).padding(12.dp),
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
                        f[1] = if (choice == "Round") ToolField(tx(R.string.total_angle), "360", "°") else ToolField("Spacing", "20", "mm")
                        next = next.copy(fields = f, options = axisDefault(choice, next), field = 0, fresh = true)
                    }
                    onChange(next)
                }
            }
        }

        if (state.tool == SolidTool.Measure) {
            state.measureText?.let { Text(it, color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = { onChange(state.copy(refs = emptyList(), measureText = null)) }) { Text(tx(R.string.clear)) }
                TextButton(onClick = onCancel) { Text(tx(R.string.close)) }
            }
            return@Column
        }

        // Ready-made screw holes.
        if (state.tool == SolidTool.Hole) {
            Label(tx(R.string.screw_size_fills_the_values), colors)
            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (fit in listOf("Clearance", tx(R.string.tap_drill), "Insert", tx(R.string.cap_screw))) {
                    SmallChip(fit, state.option("Fit").ifEmpty { "Clearance" } == fit, colors) { onChange(state.copy(options = state.options + ("Fit" to fit))) }
                }
            }
            Row(Modifier.horizontalScroll(androidx.compose.foundation.rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (size in HoleSizes) SmallChip(size.name, false, colors) { onChange(holePreset(state, size)) }
            }
            if (state.option("Fit") == "Insert") Text(tx(R.string.insert_sizes_are_typical_check_your), color = colors.muted, fontSize = 11.sp)
        }

        val shown = state.shownFields
        if (state.fields.isEmpty() || shown.isEmpty()) {
            if (error != null) Text(app.styluscad.engineText(error) ?: error, color = Color(0xFFFF9F43), fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onCancel) { Text(tx(R.string.cancel)) }
                TextButton(onClick = onOk) { Text(tx(R.string.ok)) }
            }
            return@Column
        }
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
        if (error != null) Text(app.styluscad.engineText(error) ?: error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Keypad(true, colors, onKey = onKey, onCancel = onCancel, onDone = onOk, doneLabel = "OK")
    }
}

@Composable
private fun SmallChip(label: String, on: Boolean, colors: SketchColors, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    androidx.compose.foundation.layout.Box(
        contentAlignment = androidx.compose.ui.Alignment.Center,
        modifier = Modifier
            .heightIn(min = 40.dp)
            .background(if (on) colors.line.copy(alpha = 0.25f) else colors.border.copy(alpha = 0.35f), shape)
            .then(if (on) Modifier.border(1.dp, colors.line, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
    ) {
        Text(app.styluscad.shown(label), color = colors.text, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

/** Fills the hole values for a screw size, shown in the current unit. */
private fun holePreset(state: ToolState, size: HoleSize): ToolState {
    val fmt = app.styluscad.model.Values::fmtLength
    val f = state.fields.toMutableList()
    var options = state.options
    when (state.option("Fit").ifEmpty { "Clearance" }) {
        tx(R.string.tap_drill) -> { f[0] = f[0].copy(text = fmt(size.tap)); options = options + ("Type" to "Plain") }
        "Insert" -> {
            f[0] = f[0].copy(text = fmt(size.insert ?: size.clearance))
            size.insertDepth?.let { f[1] = f[1].copy(text = fmt(it)); options = options + ("Depth" to "Distance") }
            options = options + ("Type" to "Plain")
        }
        tx(R.string.cap_screw) -> {
            f[0] = f[0].copy(text = fmt(size.clearance))
            f[2] = f[2].copy(text = fmt(size.bore)); f[3] = f[3].copy(text = fmt(size.boreDepth))
            options = options + ("Type" to "Counterbore")
        }
        else -> { f[0] = f[0].copy(text = fmt(size.clearance)); options = options + ("Type" to "Plain") }
    }
    return state.copy(fields = f, options = options + ("Fit" to state.option("Fit").ifEmpty { "Clearance" }), field = 0, fresh = true)
}

/** Round patterns usually turn round Z. */
@Suppress("UNUSED_PARAMETER")
private fun axisDefault(type: String, s: ToolState): Map<String, String> =
    if (type == "Round") s.options + ("Axis" to "Z") else s.options

/** Section view options: which axis it cuts across, and which side stays. */
@Composable
fun SectionOptions(axis: Int, flip: Boolean, colors: SketchColors, onAxis: (Int) -> Unit, onFlip: (Boolean) -> Unit) {
    Label(tx(R.string.cut_across), colors)
    Segmented(listOf("X", "Y", "Z"), listOf("X", "Y", "Z")[axis], colors) { onAxis(listOf("X", "Y", "Z").indexOf(it)) }
    Label("Keep", colors)
    Segmented(listOf("Below", "Above"), if (flip) "Above" else "Below", colors) { onFlip(it == "Above") }
}

@Composable
fun androidx.compose.foundation.layout.RowScope.SectionValueBox(text: String, colors: SketchColors) {
    ValueBox("Position", text, true, colors) {}
}
