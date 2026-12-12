package app.styluscad.feature

import app.styluscad.tx
import app.styluscad.R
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
    Topic(tx(R.string.getting_started), listOf(
        tx(R.string.stylus_cad_is_a_sketchpad_for),
        tx(R.string.n_1_open_the_toolbox_on_the),
        tx(R.string.n_2_draw_with_the_pen_lines),
        tx(R.string.n_3_type_sizes_double_tap_a),
        tx(R.string.n_4_finish_the_sketch_then_use),
        tx(R.string.n_5_save_the_project_save_to),
    )),
    Topic(tx(R.string.moving_around), listOf(
        tx(R.string.one_finger_turns_the_view_two),
        tx(R.string.the_cube_in_the_corner_shows),
        tx(R.string.the_pen_never_moves_the_view),
        tx(R.string.mouse_left_button_draws_or_taps),
    )),
    Topic("Sketching", listOf(
        tx(R.string.line_arc_circle_rectangle_polygon_and),
        tx(R.string.snaps_a_square_on_points_triangles),
        tx(R.string.red_rings_mark_loose_ends_that),
        tx(R.string.trim_cuts_away_a_piece_between),
        tx(R.string.select_pieces_with_the_select_tool),
    )),
    Topic(tx(R.string.dimensions_and_constraints), listOf(
        tx(R.string.dimensions_set_sizes_length_angle_diamet),
        tx(R.string.constraints_set_relationships_horizontal),
        tx(R.string.blue_lines_can_still_move_a),
        tx(R.string.values_can_be_parameters_parameters_in),
    )),
    Topic(tx(R.string.making_solids), listOf(
        tx(R.string.extrude_pushes_closed_shapes_out_revolve),
        tx(R.string.each_can_make_a_new_body),
        tx(R.string.modify_fillet_and_chamfer_edges_shell),
        tx(R.string.combine_pattern_rows_or_round_mirror),
    )),
    Topic(tx(R.string.the_timeline), listOf(
        tx(R.string.every_step_is_in_the_timeline),
        tx(R.string.rolling_back_puts_new_steps_in),
        tx(R.string.steps_that_fail_after_a_change),
    )),
    Topic(tx(R.string.print_and_support_fins), listOf(
        tx(R.string.the_print_tab_turns_the_part),
        tx(R.string.export_from_the_print_panel_to),
    )),
    Topic("Files", listOf(
        tx(R.string.save_keeps_the_project_stcad_timeline),
        tx(R.string.export_or_save_as_gives_step),
        tx(R.string.stl_meshes_can_be_made_into),
        tx(R.string.autosave_keeps_unsaved_work_in_the),
    )),
    Topic(tx(R.string.pen_keys_and_shortcuts), listOf(
        tx(R.string.pen_side_button_undo_settings_pen),
        tx(R.string.keyboard_ctrl_z_undo_ctrl_s),
        tx(R.string.in_a_sketch_l_line_a),
    )),
)

/** Help: getting started, how-tos, and every tool's tip, with search. */
@Composable
fun HelpScreen(onClose: () -> Unit) {
    var query by remember { mutableStateOf("") }
    var open by remember { mutableStateOf<String?>(tx(R.string.getting_started)) }
    val q = query.trim().lowercase()
    val topics = if (q.isEmpty()) Topics else Topics.filter { t -> t.title.lowercase().contains(q) || t.body.any { it.lowercase().contains(q) } }
    val tools = ToolTips.all.filter { (name, a, b) -> q.isEmpty() || name.lowercase().contains(q) || a.lowercase().contains(q) || b.lowercase().contains(q) }
        .sortedBy { it.first }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize().padding(12.dp), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.padding(16.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tx(R.string.help), fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = onClose) { Text(tx(R.string.close)) }
                }
                OutlinedTextField(query, { query = it }, singleLine = true, placeholder = { Text(tx(R.string.search_e_g_offset_fillet_export)) },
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
                    item { Text(tx(R.string.every_tool), fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 10.dp)) }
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
