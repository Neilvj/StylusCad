package app.styluscad.feature

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** One help topic: a title and its paragraphs. */
private data class Topic(val title: String, val body: List<String>)

private val Topics = listOf(
    Topic("Getting started", listOf(
        "Stylus CAD is a sketchpad for early design work: sketch, make solids, then send the design to Fusion or a slicer as STEP, STL or 3MF.",
        "1. Open the toolbox (› on the left) and pick Sketch, then a plane: XY is the ground, XZ the front, YZ the side.",
        "2. Draw with the pen. Lines join where they meet; a closed outline is shaded.",
        "3. Type sizes: double-tap a line, or use Dimension. Lock shapes with constraints until the sketch turns green.",
        "4. Finish the sketch, then use Solid → Extrude (or Revolve, Sweep, Loft).",
        "5. Save the project (≡ → Save) to keep everything editable. Export to share or print.",
    )),
    Topic("Moving around", listOf(
        "One finger turns the view; two fingers pan and pinch to zoom. Double-tap empty space to fit everything.",
        "The cube in the corner shows the direction; Views ▾ has front, top and the other standard views, plus a section view.",
        "The pen never moves the view, so you can't spin the model by accident while drawing.",
        "Mouse: left button draws or taps, right button turns, middle button pans, the wheel zooms.",
    )),
    Topic("Sketching", listOf(
        "Line, Arc, Circle, Rectangle, Polygon and Spline draw with one stroke each. Mode buttons above the sketch change how (e.g. centre or two corners).",
        "Snaps: a square on points, triangles on middles, a ring with a cross on centres, X on crossings, ⊥ for square onto a line, a circle with a line for tangent, ◇ along a line's extension. A short tick when the pen locks on.",
        "Red rings mark loose ends that keep a shape from closing.",
        "Trim cuts away a piece between crossings. Offset copies a whole shape at a distance. Fillet rounds a corner. Project copies a part's edges into the sketch.",
        "Select pieces with the Select tool or by tapping; drag a box to select many. The bar at the top then offers constraints, dimensions, mirror, pattern and delete.",
    )),
    Topic("Dimensions and constraints", listOf(
        "Dimensions set sizes: length, angle, diameter, radius, horizontal and vertical distance, angle between lines and point to line. Drag a value box to move it.",
        "Constraints set relationships: horizontal, vertical, parallel, perpendicular, equal, tangent, concentric, coincident, midpoint, fix.",
        "Blue lines can still move; a fully locked sketch turns green.",
        "Values can be parameters (Parameters in the menu), e.g. wall = 2. Use them with the ƒx key; change one and everything using it follows.",
    )),
    Topic("Making solids", listOf(
        "Extrude pushes closed shapes out; Revolve turns them round an axis; Sweep moves a profile along a path; Loft passes a solid through shapes on several planes.",
        "Each can make a new body, join onto the existing one, or cut from it.",
        "Modify: Fillet and Chamfer (edges), Shell (hollow), Hole (with screw sizes), Press/pull (a face), Draft (tilt faces for moulding).",
        "Combine: Pattern (rows or round), Mirror, Combine (join/cut/intersect bodies), Split (cut a body in two with a plane).",
    )),
    Topic("The timeline", listOf(
        "Every step is in the timeline at the bottom. Tap a step to edit its sketch or values, rename it, switch it off, roll back to it or delete it.",
        "Rolling back puts new steps in at that point; Roll forward brings the rest back.",
        "Steps that fail after a change turn red; tap them to see why.",
    )),
    Topic("Print and support fins", listOf(
        "The Print tab turns the part to how it will sit on the bed, shows overhangs in red, and can add support fins (wall or triangle) with teeth that break away easily.",
        "Export from the print panel to get the part, turned and with fins, as STL or 3MF for your slicer.",
    )),
    Topic("Files", listOf(
        "Save keeps the project (.stcad): timeline, sketches and parameters, all editable. It opens only in Stylus CAD.",
        "Export (or Save as) gives STEP for Fusion and other CAD, STL or 3MF for slicers, OBJ for 3D apps. Pick the name and where it goes.",
        "STL meshes can be made into editable solids after opening.",
        "Autosave keeps unsaved work in the app and offers it back after a crash (Settings → Autosave). Recent files are listed in the ≡ menu.",
    )),
    Topic("Pen, keys and shortcuts", listOf(
        "Pen side button: undo (Settings → Pen). Long-press or hover over any tool to see what it does.",
        "Keyboard: Ctrl+Z undo, Ctrl+S save, Ctrl+Shift+S save as, Ctrl+O open, Ctrl+E export, Ctrl+N new design, Esc closes the open tool, Delete removes the selection, F fits the view, ? or F1 opens Help.",
        "In a sketch: L line, A arc, C circle, R rectangle, G polygon, B spline, S select, D dimension, T trim, O offset, K constraint.",
    )),
)

/** Help: getting started, how-tos, and every tool's tip, with search. */
@Composable
fun HelpScreen(onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>("Getting started") }
    val q = query.trim().lowercase()
    val topics = if (q.isEmpty()) Topics else Topics.filter { t -> t.title.lowercase().contains(q) || t.body.any { it.lowercase().contains(q) } }
    val tools = ToolTips.all.filter { (name, a, b) -> q.isEmpty() || name.lowercase().contains(q) || a.lowercase().contains(q) || b.lowercase().contains(q) }
        .sortedBy { it.first }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(12.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Help", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text("Close") }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text("Search, e.g. offset, fillet, export") },
                    modifier = Modifier.fillMaxWidth())
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
                    items(topics, key = { it.title }) { t ->
                        val expanded = q.isNotEmpty() || open == t.title
                        Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.05f), RoundedCornerShape(10.dp))
                            .clickable { open = if (open == t.title) null else t.title }.padding(12.dp)) {
                            Text((if (expanded) "▾ " else "▸ ") + t.title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                            if (expanded) {
                                Spacer(Modifier.height(4.dp))
                                for (para in t.body) Text(para, fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp))
                            }
                        }
                    }
                    item { Text("Every tool", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 10.dp)) }
                    items(tools, key = { "tool-" + it.first }) { (name, what, how) ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                            Text("$what $how", fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}
