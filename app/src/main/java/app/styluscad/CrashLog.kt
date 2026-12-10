package app.styluscad

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The app's own error log. Nothing leaves the device: reports are kept in the
 * app's private folder, and the user decides whether to copy or share one.
 *
 * - A trail of recent actions (tools, messages, failed steps) is kept and
 *   written to disk as it grows, so it survives even a hard crash.
 * - A Kotlin crash writes a full report straight away.
 * - A crash in the C++ engine leaves a small marker (written by the native
 *   signal handler); the report is put together on the next start.
 */
object CrashLog {
    private const val KEEP = 80
    private lateinit var dir: File
    private val trail = ArrayDeque<String>()
    private val time = SimpleDateFormat("HH:mm:ss", Locale.ROOT)
    private val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT)

    private val trailFile get() = File(dir, "trail.txt")
    private val lastTrailFile get() = File(dir, "trail-previous.txt")
    private val reportFile get() = File(dir, "crash-report.txt")
    private val pendingFile get() = File(dir, "crash-new")
    private val nativeMarker get() = File(dir, "native-crash.txt")

    /** Call once at start, before anything else can go wrong. */
    fun init(context: Context) {
        dir = File(context.filesDir, "logs").apply { mkdirs() }
        // The last session's trail, kept for a native crash report.
        if (trailFile.exists()) trailFile.copyTo(lastTrailFile, overwrite = true)
        trailFile.writeText("")

        if (nativeMarker.exists()) {
            val what = nativeMarker.readText().trim()
            nativeMarker.delete()
            val earlier = if (lastTrailFile.exists()) lastTrailFile.readText() else ""
            writeReport("Crash in the geometry engine (native): $what", null, earlier)
        }

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                writeReport("Crash on thread \"${thread.name}\"", error, trail.joinToString("\n"))
            } catch (_: Throwable) {}
            previous?.uncaughtException(thread, error)
        }
        note("App started (${BuildConfig.VERSION_NAME})")
    }

    /** Where the native handler writes its marker. */
    fun nativeMarkerPath(): String = nativeMarker.absolutePath

    /** Adds one line to the trail of recent actions. */
    @Synchronized
    fun note(event: String) {
        if (!::dir.isInitialized) return
        val line = "${time.format(Date())}  ${event.replace('\n', ' ').take(300)}"
        trail.addLast(line)
        while (trail.size > KEEP) trail.removeFirst()
        try { trailFile.writeText(trail.joinToString("\n")) } catch (_: Throwable) {}
    }

    /** A handled error worth keeping (the app carried on). */
    fun error(where: String, t: Throwable) = note("ERROR in $where: ${t::class.java.simpleName}: ${t.message}")

    /** A report from a crash the user hasn't seen yet, or null. */
    fun pendingReport(): String? =
        if (::dir.isInitialized && pendingFile.exists() && reportFile.exists()) reportFile.readText() else null

    fun markSeen() { if (::dir.isInitialized) pendingFile.delete() }

    /** Everything for the Error log screen: this session's trail and the last crash. */
    fun fullLog(): String = buildString {
        append(header("Error log"))
        append("\n---- This session (newest last) ----\n")
        append(trail.joinToString("\n").ifEmpty { "(nothing yet)" })
        append("\n\n---- Last crash report ----\n")
        append(if (reportFile.exists()) reportFile.readText() else "(no crashes recorded)")
    }

    fun clear() {
        reportFile.delete(); pendingFile.delete(); lastTrailFile.delete()
        trail.clear(); trailFile.writeText("")
        note("Log cleared")
    }

    private fun header(title: String) = buildString {
        append("Stylus CAD $title\n")
        append("Time: ${stamp.format(Date())}\n")
        append("App: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n")
        append("Device: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
    }

    private fun writeReport(what: String, error: Throwable?, trailText: String) {
        val text = buildString {
            append(header("crash report"))
            append("What: $what\n")
            if (error != null) {
                val sw = StringWriter(); error.printStackTrace(PrintWriter(sw))
                append("\n---- Error ----\n").append(sw.toString().lines().take(60).joinToString("\n"))
            }
            append("\n\n---- Last actions (newest last) ----\n").append(trailText.ifEmpty { "(none)" })
        }
        reportFile.writeText(text)
        pendingFile.writeText("1")
    }
}
