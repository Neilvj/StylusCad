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

    fun appContext(): Context? = context

    /** Called first thing at start. */
    fun init(context: Context) { this.context = context.applicationContext }

    private val shownCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    internal fun shown(key: String): String {
        val c = context ?: return key
        return shownCache.getOrPut(key) {
            val name = "ui_" + key.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val id = c.resources.getIdentifier(name, "string", c.packageName)
            if (id != 0) c.getString(id) else key
        }
    }

    internal fun get(id: Int, args: Array<out Any?>): String {
        val c = context ?: return "#$id" // plain unit tests run without Android resources
        return if (args.isEmpty()) c.getString(id) else c.getString(id, *args)
    }
}

/**
 * How a built-in name (a tool, tab, option or group: "Extrude", "Join",
 * "Draw") is shown: its "ui_" text in strings.xml, or the name itself.
 * The names stay the same inside the code; only what's shown comes from there.
 */
fun shown(key: String): String = Strings.shown(key)

/** The text with this name from strings.xml, filled in with [args] (%1$s, %2$s…). */
fun tx(id: Int, vararg args: Any?): String = Strings.get(id, args)
