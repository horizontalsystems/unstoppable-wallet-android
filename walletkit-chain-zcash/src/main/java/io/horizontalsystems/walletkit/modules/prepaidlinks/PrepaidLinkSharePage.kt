package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * A created link and its code. The code spends the link, so screenshots are blocked and the
 * passcode is asked first; only the link's id is in the page.
 */
@Serializable
data class PrepaidLinkSharePage(
    val linkId: String,
    val skipAuthorization: Boolean = false,
) : HSPage(screenshotEnabled = false, requireAuthorization = !skipAuthorization) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val version by PrepaidLinkStore.instance.version.collectAsState()
        val record by produceState<PrepaidLinkRecord?>(null, linkId, version) {
            value = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.get(linkId) }
        }
        HSScaffold(title = stringResource(R.string.PrepaidLinkShare_Title), onBack = navigation::removeLastOrNull) {
            record?.let { PrepaidLinkShareContent(it) }
        }
    }
}

@Composable
private fun PrepaidLinkShareContent(record: PrepaidLinkRecord) {
    var qrShown by rememberSaveable { mutableStateOf(false) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        VSpacer(24.dp)
        Text(
            modifier = Modifier.testTag(TestTags.PREPAID_LINK_SHARE_AMOUNT),
            text = PrepaidLinkAmounts.format(record.amount.toBigDecimal()),
            style = ComposeAppTheme.typography.headline1,
            color = ComposeAppTheme.colors.leah,
        )
        record.description?.let {
            VSpacer(16.dp)
            PrepaidLinkMessage(it)
        }
        VSpacer(24.dp)
        when (record.state) {
            PrepaidLinkState.Sending -> ShareNotice(stringResource(R.string.PrepaidLinkShare_Sending))
            PrepaidLinkState.NotSent -> ShareNotice(stringResource(R.string.PrepaidLinkShare_NotSent))
            PrepaidLinkState.Funded -> {
                ShareNotice(stringResource(R.string.PrepaidLinkShare_NotInBlockYet))
                VSpacer(16.dp)
                PrepaidLinkShareCode(
                    code = PrepaidLinkCode.fromLink(record.link).orEmpty(),
                    message = record.description,
                    qrShown = qrShown,
                    onShowQr = { qrShown = true },
                )
            }
        }
        VSpacer(32.dp)
    }
}

@Composable
internal fun ShareNotice(text: String) {
    Text(
        text = text,
        style = ComposeAppTheme.typography.subhead,
        color = ComposeAppTheme.colors.grey,
        textAlign = TextAlign.Center,
    )
}
