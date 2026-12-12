package app.styluscad.sketch

import app.styluscad.scaledWidth
import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Options for the tap tools while sketching: which constraint to add,
 * what to do with a selection, and the offset distance.
 */
@Composable
fun SketchToolOptions(controller: SketchController, colors: SketchColors, modifier: Modifier = Modifier) {
    @Suppress("UNUSED_VARIABLE") val version = controller.version
    val shape = RoundedCornerShape(14.dp)
    val panel = Modifier.background(colors.panel, shape).border(1.dp, colors.border, shape).padding(8.dp)
    // Mirror: waiting for the line.
    if (controller.mirrorPending) {
        Row(modifier.then(panel), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tx(R.string.tap_the_line_to_mirror_across), color = colors.text, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
            Chip(tx(R.string.cancel), false, colors) { controller.cancelPicks() }
        }
        return
    }
    // Pattern of the selection: row or round, with a live preview.
    if (controller.patternOpen && controller.selection.isNotEmpty()) {
        var round by remember { mutableStateOf(false) }
        var alongV by remember { mutableStateOf(false) }
        var countText by remember { mutableStateOf("3") }
        var spacingText by remember { mutableStateOf("20") }
        var field by remember { mutableStateOf(0) }
        var fresh by remember { mutableStateOf(true) }
        fun spacing() = if (round) app.styluscad.model.Values.number(spacingText) else app.styluscad.model.Values.length(spacingText)
        androidx.compose.runtime.LaunchedEffect(round, alongV, countText, spacingText) {
            controller.previewPattern(round, alongV, app.styluscad.model.Values.number(countText)?.toInt(), spacing())
        }
        Column(modifier.scaledWidth(280.dp).then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tx(R.string.pattern_of_piece_s, (controller.selection.size)), color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip(tx(R.string.row), !round, colors) { round = false; spacingText = "20"; fresh = true }
                Chip(tx(R.string.round), round, colors) { round = true; spacingText = "360"; fresh = true }
                if (!round) {
                    Chip(tx(R.string.along_u), !alongV, colors) { alongV = false }
                    Chip(tx(R.string.along_v), alongV, colors) { alongV = true }
                }
            }
            if (round) Text(tx(R.string.round_the_sketch_origin), color = colors.muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadField("Count", countText, "", field == 0, colors, Modifier.weight(1f)) { field = 0; fresh = true }
                PadField(if (round) tx(R.string.total_angle) else "Spacing", spacingText,
                    if (round) "°" else app.styluscad.model.Design.unit.label, field == 1, colors, Modifier.weight(1f)) { field = 1; fresh = true }
            }
            Keypad(true, colors, onKey = { k ->
                if (field == 0) countText = padInput(countText, fresh, k) else spacingText = padInput(spacingText, fresh, k)
                fresh = false
            }, onCancel = { controller.cancelPicks() }, onDone = {
                val c = app.styluscad.model.Values.number(countText)?.toInt()
                val sp = spacing()
                if (c == null || sp == null) controller.message = tx(R.string.count_and_spacing_need_numbers)
                else controller.applyPattern(round, alongV, c, sp)
            }, doneLabel = "OK")
        }
        return
    }
    // Something selected (with any tool): what can be done with it.
    val chosen = controller.selection.toList()
    if (chosen.isNotEmpty()) {
        val sel = chosen.last()
        Column(modifier.then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val what = if (chosen.size > 1) "${chosen.size} pieces" else when (sel) {
                is SketchEntity.Line -> "Line"; is SketchEntity.Circle -> "Circle"; is SketchEntity.Arc -> "Arc"; is SketchEntity.Spline -> "Spline"
            }
            Text(tx(R.string.selected_tap_to_add_or_drop, (what)), color = colors.muted, fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip(tx(R.string.select_shape), false, colors) { controller.selectShapes() }
                Chip(tx(R.string.select_all), false, colors) { controller.selectAll() }
                if (chosen.size == 1) Chip(tx(R.string.dimension), false, colors) { controller.showDimensions(sel); controller.selected = null }
                if (chosen.size == 2 && chosen.all { it is SketchEntity.Line }) Chip(tx(R.string.angle_between), false, colors) {
                    controller.dimensionAngleBetween(chosen[0] as SketchEntity.Line, chosen[1] as SketchEntity.Line)
                }
                if (chosen.size == 2) {
                    Chip(tx(R.string.horizontal_distance), false, colors) { controller.distanceBetweenSelected(horizontal = true) }
                    Chip(tx(R.string.vertical_distance), false, colors) { controller.distanceBetweenSelected(horizontal = false) }
                }
                if (chosen.any { it is SketchEntity.Line }) {
                    Chip(tx(R.string.horizontal_2), false, colors) { controller.constrainSelected(ConstraintTool.Horizontal) }
                    Chip(tx(R.string.vertical_2), false, colors) { controller.constrainSelected(ConstraintTool.Vertical) }
                }
                if (chosen.size == 1 && sel is SketchEntity.Line) {
                    Chip(tx(R.string.parallel), false, colors) { controller.constrainSelected(ConstraintTool.Parallel) }
                    Chip(tx(R.string.perpendicular), false, colors) { controller.constrainSelected(ConstraintTool.Perpendicular) }
                }
                Chip(if (chosen.size > 1) "Equal" else tx(R.string.equal), false, colors) { controller.constrainSelected(ConstraintTool.Equal) }
                if (chosen.size == 1) {
                    Chip(tx(R.string.tangent), false, colors) { controller.constrainSelected(ConstraintTool.Tangent) }
                    if (sel !is SketchEntity.Line) Chip(tx(R.string.concentric), false, colors) { controller.constrainSelected(ConstraintTool.Concentric) }
                }
                Chip(if (chosen.all { it.construction }) tx(R.string.normal_line) else "Construction", false, colors) { controller.toggleConstruction() }
                Chip(tx(R.string.mirror), false, colors) { controller.mirrorPending = true; controller.message = tx(R.string.tap_the_line_to_mirror_across) }
                Chip(tx(R.string.pattern), false, colors) { controller.patternOpen = true }
                Chip(tx(R.string.delete_2), false, colors) { controller.deleteSelected() }
                Chip(tx(R.string.remove_constraints), false, colors) { controller.clearSelectedConstraints() }
            }
        }
        return
    }
    when (controller.tool) {
        SketchTool.Constraint -> Column(modifier.then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                ConstraintTool.entries.forEach { c ->
                    Chip(c.label, c == controller.constraintTool, colors) {
                        controller.constraintTool = c
                        controller.cancelPicks()
                    }
                }
            }
            Text(controller.constraintTool.hint + if (controller.picks.isNotEmpty()) tx(R.string.tapped, (controller.picks.size)) else "",
                color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
        }
        SketchTool.Select -> Row(modifier.then(panel), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(tx(R.string.tap_pieces_or_drag_a_box_2),
                color = colors.muted, fontSize = 12.sp, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp))
            Chip(tx(R.string.select_all), false, colors) { controller.selectAll() }
        }
        SketchTool.Trim -> Hint(tx(R.string.tap_the_piece_of_a_line), colors, modifier.then(panel))
        SketchTool.Dimension -> Hint(tx(R.string.tap_a_line_circle_or_arc_3), colors, modifier.then(panel))
        SketchTool.Arc -> ModeBar(ArcMode.entries.map { it.label }, controller.arcMode.label, colors, modifier.then(panel),
            if (controller.arcMode == ArcMode.Tangent) tx(R.string.start_on_the_free_end_of)
            else tx(R.string.draw_one_stroke_start_bend_end)) { l -> controller.arcMode = ArcMode.entries.first { it.label == l } }
        SketchTool.Circle -> ModeBar(CircleMode.entries.map { it.label }, controller.circleMode.label, colors, modifier.then(panel),
            when (controller.circleMode) {
                CircleMode.Center -> tx(R.string.drag_from_the_centre_out_to)
                CircleMode.TwoPoint -> tx(R.string.drag_across_the_stroke_is_the)
                CircleMode.ThreePoint -> tx(R.string.draw_one_stroke_through_three_points)
            }) { l -> controller.circleMode = CircleMode.entries.first { it.label == l } }
        SketchTool.Rectangle -> ModeBar(RectMode.entries.map { it.label }, controller.rectMode.label, colors, modifier.then(panel),
            if (controller.rectMode == RectMode.Center) tx(R.string.drag_from_the_centre_to_a) else tx(R.string.drag_from_one_corner_to_the_2)) { l ->
            controller.rectMode = RectMode.entries.first { it.label == l }
        }
        SketchTool.Polygon -> ModeBar((3..8).map { "$it" } + listOf("10", "12"), "${controller.polygonSides}", colors, modifier.then(panel),
            tx(R.string.sides_drag_from_the_centre_to)) { l -> controller.polygonSides = l.toInt() }
        SketchTool.Spline -> Hint(tx(R.string.draw_the_curve_in_one_stroke), colors, modifier.then(panel))
        SketchTool.Project -> Hint(tx(R.string.tap_an_edge_face_or_corner_3), colors, modifier.then(panel))
        SketchTool.Fillet -> {
            if (controller.filletTarget == null) {
                Hint(tx(R.string.tap_a_corner_where_two_lines_2), colors, modifier.then(panel))
            } else {
                var text by remember(controller.filletTarget) { mutableStateOf(app.styluscad.model.LastValues.length("sketch:fillet", "2")) }
                var fresh by remember(controller.filletTarget) { mutableStateOf(true) }
                androidx.compose.runtime.LaunchedEffect(controller.filletTarget, text) { controller.previewFillet(app.styluscad.model.Values.length(text)) }
                Column(modifier.scaledWidth(260.dp).then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tx(R.string.corner_radius), color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row { PadField("Radius", text, app.styluscad.model.Design.unit.label, true, colors, Modifier.weight(1f)) {} }
                    Keypad(true, colors, onKey = { text = padInput(text, fresh, it); fresh = false },
                        onCancel = { controller.cancelPicks() },
                        onDone = {
                            val r = app.styluscad.model.Values.length(text)
                            if (r == null) controller.message = tx(R.string.type_a_radius) else { app.styluscad.model.LastValues.keepLength("sketch:fillet", text); controller.applyFillet(r) }
                        }, doneLabel = "OK")
                }
            }
        }
        SketchTool.Offset -> {
            if (controller.offsetTarget == null) {
                Hint(tx(R.string.tap_a_line_arc_or_circle), colors, modifier.then(panel))
            } else {
                var text by remember(controller.offsetTarget) { mutableStateOf(app.styluscad.model.LastValues.length("sketch:offset", "2")) }
                var fresh by remember(controller.offsetTarget) { mutableStateOf(true) }
                // Live preview of the copy for the typed distance.
                androidx.compose.runtime.LaunchedEffect(controller.offsetTarget, text, controller.offsetKeepCorners) { controller.previewOffset(app.styluscad.model.Values.length(text)) }
                Column(modifier.scaledWidth(260.dp).then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tx(R.string.offset_distance), color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text(tx(R.string.positive_outwards_closed_shapes_or_to),
                        color = colors.muted, fontSize = 11.sp)
                    // Rounded corners: same radius as the original, or grown/shrunk with the offset.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Chip(tx(R.string.same_corners), controller.offsetKeepCorners, colors) { controller.offsetKeepCorners = true }
                        Chip(tx(R.string.follow_offset), !controller.offsetKeepCorners, colors) { controller.offsetKeepCorners = false }
                    }
                    Box(Modifier.fillMaxWidth().background(colors.border.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text("${text.ifEmpty { "0" }} ${app.styluscad.model.Design.unit.label}", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Keypad(true, colors, onKey = { text = padInput(text, fresh, it); fresh = false },
                        onCancel = { controller.cancelPicks() },
                        onDone = {
                            val d = app.styluscad.model.Values.length(text)
                            if (d == null) controller.message = tx(R.string.type_a_number_like_2_or) else { if (controller.applyOffset(d)) app.styluscad.model.LastValues.keepLength("sketch:offset", text) }
                        }, doneLabel = "OK")
                }
            }
        }
        else -> {}
    }
}

/** Which way a shape tool draws, with a one-line hint. */
@Composable
private fun ModeBar(options: List<String>, selected: String, colors: SketchColors, modifier: Modifier, hint: String, onSelect: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { o -> Chip(o, o == selected, colors) { onSelect(o) } }
        }
        Text(hint, color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun PadField(label: String, text: String, unit: String, on: Boolean, colors: SketchColors, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Column(
        modifier
            .background(if (on) colors.panel else colors.border.copy(alpha = 0.35f), shape)
            .then(if (on) Modifier.border(2.dp, colors.line, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label.uppercase(), color = colors.muted, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Text("${text.ifEmpty { "0" }} $unit".trimEnd(), color = colors.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Hint(text: String, colors: SketchColors, modifier: Modifier) {
    Text(text, color = colors.muted, fontSize = 12.sp, modifier = modifier)
}

@Composable
private fun Chip(label: String, on: Boolean, colors: SketchColors, enabled: Boolean = true, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .background(if (on) colors.line.copy(alpha = 0.25f) else colors.border.copy(alpha = 0.35f), shape)
            .then(if (on) Modifier.border(1.dp, colors.line, shape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 12.dp),
    ) {
        Text(app.styluscad.shown(label), color = if (enabled) colors.text else colors.muted.copy(alpha = 0.5f), fontSize = 13.sp,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

