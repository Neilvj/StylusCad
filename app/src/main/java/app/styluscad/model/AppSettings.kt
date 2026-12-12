package app.styluscad.model

import app.styluscad.tx
import app.styluscad.R
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** App-wide settings, kept between sessions (the design's own settings live in [Design]). */
object AppSettings {
    private var prefs: SharedPreferences? = null

    var dark by mutableStateOf(true)
        private set
    /** Minutes between autosaves; 0 = off. */
    var autosaveMinutes by mutableIntStateOf(1)
        private set
    /** A folder the user picked (a document tree), or null for Downloads/Stylus CAD. */
    var saveFolder by mutableStateOf<String?>(null)
        private set
    var unit by mutableStateOf(LengthUnit.MM)
        private set
    /** Recently opened or saved files (link, name), newest first. */
    var recent by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set

    /** The pen's side button undoes the last step. */
    var penButtonUndo by mutableStateOf(true)
        private set

    /** The app's text size on top of the phone's font size (1 = normal). */
    var textScale by mutableStateOf(1f)
        private set
    val textScaleChoices = listOf(0.85f to "Small", 1f to "Normal", 1.15f to "Large", 1.3f to "Extra large")

    val autosaveChoices = listOf(0, 1, 2, 5, 10)
    private const val SUBFOLDER = "Stylus CAD"

    fun init(context: Context) {
        val p = context.getSharedPreferences("app-settings", Context.MODE_PRIVATE)
        prefs = p
        dark = p.getBoolean("dark", true)
        autosaveMinutes = p.getInt("autosave", 1)
        saveFolder = p.getString("folder", null)
        penButtonUndo = p.getBoolean("penUndo", true)
        textScale = p.getFloat("textScale", 1f)
        recent = p.getString("recent", "").orEmpty().lines().mapNotNull { l ->
            l.split('\t').takeIf { it.size == 2 }?.let { it[0] to it[1] }
        }
        unit = LengthUnit.entries.firstOrNull { it.label == p.getString("unit", null) } ?: LengthUnit.MM
    }

    fun updateDark(on: Boolean) { dark = on; prefs?.edit()?.putBoolean("dark", on)?.apply() }
    fun updateAutosave(minutes: Int) { autosaveMinutes = minutes; prefs?.edit()?.putInt("autosave", minutes)?.apply() }
    fun addRecent(uri: String, name: String) {
        recent = (listOf(uri to name) + recent.filter { it.first != uri }).take(8)
        prefs?.edit()?.putString("recent", recent.joinToString("\n") { "${it.first}\t${it.second.replace('\t', ' ')}" })?.apply()
    }

    fun forgetRecent(uri: String) {
        recent = recent.filter { it.first != uri }
        prefs?.edit()?.putString("recent", recent.joinToString("\n") { "${it.first}\t${it.second}" })?.apply()
    }

    fun updatePenButtonUndo(on: Boolean) { penButtonUndo = on; prefs?.edit()?.putBoolean("penUndo", on)?.apply() }
    fun updateTextScale(v: Float) { textScale = v; prefs?.edit()?.putFloat("textScale", v)?.apply() }
    fun updateUnit(u: LengthUnit) { unit = u; prefs?.edit()?.putString("unit", u.label)?.apply() }

    /** Uses a folder the user picked; keeps access to it after restarts. */
    fun updateFolder(context: Context, tree: Uri?) {
        val old = saveFolder
        if (tree != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(tree,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        }
        if (old != null && old != tree?.toString()) runCatching {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(old),
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        saveFolder = tree?.toString()
        prefs?.edit()?.putString("folder", saveFolder)?.apply()
    }

    /** Where files go, as the user would say it. */
    fun saveLocationLabel(): String {
        val f = saveFolder ?: return "Downloads/$SUBFOLDER"
        return runCatching {
            val id = DocumentsContract.getTreeDocumentId(Uri.parse(f)) // e.g. "primary:Documents/CAD" or "1234-ABCD:CAD"
            val (volume, path) = id.substringBefore(':') to id.substringAfter(':', "")
            val place = if (volume == "primary") "Phone" else tx(R.string.sd_card)
            if (path.isEmpty()) place else "$place/$path"
        }.getOrDefault(tx(R.string.chosen_folder))
    }

    /** Removes a file this app made (used when writing it failed). */
    fun deleteFile(context: Context, uri: Uri) {
        runCatching {
            if (DocumentsContract.isDocumentUri(context, uri)) DocumentsContract.deleteDocument(context.contentResolver, uri)
            else context.contentResolver.delete(uri, null, null)
        }
    }

    /**
     * Makes a new file in the save location. Returns its link, or null when
     * that isn't possible (folder gone, or Android 9 for Downloads) - then
     * the caller lets the user pick a place instead.
     */
    fun createFile(context: Context, name: String, mime: String = "application/octet-stream"): Uri? = runCatching {
        val folder = saveFolder
        if (folder != null) {
            val tree = Uri.parse(folder)
            val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
            DocumentsContract.createDocument(context.contentResolver, parent, mime, name)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$SUBFOLDER")
            }
            context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } else null
    }.getOrNull()
}
