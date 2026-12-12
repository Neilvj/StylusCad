package app.styluscad

import android.content.Context

/**
 * The app's text lives in res/values/strings.xml (English), not in the code.
 * A translation is a res/values-<language>/strings.xml with the same names;
 * Android picks it by the phone's language.
 *
 * tx works anywhere (screens, tools, the timeline), not only in composables.
 */
object Strings {
    @Volatile private var context: Context? = null

    /** Called first thing at start. */
    fun init(context: Context) { this.context = context.applicationContext }

    internal fun get(id: Int, args: Array<out Any?>): String {
        val c = context ?: return "#$id" // plain unit tests run without Android resources
        return if (args.isEmpty()) c.getString(id) else c.getString(id, *args)
    }
}

/** The text with this name from strings.xml, filled in with [args] (%1$s, %2$s…). */
fun tx(id: Int, vararg args: Any?): String = Strings.get(id, args)
