package io.horizontalsystems.walletkit.modules.send.v2

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember

/**
 * Scrolls a focused field into the part of a scroll container that an overlay pinned to its
 * bottom leaves free. The container itself reaches under the overlay, so by default a caret
 * would come to rest behind it.
 *
 * [coveredHeight] is read on every request, so it may change after the spec is created.
 */
internal class CoveredBottomBringIntoViewSpec(
    private val coveredHeight: () -> Int,
) : BringIntoViewSpec {
    private val default = object : BringIntoViewSpec {}

    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val freeSize = (containerSize - coveredHeight()).coerceAtLeast(0f)
        return default.calculateScrollDistance(offset, size, freeSize)
    }
}

/** Applies [CoveredBottomBringIntoViewSpec] to the scroll containers in [content]. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BringIntoViewAboveBottomOverlay(
    coveredHeight: () -> Int,
    content: @Composable () -> Unit,
) {
    val spec = remember(coveredHeight) { CoveredBottomBringIntoViewSpec(coveredHeight) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}
