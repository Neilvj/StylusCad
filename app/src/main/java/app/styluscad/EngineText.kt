package app.styluscad

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/**
 * The geometry engine (C++) writes its messages in English. The same
 * messages are in strings.xml as engine_* texts; this finds which one a
 * message is (filling in its numbers and names) and shows that text, so a
 * translation of strings.xml covers the engine too.
 */
object EngineText {
    private class Pattern(val id: Int, val regex: Regex, val args: Int)

    @Volatile private var patterns: List<Pattern>? = null

    private fun build(context: Context): List<Pattern> {
        val english = context.createConfigurationContext(Configuration(context.resources.configuration).apply { setLocale(Locale.ENGLISH) })
        return R.string::class.java.fields.filter { it.name.startsWith("engine_") }.mapNotNull { f ->
            val id = f.getInt(null)
            val template = runCatching { english.resources.getString(id) }.getOrNull() ?: return@mapNotNull null
            val pieces = template.split(Regex("%\\d+\\\$s"))
            val regex = Regex(pieces.joinToString("(.+?)") { Regex.escape(it) })
            Pattern(id, regex, pieces.size - 1)
        }
    }

    /** The message as the app's text, or unchanged if it isn't one of the engine's. */
    fun shown(context: Context?, message: String?): String? {
        if (message == null || context == null) return message
        val list = patterns ?: build(context).also { patterns = it }
        for (p in list) {
            val m = p.regex.matchEntire(message) ?: continue
            return if (p.args == 0) context.getString(p.id) else context.getString(p.id, *m.groupValues.drop(1).toTypedArray())
        }
        return message
    }
}

/** An engine message (or any message) as shown in the app's language. */
fun engineText(message: String?): String? = EngineText.shown(Strings.appContext(), message)
