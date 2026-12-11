package app.styluscad.model

import android.content.Context
import android.content.SharedPreferences

/**
 * The value each tool was last used with, so it starts there next time
 * (kept between sessions). Lengths are kept with their unit, so switching
 * between mm and inches shows them right.
 */
object LastValues {
    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.getSharedPreferences("last-values", Context.MODE_PRIVATE)
    }

    /** The last length for [key] in the current unit, or [default]. */
    fun length(key: String, default: String): String =
        prefs?.getString(key, null)?.let { Values.showLength(it) } ?: default

    /** The last plain value (angle, count) for [key], or [default]. */
    fun number(key: String, default: String): String = prefs?.getString(key, null) ?: default

    /** Keeps a typed length (in the current unit) unless it isn't a value. */
    fun keepLength(key: String, typed: String) {
        if (Values.length(typed) != null) prefs?.edit()?.putString(key, Values.storeLength(typed))?.apply()
    }

    fun keepText(key: String, text: String) { prefs?.edit()?.putString(key, text)?.apply() }

    fun keepNumber(key: String, typed: String) {
        if (Values.number(typed) != null) prefs?.edit()?.putString(key, typed.trim())?.apply()
    }

    /** Either kind, by the field's unit ("mm" = length). */
    fun get(key: String, unit: String, default: String) = if (unit == "mm") length(key, default) else number(key, default)
    fun keep(key: String, unit: String, typed: String) = if (unit == "mm") keepLength(key, typed) else keepNumber(key, typed)
}
