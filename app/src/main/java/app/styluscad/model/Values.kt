package app.styluscad.model

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.pow
import kotlin.math.roundToInt

enum class LengthUnit(val label: String, val mm: Double, val title: String) {
    MM("mm", 1.0, "Millimetres"), CM("cm", 10.0, "Centimetres"), IN("in", 25.4, "Inches")
}

/**
 * A named value. [text] is stored like any typed value (see [Values]);
 * [length] parameters are lengths (with a unit), others plain numbers
 * (counts, angles).
 */
data class Parameter(val name: String, val text: String, val length: Boolean = true, val comment: String = "")

/** Settings and parameters of the open design (saved with the project). */
object Design {
    var unit by mutableStateOf(LengthUnit.MM)
    val parameters = mutableStateListOf<Parameter>()
    /** Snap pen points to the grid while sketching. */
    var gridSnap by mutableStateOf(true)
    /** Grid step in mm; 0 = follows the zoom. */
    var gridStep by mutableStateOf(0.0)
    /** Bumped when parameters change, so values are worked out again. */
    var version by mutableIntStateOf(0)

    fun reset() {
        parameters.clear()
        version++
    }
}

/**
 * Typed values. A length is stored as the typed text plus the unit it was
 * typed in, like "12.5 [mm]" or "wall*2 [in]", so switching units never
 * changes a model. Text without a tag (what's being typed right now) is in
 * the current unit. Texts may use + - × ÷ ( ) and parameter names.
 */
object Values {
    private val tag = Regex("""^(.*?)\s*\[(mm|cm|in)]\s*$""")

    private fun split(text: String): Pair<String, LengthUnit> {
        val m = tag.find(text) ?: return text to Design.unit
        return m.groupValues[1] to (LengthUnit.entries.firstOrNull { it.label == m.groupValues[2] } ?: LengthUnit.MM)
    }

    /** A length text as mm, or null if it isn't a valid value. */
    fun length(text: String): Double? {
        val (body, unit) = split(text)
        return eval(body, unit)?.let { it * unit.mm }
    }

    /** A plain number (angles, counts). */
    fun number(text: String): Double? = eval(split(text).first, null)

    /** What to keep for a length typed in the current unit. */
    fun storeLength(typed: String): String = if (tag.matches(typed)) typed else "${typed.trim()} [${Design.unit.label}]"

    /** A stored length as text in the current unit, for editing. */
    fun showLength(stored: String): String {
        val m = tag.find(stored) ?: return stored
        if (m.groupValues[2] == Design.unit.label) return m.groupValues[1]
        return length(stored)?.let { fmt(it / Design.unit.mm) } ?: m.groupValues[1]
    }

    /** mm shown in the current unit, without the unit. */
    fun fmtLength(mm: Double): String = fmt(mm / Design.unit.mm)

    /** mm shown in the current unit, with the unit. */
    fun lengthLabel(mm: Double): String = "${fmtLength(mm)} ${Design.unit.label}"

    /** True when a text is more than a plain number (uses parameters or sums). */
    fun isExpression(text: String) = split(text).first.trim().toDoubleOrNull() == null

    fun fmt(v: Double): String {
        val digits = when (Design.unit) { LengthUnit.IN -> 10000.0; LengthUnit.CM -> 1000.0; else -> 100.0 }
        val rounded = (v * digits).roundToInt() / digits
        return if (rounded == rounded.toLong().toDouble()) rounded.toLong().toString() else rounded.toString()
    }

    /**
     * Rewrites "12.5 mm" figures in text from the core into the current
     * unit (also mm² and mm³).
     */
    fun convertText(text: String): String {
        if (Design.unit == LengthUnit.MM) return text
        val f = Design.unit.mm
        return Regex("""(-?\d+(?:\.\d+)?) mm([²³]?)""").replace(text) { m ->
            val power = when (m.groupValues[2]) { "²" -> 2; "³" -> 3; else -> 1 }
            "${fmt(m.groupValues[1].toDouble() / f.pow(power))} ${Design.unit.label}${m.groupValues[2]}"
        }
    }

    // ---- Expressions ----

    private var depth = 0

    /** A parameter's value: lengths in [unit] (or its own unit when null), numbers as they are. */
    private fun parameter(name: String, unit: LengthUnit?): Double? {
        val p = Design.parameters.firstOrNull { it.name == name } ?: return null
        if (depth > 20) return null // parameters referring to each other in a circle
        depth++
        try {
            return if (p.length) {
                val mm = length(p.text) ?: return null
                mm / (unit ?: split(p.text).second).mm
            } else number(p.text)
        } finally {
            depth--
        }
    }

    /** Evaluates an expression; names are parameters, lengths shown in [unit]. */
    fun eval(text: String, unit: LengthUnit?): Double? {
        val src = text.replace('×', '*').replace('÷', '/').replace(',', '.').replace('−', '-').trim()
        if (src.isEmpty()) return null
        src.toDoubleOrNull()?.let { return it }
        return try {
            Parser(src) { parameter(it, unit) }.parse()
        } catch (_: Exception) {
            null
        }
    }

    private class Parser(val s: String, val lookup: (String) -> Double?) {
        var i = 0
        fun parse(): Double? {
            val v = expr()
            skip()
            return if (i == s.length && v.isFinite()) v else null
        }
        fun skip() { while (i < s.length && s[i] == ' ') i++ }
        fun expr(): Double {
            var v = term()
            while (true) {
                skip()
                if (i >= s.length) return v
                when (s[i]) {
                    '+' -> { i++; v += term() }
                    '-' -> { i++; v -= term() }
                    else -> return v
                }
            }
        }
        fun term(): Double {
            var v = power()
            while (true) {
                skip()
                if (i >= s.length) return v
                when (s[i]) {
                    '*' -> { i++; v *= power() }
                    '/' -> { i++; v /= power() }
                    else -> return v
                }
            }
        }
        fun power(): Double {
            val base = unary()
            skip()
            if (i < s.length && s[i] == '^') { i++; return base.pow(power()) }
            return base
        }
        fun unary(): Double {
            skip()
            if (i < s.length && s[i] == '-') { i++; return -unary() }
            if (i < s.length && s[i] == '+') { i++; return unary() }
            return atom()
        }
        fun atom(): Double {
            skip()
            if (i >= s.length) throw IllegalStateException("end")
            val c = s[i]
            if (c == '(') {
                i++
                val v = expr()
                skip()
                if (i >= s.length || s[i] != ')') throw IllegalStateException(")")
                i++
                return v
            }
            if (c.isDigit() || c == '.') {
                val start = i
                while (i < s.length && (s[i].isDigit() || s[i] == '.')) i++
                return s.substring(start, i).toDouble()
            }
            if (c.isLetter() || c == '_') {
                val start = i
                while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_')) i++
                return lookup(s.substring(start, i)) ?: throw IllegalStateException("name")
            }
            throw IllegalStateException("char")
        }
    }
}
