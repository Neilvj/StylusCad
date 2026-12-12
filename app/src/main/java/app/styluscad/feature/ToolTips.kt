package app.styluscad.feature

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
        "Line" to ("Draw straight lines." to "Drag with the pen. Lines within 3° snap horizontal or vertical; ends snap to points so shapes close."),
        "Arc" to ("Draw a curved line through three points." to "Drag one stroke: start, bend, end. The arc passes through the bend."),
        "Circle" to ("Draw a circle." to "Put the pen on the centre and drag out to the size. Type the exact diameter in its box."),
        "Polygon" to ("Draw a regular polygon." to "Pick the number of sides, then drag from the centre to a corner. The sides stay equal; size it by its diameter."),
        "Spline" to ("Draw a smooth curve." to "Draw it in one stroke; a smooth curve is fitted through a few points of it. Drag the points to reshape it. End on the start to close it."),
        "Sweep" to ("Move a shape along a path." to "Tap the profile sketch (a closed shape), then a line, arc or spline in another sketch as the path. Start the path on the profile."),
        "Loft" to ("A smooth solid between shapes." to "Tap two or more sketches on separate planes, in order. The solid passes through the closed shape of each."),
        "Mirror" to ("Mirror a body through a plane." to "Tap the body, pick the plane (XY, XZ, YZ or one of yours) and whether the copy is a new body or joined on."),
        "Rectangle" to ("Draw a rectangle." to "Drag from one corner to the opposite one. Sides stay horizontal and vertical."),
        "Select" to ("Pick pieces of the sketch." to "Tap pieces, or drag a box: left to right takes what's fully inside, right to left what it touches. Then delete, constrain, mirror or pattern them."),
        "Dimension" to ("Add a size to a piece." to "Tap a line, circle or arc, then tap its box to type the value. Drag the box to move it."),
        "Constraint" to ("Add a rule between pieces." to "Pick a rule (parallel, tangent, equal…) in the bar, then tap the pieces it applies to."),
        "Trim" to ("Cut away part of a line, circle or arc." to "Hover or rest the pen to see the piece in red; lift on the spot to cut it, up to where it crosses something."),
        "Offset" to ("Copy a whole shape at a distance." to "Tap the shape, type the distance. Positive goes outwards, negative inwards."),
        "Fillet" to ("Round a corner." to "In a sketch: tap a corner where two lines meet and type the radius. On the model: tap edges and type the radius."),
        "Project" to ("Copy part of the model into the sketch." to "Tap an edge, face or corner; it becomes fixed lines you can snap to and build shapes from."),
        // Solid tools
        "Extrude" to ("Turn a closed sketch shape into a solid." to "Choose new body, join or cut, then type the distance. Negative goes the other way."),
        "Revolve" to ("Spin a sketch shape round an axis." to "Pick the U or V axis, or tap a sketch line, then type the angle (360 = all round)."),
        "Chamfer" to ("Bevel edges." to "Tap the edges, then type the distance. Tap an edge again to drop it."),
        "Shell" to ("Hollow a body out." to "Tap the faces to leave open (none = closed hollow), then type the wall thickness."),
        "Hole" to ("Drill a round hole." to "Tap the face where it goes. Pick a screw size (M2–M10) or type the diameter, depth or through-all, and a counterbore."),
        "Pattern" to ("Copy a body in a row or round an axis." to "Tap the body, pick row or round and the axis, then the count and spacing or angle."),
        "Combine" to ("Join, cut or intersect bodies." to "Tap the body to keep, then the bodies to combine with it."),
        "Press/pull" to ("Push or pull a flat face." to "Tap the face and type the distance: positive pulls out, negative pushes in."),
        "Draft" to ("Tilt side faces, for easier release or printing." to "Tap the faces, pick the pull direction and type the angle."),
        "Split" to ("Cut a body in two with a plane." to "Tap the body, pick XY, XZ, YZ (with an offset) or one of your planes."),
        "Plane" to ("Make a plane to sketch on or split with." to "Start from XY, XZ, YZ or a tapped face, then move it and tilt it."),
        "Move" to ("Move or turn a component." to "Type how far along X, Y, Z and an angle about an axis through its centre."),
        "Joint" to ("Fit one component to another." to "Tap a spot on the part that moves, then on the part it fits to. Choose rigid, hinge or slider."),
        "Measure" to ("Measure the model." to "Tap one thing for its size, or two for the distance and angle between them."),
        // Top bar
        "≡" to ("Menu." to "New design, open, insert, save, export, settings."),
        "Undo" to ("Step back one change." to "In a sketch it undoes sketch changes; otherwise design steps."),
        "Redo" to ("Put back what Undo took away." to "Works while sketching."),
        "Design" to ("The design section." to "Sketch and model the part."),
        "Print" to ("The print section." to "Turn the part for printing, see overhangs, add breakaway support fins and export as printed."),
        "Sketch" to ("Start a sketch." to "Pick XY, XZ, YZ, a flat face or one of your planes."),
        "Finish sketch" to ("Close the sketch." to "Its closed shapes are shaded and ready to extrude or revolve."),
        "Finger draw" to ("Draw with a finger too." to "Off: only the pen draws and fingers move the view. Two fingers always pan and zoom."),
        "Parameters" to ("Named values." to "Make values like wall = 2 and use them in any box with the ƒx key. Change one and the design follows."),
        "Views ▾" to ("Standard views." to "Home, front, top and the rest, 90° turns, fit to screen, section view."),
    )

    /** Every tool with its tip, for the Help screen. */
    val all: List<Triple<String, String, String>> get() = tips.map { (k, v) -> Triple(k, v.first, v.second) }

    fun of(name: String): Pair<String, String>? = tips[name] ?: if (name == "Light" || name == "Dark") {
        "Switch theme." to "Light or dark screen. Also in Settings."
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
            RichTooltip(title = { Text(name) }) { Text("${tip.first}\n${tip.second}") }
        },
        state = rememberTooltipState(isPersistent = true),
    ) { content() }
}
