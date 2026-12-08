package io.horizontalsystems.walletkit.modules.enteraddress

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout

/**
 * A column whose last child is stretched to the column's minimum height. Inside a
 * scrolling parent a weight has no room to share out, so this is what lets the surface
 * under the input reach the end of the screen and still grow with its content.
 */
@Composable
internal fun LastFillsColumn(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val loose = constraints.copy(minHeight = 0)
        val leading = measurables.dropLast(1).map { it.measure(loose) }
        val used = leading.sumOf { it.height }
        val last = measurables.lastOrNull()
            ?.measure(loose.copy(minHeight = (constraints.minHeight - used).coerceAtLeast(0)))
        val placeables = leading + listOfNotNull(last)

        layout(constraints.maxWidth, placeables.sumOf { it.height }) {
            var y = 0
            placeables.forEach {
                it.place(0, y)
                y += it.height
            }
        }
    }
}
