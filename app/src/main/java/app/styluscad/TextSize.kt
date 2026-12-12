package app.styluscad

import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Text size: the phone's own font size setting times the app's Text size
 * setting. Panels and rails that have a fixed width grow with the text
 * (up to the screen width) so labels aren't cut off.
 */
@Composable
fun WithTextSize(scale: Float, content: @Composable () -> Unit) {
    val d = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(d.density, d.fontScale * scale)) { content() }
}

/** A fixed width that grows with large text, never wider than the screen. */
fun Modifier.scaledWidth(w: Dp): Modifier = composed {
    val grow = LocalDensity.current.fontScale.coerceIn(1f, 1.6f)
    val screen = (LocalConfiguration.current.screenWidthDp - 16).dp
    width(minOf(w * grow, screen))
}
