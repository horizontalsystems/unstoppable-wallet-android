package io.horizontalsystems.walletkit.uiv3.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.ui.compose.components.IMenuItem
import io.horizontalsystems.walletkit.uiv3.components.bars.HSTopAppBar
import io.horizontalsystems.walletkit.uiv3.components.bottombars.bottomEdgeSpace

/**
 * A screen that ends above the three-button navigation bar: the content and the bottom bar both
 * stay clear of the buttons, and the page background shows behind them. In gesture navigation
 * the screen reaches the bottom edge and the handle is drawn over it. With the keyboard open the
 * screen ends at its top, so a pinned button rises with it. Screens need no inset handling of
 * their own.
 */
@Composable
fun HSScaffold(
    title: String,
    menuItems: List<IMenuItem> = listOf(),
    onBack: (() -> Unit)? = null,
    backIcon: Int? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    bottomBar: (@Composable () -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    Scaffold(
        // Painted first and padded second, so the background reaches the screen edge.
        // tappableElement is the bar's height with three buttons and zero with gestures. Its
        // top side is the status bar, which the top bar handles. The keyboard's inset
        // contains the navigation bar, so the larger of the two is taken, not their sum.
        modifier = Modifier
            .background(ComposeAppTheme.colors.tyler)
            .windowInsetsPadding(
                WindowInsets.tappableElement.only(WindowInsetsSides.Bottom).union(WindowInsets.ime)
            ),
        topBar = {
            HSTopAppBar(title, menuItems, onBack, backIcon, leadingIcon)
        },
        bottomBar = {
            // Whatever is placed here is kept clear of the gesture handle, so a bar needs no
            // padding of its own. Without a bar nothing is laid out: the space would otherwise
            // be taken from every page that has none.
            if (bottomBar != null) {
                Box(modifier = Modifier.bottomEdgeSpace()) {
                    bottomBar()
                }
            }
        },
        backgroundColor = ComposeAppTheme.colors.tyler,
    ) {
        Box(
            modifier = Modifier
                .padding(it)
                .fillMaxSize(),
            content = { content() }
        )
    }
}
