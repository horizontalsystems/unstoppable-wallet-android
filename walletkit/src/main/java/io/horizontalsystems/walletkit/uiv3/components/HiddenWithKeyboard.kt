package io.horizontalsystems.walletkit.uiv3.components

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection

/**
 * Content that gives its place to the keyboard: shown while the keyboard is closed and removed
 * from the layout while it is open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HiddenWithKeyboard(content: @Composable () -> Unit) {
    if (!WindowInsets.isImeVisible) {
        content()
    }
}

/** As above, for content laid out with [keyboardInsets] from [rememberTabContentImeInsets]. */
@Composable
fun HiddenWithKeyboard(keyboardInsets: WindowInsets, content: @Composable () -> Unit) {
    val density = LocalDensity.current
    val keyboardClosed by remember(keyboardInsets, density) {
        derivedStateOf { keyboardInsets.getBottom(density) == 0 }
    }
    if (keyboardClosed) {
        content()
    }
}

/**
 * The keyboard's inset for the content of one folder tab. A tab switch closes the keyboard while
 * the content changes, and content that followed the keyboard down would move on its own during
 * the switch. So this inset follows an opening keyboard, but drops to zero as soon as the
 * keyboard starts to close: the content takes its final place at once and the keyboard slides
 * away over it. With [leaving], for the tab being left, it stays as it was.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun rememberTabContentImeInsets(leaving: Boolean): WindowInsets {
    val ime = WindowInsets.ime
    val imeTarget = WindowInsets.imeAnimationTarget
    val isLeaving = rememberUpdatedState(leaving)

    return remember(ime, imeTarget) {
        object : WindowInsets {
            private var bottom = 0

            override fun getBottom(density: Density): Int {
                if (!isLeaving.value) {
                    bottom = minOf(ime.getBottom(density), imeTarget.getBottom(density))
                }
                return bottom
            }

            override fun getLeft(density: Density, layoutDirection: LayoutDirection) = 0
            override fun getRight(density: Density, layoutDirection: LayoutDirection) = 0
            override fun getTop(density: Density) = 0
        }
    }
}
