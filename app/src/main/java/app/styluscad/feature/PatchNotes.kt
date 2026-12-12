package app.styluscad.feature

import app.styluscad.tx
import app.styluscad.R
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.BuildConfig

/**
 * Patch notes from assets/changelog.md ("## title" starts an update, "- "
 * lines are its points). Shown once after an update, and any time from the menu.
 */
object PatchNotes {
    data class Update(val title: String, val points: List<String>)

    fun load(context: Context): List<Update> = runCatching {
        val text = context.assets.open("changelog.md").bufferedReader().use { it.readText() }
        val out = ArrayList<Update>()
        for (line in text.lines()) when {
            line.startsWith("## ") -> out += Update(line.removePrefix("## ").trim(), mutableListOf())
            line.startsWith("- ") && out.isNotEmpty() -> (out.last().points as MutableList) += line.removePrefix("- ").trim()
        }
        out
    }.getOrDefault(emptyList())

    /** True once per new build: the notes should be shown. First install: nothing to show. */
    fun shouldShow(context: Context): Boolean {
        val prefs = context.getSharedPreferences("patch-notes", Context.MODE_PRIVATE)
        val seen = prefs.getInt("seenBuild", 0)
        prefs.edit().putInt("seenBuild", BuildConfig.VERSION_CODE).apply()
        return seen in 1 until BuildConfig.VERSION_CODE
    }
}

@Composable
fun PatchNotesDialog(updates: List<PatchNotes.Update>, justUpdated: Boolean, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text(tx(R.string.ok)) } },
        title = { Text(if (justUpdated) tx(R.string.what_s_new) else tx(R.string.patch_notes)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 460.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(tx(R.string.version_build, (BuildConfig.VERSION_NAME), (BuildConfig.VERSION_CODE)), fontSize = 12.sp)
                if (updates.isEmpty()) Text(tx(R.string.no_notes_found))
                for (u in updates) {
                    Text(u.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, modifier = Modifier.fillMaxWidth())
                    for (p in u.points) Text("•  $p", fontSize = 13.sp)
                }
            }
        },
    )
}
