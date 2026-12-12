package app.styluscad.sketch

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
            Text("Tap the line to mirror across.", color = colors.text, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 6.dp))
            Chip("Cancel", false, colors) { controller.cancelPicks() }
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
        Column(modifier.width(280.dp).then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Pattern of ${controller.selection.size} piece(s)", color = colors.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip("Row", !round, colors) { round = false; spacingText = "20"; fresh = true }
                Chip("Round", round, colors) { round = true; spacingText = "360"; fresh = true }
                if (!round) {
                    Chip("Along U", !alongV, colors) { alongV = false }
                    Chip("Along V", alongV, colors) { alongV = true }
                }
            }
            if (round) Text("Round the sketch origin.", color = colors.muted, fontSize = 11.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                PadField("Count", countText, "", field == 0, colors, Modifier.weight(1f)) { field = 0; fresh = true }
                PadField(if (round) "Total angle" else "Spacing", spacingText,
                    if (round) "°" else app.styluscad.model.Design.unit.label, field == 1, colors, Modifier.weight(1f)) { field = 1; fresh = true }
            }
            Keypad(true, colors, onKey = { k ->
                if (field == 0) countText = padInput(countText, fresh, k) else spacingText = padInput(spacingText, fresh, k)
                fresh = false
            }, onCancel = { controller.cancelPicks() }, onDone = {
                val c = app.styluscad.model.Values.number(countText)?.toInt()
                val sp = spacing()
                if (c == null || sp == null) controller.message = "Count and spacing need numbers."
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
            Text("$what selected · tap to add or drop pieces, tap empty space to clear", color = colors.muted, fontSize = 12.sp,
                modifier = Modifier.padding(start = 4.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Chip("Select shape", false, colors) { controller.selectShapes() }
                Chip("Select all", false, colors) { controller.selectAll() }
                if (chosen.size == 1) Chip("Dimension", false, colors) { controller.showDimensions(sel); controller.selected = null }
                if (chosen.size == 2 && chosen.all { it is SketchEntity.Line }) Chip("Angle between", false, colors) {
                    controller.dimensionAngleBetween(chosen[0] as SketchEntity.Line, chosen[1] as SketchEntity.Line)
                }
                if (chosen.size == 2) {
                    Chip("Horizontal distance", false, colors) { controller.distanceBetweenSelected(horizontal = true) }
                    Chip("Vertical distance", false, colors) { controller.distanceBetweenSelected(horizontal = false) }
                }
                if (chosen.any { it is SketchEntity.Line }) {
                    Chip("Horizontal", false, colors) { controller.constrainSelected(ConstraintTool.Horizontal) }
                    Chip("Vertical", false, colors) { controller.constrainSelected(ConstraintTool.Vertical) }
                }
                if (chosen.size == 1 && sel is SketchEntity.Line) {
                    Chip("Parallel…", false, colors) { controller.constrainSelected(ConstraintTool.Parallel) }
                    Chip("Perpendicular…", false, colors) { controller.constrainSelected(ConstraintTool.Perpendicular) }
                }
                Chip(if (chosen.size > 1) "Equal" else "Equal…", false, colors) { controller.constrainSelected(ConstraintTool.Equal) }
                if (chosen.size == 1) {
                    Chip("Tangent…", false, colors) { controller.constrainSelected(ConstraintTool.Tangent) }
                    if (sel !is SketchEntity.Line) Chip("Concentric…", false, colors) { controller.constrainSelected(ConstraintTool.Concentric) }
                }
                Chip(if (chosen.all { it.construction }) "Normal line" else "Construction", false, colors) { controller.toggleConstruction() }
                Chip("Mirror…", false, colors) { controller.mirrorPending = true; controller.message = "Tap the line to mirror across." }
                Chip("Pattern…", false, colors) { controller.patternOpen = true }
                Chip("Delete", false, colors) { controller.deleteSelected() }
                Chip("Remove constraints", false, colors) { controller.clearSelectedConstraints() }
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
            Text(controller.constraintTool.hint + if (controller.picks.isNotEmpty()) " · ${controller.picks.size} tapped" else "",
                color = colors.muted, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))
        }
        SketchTool.Select -> Row(modifier.then(panel), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tap pieces, or drag a box: left to right takes what's fully inside, right to left what it touches.",
                color = colors.muted, fontSize = 12.sp, modifier = Modifier.weight(1f, fill = false).padding(horizontal = 4.dp))
            Chip("Select all", false, colors) { controller.selectAll() }
        }
        SketchTool.Trim -> Hint("Tap the piece of a line, circle or arc to cut away, up to where it crosses something.", colors, modifier.then(panel))
        SketchTool.Dimension -> Hint("Tap a line, circle or arc to add its dimension.", colors, modifier.then(panel))
        SketchTool.Arc -> ModeBar(ArcMode.entries.map { it.label }, controller.arcMode.label, colors, modifier.then(panel),
            if (controller.arcMode == ArcMode.Tangent) "Start on the free end of a line and drag to where the arc ends."
            else "Draw one stroke: start, bend, end.") { l -> controller.arcMode = ArcMode.entries.first { it.label == l } }
        SketchTool.Circle -> ModeBar(CircleMode.entries.map { it.label }, controller.circleMode.label, colors, modifier.then(panel),
            when (controller.circleMode) {
                CircleMode.Center -> "Drag from the centre out to the edge."
                CircleMode.TwoPoint -> "Drag across: the stroke is the diameter."
                CircleMode.ThreePoint -> "Draw one stroke through three points of the circle: start, bend, end."
            }) { l -> controller.circleMode = CircleMode.entries.first { it.label == l } }
        SketchTool.Rectangle -> ModeBar(RectMode.entries.map { it.label }, controller.rectMode.label, colors, modifier.then(panel),
            if (controller.rectMode == RectMode.Center) "Drag from the centre to a corner." else "Drag from one corner to the opposite one.") { l ->
            controller.rectMode = RectMode.entries.first { it.label == l }
        }
        SketchTool.Polygon -> ModeBar((3..8).map { "$it" } + listOf("10", "12"), "${controller.polygonSides}", colors, modifier.then(panel),
            "Sides. Drag from the centre to a corner; the sides stay equal.") { l -> controller.polygonSides = l.toInt() }
        SketchTool.Spline -> Hint("Draw the curve in one stroke; a smooth spline is fitted through it. End on the start point to close it.", colors, modifier.then(panel))
        SketchTool.Project -> Hint("Tap an edge, face or corner of a part: it's copied onto the sketch, fixed in place.", colors, modifier.then(panel))
        SketchTool.Fillet -> {
            if (controller.filletTarget == null) {
                Hint("Tap a corner where two lines, or a line and an arc, meet to round it.", colors, modifier.then(panel))
            } else {
                var text by remember(controller.filletTarget) { mutableStateOf(app.styluscad.model.LastValues.length("sketch:fillet", "2")) }
                var fresh by remember(controller.filletTarget) { mutableStateOf(true) }
                androidx.compose.runtime.LaunchedEffect(controller.filletTarget, text) { controller.previewFillet(app.styluscad.model.Values.length(text)) }
                Column(modifier.width(260.dp).then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Corner radius", color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Row { PadField("Radius", text, app.styluscad.model.Design.unit.label, true, colors, Modifier.weight(1f)) {} }
                    Keypad(true, colors, onKey = { text = padInput(text, fresh, it); fresh = false },
                        onCancel = { controller.cancelPicks() },
                        onDone = {
                            val r = app.styluscad.model.Values.length(text)
                            if (r == null) controller.message = "Type a radius." else { app.styluscad.model.LastValues.keepLength("sketch:fillet", text); controller.applyFillet(r) }
                        }, doneLabel = "OK")
                }
            }
        }
        SketchTool.Offset -> {
            if (controller.offsetTarget == null) {
                Hint("Tap a line, arc or circle; its whole shape is copied at a distance.", colors, modifier.then(panel))
            } else {
                var text by remember(controller.offsetTarget) { mutableStateOf(app.styluscad.model.LastValues.length("sketch:offset", "2")) }
                var fresh by remember(controller.offsetTarget) { mutableStateOf(true) }
                // Live preview of the copy for the typed distance.
                androidx.compose.runtime.LaunchedEffect(controller.offsetTarget, text, controller.offsetKeepCorners) { controller.previewOffset(app.styluscad.model.Values.length(text)) }
                Column(modifier.width(260.dp).then(panel), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Offset distance", color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Text("Positive: outwards (closed shapes) or to the left of the drawing direction. Negative: the other way.",
                        color = colors.muted, fontSize = 11.sp)
                    // Rounded corners: same radius as the original, or grown/shrunk with the offset.
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Chip("Same corners", controller.offsetKeepCorners, colors) { controller.offsetKeepCorners = true }
                        Chip("Follow offset", !controller.offsetKeepCorners, colors) { controller.offsetKeepCorners = false }
                    }
                    Box(Modifier.fillMaxWidth().background(colors.border.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp)) {
                        Text("${text.ifEmpty { "0" }} ${app.styluscad.model.Design.unit.label}", color = colors.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Keypad(true, colors, onKey = { text = padInput(text, fresh, it); fresh = false },
                        onCancel = { controller.cancelPicks() },
                        onDone = {
                            val d = app.styluscad.model.Values.length(text)
                            if (d == null) controller.message = "Type a number, like 2 or -1.5." else { if (controller.applyOffset(d)) app.styluscad.model.LastValues.keepLength("sketch:offset", text) }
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
        Text(label, color = if (enabled) colors.text else colors.muted.copy(alpha = 0.5f), fontSize = 13.sp,
            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}

