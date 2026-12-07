package app.styluscad

import android.os.Bundle
import android.system.Os
import android.system.OsConstants
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.filament.Engine
import com.google.android.filament.Filament
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Phase 1 test screen: proves every native library loads and works
 * on a real device. Replaced by the viewport in Phase 2.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { SelfTestScreen() }
    }
}

private val Background = Color(0xFF101317)
private val TextMain = Color(0xFFE6EBF1)
private val TextMuted = Color(0xFFA9B4C2)
private val Pass = Color(0xFF4FB3FF)
private val Fail = Color(0xFFFF9F43)

@Composable
private fun SelfTestScreen() {
    var header by remember { mutableStateOf("Running checks…") }
    var checks by remember { mutableStateOf(emptyList<NativeCore.Check>()) }

    LaunchedEffect(Unit) {
        // Never do native work on the main thread.
        val result = withContext(Dispatchers.Default) { runAllChecks() }
        header = result.first
        checks = result.second
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Background)
            .padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text("Stylus CAD – Phase 1 self-test", color = TextMain, fontSize = 24.sp, fontWeight = FontWeight.SemiBold)
        Text(header, color = TextMuted, fontSize = 15.sp)
        checks.forEach { c ->
            Row {
                Text(
                    if (c.passed) "PASS" else "FAIL",
                    color = if (c.passed) Pass else Fail,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.width(64.dp),
                )
                Column {
                    Text(c.name, color = TextMain, fontSize = 16.sp)
                    Text(c.message, color = TextMuted, fontSize = 14.sp)
                }
            }
        }
    }
}

private fun runAllChecks(): Pair<String, List<NativeCore.Check>> {
    val pageSize = Os.sysconf(OsConstants._SC_PAGESIZE)
    val checks = mutableListOf<NativeCore.Check>()

    val loadError = NativeCore.load()
    val header = if (loadError == null) {
        checks += NativeCore.runChecks()
        "Open CASCADE ${NativeCore.occtVersion()} · device page size ${pageSize / 1024} KB"
    } else {
        checks += NativeCore.Check("Load native core", false, loadError)
        "Native core failed to load · device page size ${pageSize / 1024} KB"
    }

    checks += checkFilament()
    return header to checks
}

private fun checkFilament(): NativeCore.Check = try {
    Filament.init()
    val engine = Engine.create()
    val backend = engine.backend
    engine.destroy()
    NativeCore.Check("Renderer (Filament)", true, "Engine created, backend $backend")
} catch (t: Throwable) {
    NativeCore.Check("Renderer (Filament)", false, t.message ?: t.javaClass.simpleName)
}
