package io.horizontalsystems.walletkit.uiv3.components

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.runtime.Composable

/**
 * Content that gives its place to the keyboard: shown while the keyboard is closed and removed
 * from the layout while it is open. For a notice pinned above an action button, where the input,
 * the notice and the button do not fit above the keyboard together.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HiddenWithKeyboard(content: @Composable () -> Unit) {
    if (!WindowInsets.isImeVisible) {
        content()
    }
}
