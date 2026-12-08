package app.styluscad.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.model.Values
import app.styluscad.sketch.Keypad
import app.styluscad.sketch.SketchColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** One typed value of the print panel. */
data class PrintField(val label: String, val text: String, val length: Boolean)

/**
 * The print setup, saved with the project: how the part is turned (3x3
 * rotation, design -> print), the overhang limit, and the fin settings.
 * Lengths are stored like other values (tagged with their unit).
 */
data class PrintSettings(
    val rot: DoubleArray = doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0),
    val fields: List<PrintField> = listOf(
        PrintField("Overhang limit", "45", false),
        PrintField("Fin wall", "0.8 [mm]", true),
        PrintField("Tooth height", "0.3 [mm]", true),
        PrintField("Fin spacing", "5 [mm]", true),
        PrintField("Tooth width", "1 [mm]", true),
        PrintField("Tooth spacing", "3 [mm]", true),
        PrintField("Foot height", "0.6 [mm]", true),
        PrintField("Foot width", "4 [mm]", true),
        PrintField("Tooth thickness", "0 [mm]", true),
        PrintField("Teeth per fin", "0", false),
    ),
    /** Fin shape: walls standing on the bed, or triangles hanging from a side wall where possible. */
    val triangle: Boolean = false,
    /** Supports wanted: rebuilt whenever the print view opens. */
    val supports: Boolean = false,
    /** Tapped overhangs (print coordinates); empty = all of them. */
    val only: List<DoubleArray> = emptyList(),
    val step: Double = 90.0,
    val field: Int = -1,
    val fresh: Boolean = true,
) {
    fun value(i: Int): Double? = fields[i].let { if (it.length) Values.length(it.text) else Values.number(it.text) }
    val threshold get() = value(0) ?: 45.0

    /** For NativeCore.printSupports; null when a value isn't a number. */
    fun supportValues(): DoubleArray? {
        val v = (1..7).map { value(it) ?: return null }
        val toothThickness = value(8) ?: return null
        val teeth = value(9) ?: return null
        return (v + listOf(2.0, toothThickness, teeth, if (triangle) 1.0 else 0.0, threshold)).toDoubleArray()
    }

    fun withKey(key: String, input: (String, Boolean, String) -> String): PrintSettings {
        if (field < 0) return this
        val f = fields[field]
        val shown = if (f.length) Values.showLength(f.text) else f.text
        val typed = input(shown, fresh, key)
        val list = fields.toMutableList()
        list[field] = f.copy(text = if (f.length) Values.storeLength(typed) else typed)
        return copy(fields = list, fresh = false)
    }

    /** Turned by [deg] about a print axis (0 X, 1 Y, 2 Z). */
    fun turned(axis: Int, deg: Double): PrintSettings = copy(rot = multiply(axisRotation(axis, deg), rot), only = emptyList())

    /** Turned so a face with this design-space normal lies on the bed. */
    fun faceDown(designNormal: DoubleArray): PrintSettings {
        val n = apply(rot, designNormal)
        return copy(rot = multiply(alignTo(n, doubleArrayOf(0.0, 0.0, -1.0)), rot), only = emptyList())
    }

    companion object {
        fun axisRotation(axis: Int, deg: Double): DoubleArray {
            val a = Math.toRadians(deg); val c = cos(a); val s = sin(a)
            return when (axis) {
                0 -> doubleArrayOf(1.0, 0.0, 0.0, 0.0, c, -s, 0.0, s, c)
                1 -> doubleArrayOf(c, 0.0, s, 0.0, 1.0, 0.0, -s, 0.0, c)
                else -> doubleArrayOf(c, -s, 0.0, s, c, 0.0, 0.0, 0.0, 1.0)
            }
        }

        fun multiply(a: DoubleArray, b: DoubleArray) = DoubleArray(9) { i ->
            val r = i / 3; val c = i % 3
            a[r * 3] * b[c] + a[r * 3 + 1] * b[3 + c] + a[r * 3 + 2] * b[6 + c]
        }

        fun apply(m: DoubleArray, v: DoubleArray) = doubleArrayOf(
            m[0] * v[0] + m[1] * v[1] + m[2] * v[2],
            m[3] * v[0] + m[4] * v[1] + m[5] * v[2],
            m[6] * v[0] + m[7] * v[1] + m[8] * v[2],
        )

        /** The rotation taking unit vector [from] onto [to] (Rodrigues). */
        fun alignTo(from0: DoubleArray, to: DoubleArray): DoubleArray {
            val l = sqrt(from0[0] * from0[0] + from0[1] * from0[1] + from0[2] * from0[2])
            val f = doubleArrayOf(from0[0] / l, from0[1] / l, from0[2] / l)
            val k = doubleArrayOf(f[1] * to[2] - f[2] * to[1], f[2] * to[0] - f[0] * to[2], f[0] * to[1] - f[1] * to[0])
            val c = f[0] * to[0] + f[1] * to[1] + f[2] * to[2]
            val s = sqrt(k[0] * k[0] + k[1] * k[1] + k[2] * k[2])
            if (s < 1e-9) {
                // Already there, or exactly opposite: half a turn about X (or Y).
                return if (c > 0) doubleArrayOf(1.0, 0.0, 0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0)
                else if (abs(f[0]) < 0.9) axisRotation(0, 180.0) else axisRotation(1, 180.0)
            }
            val x = k[0] / s; val y = k[1] / s; val z = k[2] / s
            val t = 1 - c
            return doubleArrayOf(
                c + x * x * t, x * y * t - z * s, x * z * t + y * s,
                y * x * t + z * s, c + y * y * t, y * z * t - x * s,
                z * x * t - y * s, z * y * t + x * s, c + z * z * t,
            )
        }
    }
}

/** What the print panel is waiting to be tapped, if anything. */
enum class PrintPick { None, FaceDown, Overhangs }

/** The Print section: orientation, overhangs, support fins and export. */
@Composable
fun PrintPanel(
    settings: PrintSettings,
    info: DoubleArray?,
    pick: PrintPick,
    error: String?,
    colors: SketchColors,
    onChange: (PrintSettings) -> Unit,
    onKey: (String) -> Unit,
    onPick: (PrintPick) -> Unit,
    onTurn: (Int, Double) -> Unit,
    onReset: () -> Unit,
    onSupports: (Boolean) -> Unit,
    onExport: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    // Changing the fin shape rebuilds fins that are already there (the caller does it via onChange).
    val onSupportsShape: (PrintSettings) -> Unit = {}
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier.width(300.dp).heightIn(max = 620.dp).background(colors.panel, shape).border(1.5.dp, colors.line, shape)
            .verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Print setup", color = colors.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        info?.let {
            Text("Height ${Values.lengthLabel(it[0])} · ${Values.fmtLength(it[1])} × ${Values.lengthLabel(it[2])} on the bed",
                color = colors.text, fontSize = 13.sp)
            val n = it[4].toInt()
            Text(if (n == 0) "No overhangs need support." else "$n overhang(s) need support (red)",
                color = if (n == 0) Color(0xFF3FB950) else Color(0xFFE5534B), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }

        Label("Turn the part", colors)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for (s in listOf(90.0, 45.0, 15.0)) Small("${s.toInt()}°", settings.step == s, colors) { onChange(settings.copy(step = s)) }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            for ((label, axis) in listOf("X" to 0, "Y" to 1, "Z" to 2)) {
                Small("$label ↺", false, colors) { onTurn(axis, settings.step) }
                Small("$label ↻", false, colors) { onTurn(axis, -settings.step) }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Small(if (pick == PrintPick.FaceDown) "Tap a face…" else "Face on bed", pick == PrintPick.FaceDown, colors) {
                onPick(if (pick == PrintPick.FaceDown) PrintPick.None else PrintPick.FaceDown)
            }
            Small("Reset", false, colors) { onReset() }
        }

        Label("Support fins", colors)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Small(if (settings.supports) "Update fins" else "Add fins", settings.supports, colors) { onSupports(true) }
            if (settings.supports) Small("Remove", false, colors) { onSupports(false) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Small("Wall fins", !settings.triangle, colors) { onChange(settings.copy(triangle = false, field = -1).also { onSupportsShape(it) }) }
            Small("Triangle fins", settings.triangle, colors) { onChange(settings.copy(triangle = true, field = -1).also { onSupportsShape(it) }) }
        }
        Text(if (settings.triangle) "Triangles hang from a side wall where the overhang sticks out from one; elsewhere walls stand on the bed."
            else "Walls stand on the bed under each overhang.", color = colors.muted, fontSize = 11.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Small("All overhangs", settings.only.isEmpty() && pick != PrintPick.Overhangs, colors) {
                onPick(PrintPick.None); onChange(settings.copy(only = emptyList()))
            }
            Small(if (pick == PrintPick.Overhangs) "Tapping red areas…" else "Only tapped" + (if (settings.only.isNotEmpty()) " (${settings.only.size})" else ""),
                pick == PrintPick.Overhangs || settings.only.isNotEmpty(), colors) {
                onPick(if (pick == PrintPick.Overhangs) PrintPick.None else PrintPick.Overhangs)
            }
        }

        // Values: tap one to type it.
        settings.fields.chunked(2).forEachIndexed { row, pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                pair.forEachIndexed { k, f ->
                    val i = row * 2 + k
                    ValueBox(f.label, if (f.length) Values.showLength(f.text) else f.text, settings.field == i, colors,
                        unit = if (f.length) "mm" else if (i == 0) "°" else "") { onChange(settings.copy(field = i, fresh = true)) }
                }
            }
        }
        if (error != null) Text(error, color = Color(0xFFFF9F43), fontSize = 13.sp)
        Text("Teeth per fin 0 = one every tooth spacing. Tooth thickness 0 = as thick as the fin.", color = colors.muted, fontSize = 11.sp)
        if (settings.field >= 0) {
            Keypad(true, colors, onKey = onKey, onCancel = { onChange(settings.copy(field = -1)) },
                onDone = { onChange(settings.copy(field = -1)) }, doneLabel = "Apply")
        }

        Label("Export for printing (part + fins, as turned)", colors)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Small("3MF", false, colors) { onExport("3MF") }
            Small("STL", false, colors) { onExport("STL") }
            Small("STEP", false, colors) { onExport("STEP") }
        }
        Text("Fin idea: designed-in breakaway supports, as in Support Fins (MIT, github.com/gittrahan/support-fins).",
            color = colors.muted, fontSize = 10.sp)
    }
}

@Composable
private fun Small(label: String, on: Boolean, colors: SketchColors, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .heightIn(min = 40.dp)
            .background(if (on) colors.line.copy(alpha = 0.25f) else colors.border.copy(alpha = 0.35f), shape)
            .then(if (on) Modifier.border(1.dp, colors.line, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
    ) {
        Text(label, color = colors.text, fontSize = 13.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal)
    }
}
