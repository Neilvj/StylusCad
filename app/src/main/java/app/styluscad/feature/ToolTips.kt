package app.styluscad.feature

import app.styluscad.tx
import app.styluscad.R
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RichTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable

/**
 * What every tool and button does, shown when it's long-pressed (or when
 * the pen hovers over it): name, one line on what it does, one on how.
 */
object ToolTips {
    private val tips: Map<String, Pair<String, String>> = mapOf(
        // Sketch tools
        "Line" to (tx(R.string.draw_straight_lines) to tx(R.string.drag_with_the_pen_lines_within)),
        "Arc" to (tx(R.string.draw_a_curved_line_through_three) to tx(R.string.drag_one_stroke_start_bend_end)),
        "Circle" to (tx(R.string.draw_a_circle) to tx(R.string.put_the_pen_on_the_centre)),
        "Polygon" to (tx(R.string.draw_a_regular_polygon) to tx(R.string.pick_the_number_of_sides_then)),
        "Spline" to (tx(R.string.draw_a_smooth_curve) to tx(R.string.draw_it_in_one_stroke_a)),
        "Sweep" to (tx(R.string.move_a_shape_along_a_path) to tx(R.string.tap_the_profile_sketch_a_closed_2)),
        "Loft" to (tx(R.string.a_smooth_solid_between_shapes) to tx(R.string.tap_two_or_more_sketches_on)),
        "Mirror" to (tx(R.string.mirror_a_body_through_a_plane) to tx(R.string.tap_the_body_pick_the_plane)),
        "Rectangle" to (tx(R.string.draw_a_rectangle) to tx(R.string.drag_from_one_corner_to_the)),
        "Select" to (tx(R.string.pick_pieces_of_the_sketch) to tx(R.string.tap_pieces_or_drag_a_box)),
        "Dimension" to (tx(R.string.add_a_size_to_a_piece) to tx(R.string.tap_a_line_circle_or_arc)),
        "Constraint" to (tx(R.string.add_a_rule_between_pieces) to tx(R.string.pick_a_rule_parallel_tangent_equal)),
        "Trim" to (tx(R.string.cut_away_part_of_a_line) to tx(R.string.hover_or_rest_the_pen_to)),
        "Offset" to (tx(R.string.copy_a_whole_shape_at_a) to tx(R.string.tap_the_shape_type_the_distance)),
        "Fillet" to (tx(R.string.round_a_corner) to tx(R.string.in_a_sketch_tap_a_corner)),
        "Project" to (tx(R.string.copy_part_of_the_model_into) to tx(R.string.tap_an_edge_face_or_corner_2)),
        // Solid tools
        "Extrude" to (tx(R.string.turn_a_closed_sketch_shape_into) to tx(R.string.choose_new_body_join_or_cut)),
        "Revolve" to (tx(R.string.spin_a_sketch_shape_round_an) to tx(R.string.pick_the_u_or_v_axis)),
        "Chamfer" to (tx(R.string.bevel_edges) to tx(R.string.tap_the_edges_then_type_the)),
        "Shell" to (tx(R.string.hollow_a_body_out) to tx(R.string.tap_the_faces_to_leave_open)),
        "Hole" to (tx(R.string.drill_a_round_hole) to tx(R.string.tap_the_face_where_it_goes)),
        "Pattern" to (tx(R.string.copy_a_body_in_a_row) to tx(R.string.tap_the_body_pick_row_or)),
        "Combine" to (tx(R.string.join_cut_or_intersect_bodies) to tx(R.string.tap_the_body_to_keep_then)),
        "Press/pull" to (tx(R.string.push_or_pull_a_flat_face) to tx(R.string.tap_the_face_and_type_the)),
        "Draft" to (tx(R.string.tilt_side_faces_for_easier_release) to tx(R.string.tap_the_faces_pick_the_pull)),
        "Split" to (tx(R.string.cut_a_body_in_two_with) to tx(R.string.tap_the_body_pick_xy_xz)),
        "Plane" to (tx(R.string.make_a_plane_to_sketch_on) to tx(R.string.start_from_xy_xz_yz_or)),
        "Move" to (tx(R.string.move_or_turn_a_component) to tx(R.string.type_how_far_along_x_y)),
        "Joint" to (tx(R.string.fit_one_component_to_another) to tx(R.string.tap_a_spot_on_the_part_2)),
        "Measure" to (tx(R.string.measure_the_model) to tx(R.string.tap_one_thing_for_its_size)),
        // Top bar
        "≡" to (tx(R.string.menu) to tx(R.string.new_design_open_insert_save_export)),
        "Undo" to (tx(R.string.step_back_one_change) to tx(R.string.in_a_sketch_it_undoes_sketch)),
        "Redo" to (tx(R.string.put_back_what_undo_took_away) to tx(R.string.works_while_sketching)),
        "Design" to (tx(R.string.the_design_section) to tx(R.string.sketch_and_model_the_part)),
        "Print" to (tx(R.string.the_print_section) to tx(R.string.turn_the_part_for_printing_see)),
        "Sketch" to (tx(R.string.start_a_sketch) to tx(R.string.pick_xy_xz_yz_a_flat)),
        tx(R.string.finish_sketch) to (tx(R.string.close_the_sketch) to tx(R.string.its_closed_shapes_are_shaded_and)),
        tx(R.string.finger_draw) to (tx(R.string.draw_with_a_finger_too) to tx(R.string.off_only_the_pen_draws_and)),
        "Parameters" to (tx(R.string.named_values) to tx(R.string.make_values_like_wall_2_and)),
        tx(R.string.views) to (tx(R.string.standard_views) to tx(R.string.home_front_top_and_the_rest)),
    )

    /** Every tool with its tip, for the Help screen. */
    val all: List<Triple<String, String, String>> get() = tips.map { (k, v) -> Triple(k, v.first, v.second) }

    fun of(name: String): Pair<String, String>? = tips[name] ?: if (name == "Light" || name == "Dark") {
        tx(R.string.switch_theme) to tx(R.string.light_or_dark_screen_also_in)
    } else null
}

/** Shows the tool's tip on long-press (or pen hover) around [content]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WithTip(name: String, content: @Composable () -> Unit) {
    val tip = ToolTips.of(name)
    if (tip == null) { content(); return }
    TooltipBox(
        positionProvider = TooltipDefaults.rememberRichTooltipPositionProvider(),
        tooltip = {
            RichTooltip(title = { Text(app.styluscad.shown(name)) }) { Text("${tip.first}\n${tip.second}") }
        },
        state = rememberTooltipState(isPersistent = true),
    ) { content() }
}
