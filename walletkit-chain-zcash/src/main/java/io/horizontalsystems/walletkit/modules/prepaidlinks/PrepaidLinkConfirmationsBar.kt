package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.LinearProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags

/** Confirmations read from the chain, out of the [PrepaidLinkConfirmations.REQUIRED] a link needs. */
@Composable
internal fun ConfirmationsBar(confirmations: Int) {
    LinearProgressIndicator(
        progress = confirmations.toFloat() / PrepaidLinkConfirmations.REQUIRED,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TestTags.PREPAID_LINK_CONFIRMATIONS),
        color = ComposeAppTheme.colors.jacob,
        backgroundColor = ComposeAppTheme.colors.blade,
    )
    VSpacer(16.dp)
}
