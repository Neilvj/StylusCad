package app.styluscad.feature

import app.styluscad.scaledWidth
import app.styluscad.tx
import app.styluscad.R
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.styluscad.NativeCore
import app.styluscad.sketch.SketchColors

/**
 * The browser: the design's components with their bodies and sketches.
 * Tap a component to make it active (new sketches and extrudes go there),
 * the eye to show or hide it, ⋯ to rename or delete. Assemblies can add
 * components; a part has exactly one.
 */
@Composable
fun BrowserPanel(
    kind: DesignKind,
    components: List<NativeCore.ComponentInfo>,
    sketchCounts: Map<Int, Int>,
    open: Boolean,
    colors: SketchColors,
    onToggleOpen: () -> Unit,
    onActivate: (Int) -> Unit,
    onToggleVisible: (Int) -> Unit,
    onAdd: () -> Unit,
    onRename: (Int, String) -> Unit,
    onDelete: (Int) -> Unit,
    joints: List<String> = emptyList(),
    onEditJoint: (Int) -> Unit = {},
    onCheckFit: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var renaming by remember { mutableStateOf<NativeCore.ComponentInfo?>(null) }

    Surface(
        color = colors.panel,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, colors.border),
        modifier = modifier.scaledWidth(248.dp),
    ) {
        Column(Modifier.padding(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                    .clickable(onClickLabel = if (open) tx(R.string.close_browser) else tx(R.string.open_browser), onClick = onToggleOpen)
                    .padding(horizontal = 10.dp),
            ) {
                Text(if (open) "▾" else "▸", color = colors.muted, fontSize = 14.sp)
                Text(
                    if (kind == DesignKind.Assembly) tx(R.string.components, (components.size)) else "PART",
                    color = colors.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            if (!open) return@Column

            for (c in components) {
                ComponentRow(
                    c = c,
                    sketches = sketchCounts[c.id] ?: 0,
                    canDelete = components.size > 1,
                    colors = colors,
                    onActivate = { onActivate(c.id) },
                    onToggleVisible = { onToggleVisible(c.id) },
                    onRename = { renaming = c },
                    onDelete = { onDelete(c.id) },
                )
            }
            if (kind == DesignKind.Assembly) {
                Box(
                    contentAlignment = Alignment.CenterStart,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onAdd).padding(horizontal = 12.dp),
                ) {
                    Text(tx(R.string.new_component), color = colors.line, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                if (joints.isNotEmpty()) {
                    Text(tx(R.string.joints_tap_to_change), color = colors.muted, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 2.dp))
                    joints.forEachIndexed { index, label ->
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                                .clickable { onEditJoint(index) }.padding(horizontal = 12.dp),
                        ) { Text(label, color = colors.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
                if (components.size > 1) {
                    Box(
                        contentAlignment = Alignment.CenterStart,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp))
                            .clickable(onClick = onCheckFit).padding(horizontal = 12.dp),
                    ) {
                        Text(tx(R.string.check_fit_overlaps), color = colors.line, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    renaming?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text(tx(R.string.rename_component)) },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { onRename(c.id, name.trim()); renaming = null }, enabled = name.isNotBlank()) { Text(tx(R.string.rename_3)) }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text(tx(R.string.cancel)) } },
        )
    }
}

@Composable
private fun ComponentRow(
    c: NativeCore.ComponentInfo,
    sketches: Int,
    canDelete: Boolean,
    colors: SketchColors,
    onActivate: () -> Unit,
    onToggleVisible: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(shape)
            .background(if (c.active) colors.line.copy(alpha = 0.18f) else Color.Transparent)
            .clickable(onClickLabel = tx(R.string.make_active), onClick = onActivate)
            .padding(start = 10.dp),
    ) {
        // Filled dot = active component.
        Box(
            Modifier.size(10.dp).clip(CircleShape)
                .background(if (c.active) colors.line else colors.border),
        )
        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            Text(
                c.name, color = if (c.visible) colors.text else colors.muted, fontSize = 14.sp,
                fontWeight = if (c.active) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            val bodies = when (c.bodies) { 0 -> tx(R.string.no_bodies); 1 -> tx(R.string.n_1_body); else -> "${c.bodies} bodies" }
            val sk = when (sketches) { 0 -> ""; 1 -> tx(R.string.n_1_sketch); else -> tx(R.string.sketches, (sketches)) }
            Text(bodies + sk + if (c.visible) "" else tx(R.string.hidden), color = colors.muted, fontSize = 11.sp)
        }
        SmallButton(if (c.visible) "Hide" else "Show", colors, onToggleVisible)
        Box {
            SmallButton("⋯", colors) { menu = true }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(tx(R.string.rename_3)) }, onClick = { menu = false; onRename() })
                if (canDelete) DropdownMenuItem(text = { Text(tx(R.string.delete_2)) }, onClick = { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun SmallButton(label: String, colors: SketchColors, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.heightIn(min = 44.dp).widthIn(min = 44.dp).clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick).padding(horizontal = 8.dp),
    ) {
        Text(label, color = colors.muted, fontSize = 13.sp)
    }
}
