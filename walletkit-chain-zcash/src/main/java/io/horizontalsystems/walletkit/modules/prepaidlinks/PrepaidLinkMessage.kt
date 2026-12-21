package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.layout.Column
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags

private const val MESSAGE_MAX_LINES = 4

/** The sender's message, labelled and capped so it reads as their words, not the app's. */
@Composable
internal fun PrepaidLinkMessage(text: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = stringResource(R.string.PrepaidLinkRedeem_Message),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
        VSpacer(4.dp)
        Text(
            modifier = Modifier.testTag(TestTags.PREPAID_LINK_REDEEM_MESSAGE),
            text = "\u201C$text\u201D",
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.leah,
            textAlign = TextAlign.Center,
            maxLines = MESSAGE_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
