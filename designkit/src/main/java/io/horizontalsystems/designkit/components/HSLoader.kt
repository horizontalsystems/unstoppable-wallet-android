package io.horizontalsystems.designkit.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme

// Figma draws the loader on a 24 unit grid: a 2 unit ring, 2 units in from the edge.
private const val LOADER_GRID = 24f
private const val LOADER_RING_WIDTH = 2f
private const val LOADER_RING_INSET = 2f
private const val LOADER_TRACK_ALPHA = 0.15f

// The Figma prototype turns the ring a quarter every 300 ms, linearly.
private const val LOADER_TURN_MILLIS = 1200

// Positions along the diagonal of the ring's bounding square: solid up to the first, gone by the
// second, which leaves the far quarter of the ring empty.
private const val LOADER_GRADIENT_SOLID_UNTIL = 0.2026f
private const val LOADER_GRADIENT_GONE_AT = 0.5952f

/**
 * The `icon / animated / loader` icon: a ring that fades out along its length and turns without
 * end, for work whose progress is not known.
 */
@Composable
fun HSLoader(
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    val rotation = rememberLoaderRotation()
    val color = ComposeAppTheme.colors.orange
    val trackColor = ComposeAppTheme.colors.leah.copy(alpha = LOADER_TRACK_ALPHA)

    Canvas(modifier = modifier.progressSemantics().size(size)) {
        val unit = this.size.minDimension / LOADER_GRID
        drawLoaderRing(
            rotation = rotation.value,
            strokeWidth = LOADER_RING_WIDTH * unit,
            color = color,
            trackColor = trackColor,
            inset = LOADER_RING_INSET * unit,
        )
    }
}

/**
 * The angle of the loader's ring, in degrees. Read it in the draw phase, so that the turning ring
 * redraws without recomposing.
 */
@Composable
fun rememberLoaderRotation(): State<Float> {
    val transition = rememberInfiniteTransition(label = "loader")
    return transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(durationMillis = LOADER_TURN_MILLIS, easing = LinearEasing)),
        label = "loader rotation",
    )
}

/**
 * Draws the loader's ring into the drawing area, its outer edge [inset] from the area's edge, for
 * a component that carries the ring at its own size and weight.
 */
fun DrawScope.drawLoaderRing(
    rotation: Float,
    strokeWidth: Float,
    color: Color,
    trackColor: Color,
    inset: Float = 0f,
) {
    val radius = size.minDimension / 2 - inset - strokeWidth / 2
    val stroke = Stroke(width = strokeWidth)

    drawCircle(color = trackColor, radius = radius, style = stroke)
    rotate(rotation) {
        drawCircle(
            brush = Brush.linearGradient(
                LOADER_GRADIENT_SOLID_UNTIL to color,
                LOADER_GRADIENT_GONE_AT to color.copy(alpha = 0f),
                start = center + Offset(-radius, radius),
                end = center + Offset(radius, -radius),
            ),
            radius = radius,
            style = stroke,
        )
    }
}

@Preview
@Composable
private fun Preview_HSLoader() {
    ComponentPreview {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            HSLoader()
            HSLoader(size = 20.dp)
        }
    }
}
