package io.horizontalsystems.walletkit.uiv3.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.ui.compose.components.IMenuItem
import io.horizontalsystems.walletkit.uiv3.components.bars.HSTopAppBar

@Composable
fun HSScaffold(
    title: String,
    menuItems: List<IMenuItem> = listOf(),
    onBack: (() -> Unit)? = null,
    backIcon: Int? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    bottomBar: @Composable () -> Unit = {},
    content: @Composable BoxScope.() -> Unit
) {
    Scaffold(
        topBar = {
            HSTopAppBar(title, menuItems, onBack, backIcon, leadingIcon)
        },
        bottomBar = bottomBar,
        backgroundColor = ComposeAppTheme.colors.tyler,
    ) {
        Box(
            modifier = Modifier
                .padding(it)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .fillMaxSize(),
            content = content
        )
    }
}
