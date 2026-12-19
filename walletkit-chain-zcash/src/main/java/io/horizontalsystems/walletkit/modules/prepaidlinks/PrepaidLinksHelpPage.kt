package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.info.ui.InfoBody
import io.horizontalsystems.walletkit.modules.info.ui.InfoHeader
import io.horizontalsystems.walletkit.modules.info.ui.InfoSubHeader
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.serialization.Serializable

/** What prepaid links are, how creating and redeeming work, and what each status in the list means. */
@Serializable
data object PrepaidLinksHelpPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        HSScaffold(title = stringResource(R.string.PrepaidLinks_Help), onBack = navigation::removeLastOrNull) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
            ) {
                InfoHeader(R.string.PrepaidLinksHelp_Title)
                InfoBody(R.string.PrepaidLinksHelp_Intro)
                InfoSubHeader(R.string.PrepaidLinksHelp_CreateTitle)
                InfoBody(R.string.PrepaidLinksHelp_Create)
                InfoSubHeader(R.string.PrepaidLinksHelp_RedeemTitle)
                InfoBody(R.string.PrepaidLinksHelp_Redeem)
                InfoSubHeader(R.string.PrepaidLinksHelp_FeesTitle)
                InfoBody(R.string.PrepaidLinksHelp_Fees)
                InfoSubHeader(R.string.PrepaidLinksHelp_SafetyTitle)
                InfoBody(R.string.PrepaidLinksHelp_Safety)
                InfoSubHeader(R.string.PrepaidLinksHelp_BackupTitle)
                InfoBody(R.string.PrepaidLinksHelp_Backup)
                InfoSubHeader(R.string.PrepaidLinksHelp_StatusesTitle)
                STATUSES.forEach { (label, meaning) -> StatusRow(label, meaning) }
                VSpacer(44.dp)
            }
        }
    }

    // Each list status with what it means, in the order a link moves through them.
    private val STATUSES = listOf(
        R.string.PrepaidLinks_State_NotPaid to R.string.PrepaidLinksHelp_NotPaid,
        R.string.PrepaidLinks_State_PayingCoin to R.string.PrepaidLinksHelp_Paying,
        R.string.PrepaidLinks_State_PaymentFailed to R.string.PrepaidLinksHelp_PaymentFailed,
        R.string.PrepaidLinks_State_Sending to R.string.PrepaidLinksHelp_Sending,
        R.string.PrepaidLinks_State_NotSent to R.string.PrepaidLinksHelp_NotSent,
        R.string.PrepaidLinks_State_Paid to R.string.PrepaidLinksHelp_Paid,
        R.string.PrepaidLinks_State_NotArrived to R.string.PrepaidLinksHelp_NotArrived,
        R.string.PrepaidLinks_State_Confirming to R.string.PrepaidLinksHelp_Confirming,
        R.string.PrepaidLinks_State_Ready to R.string.PrepaidLinksHelp_Ready,
        R.string.PrepaidLinks_State_Redeeming to R.string.PrepaidLinksHelp_Redeeming,
        R.string.PrepaidLinks_State_Redeemed to R.string.PrepaidLinksHelp_Redeemed,
    )
}

@Composable
private fun StatusRow(@StringRes label: Int, @StringRes meaning: Int) {
    Column(modifier = Modifier.padding(horizontal = 32.dp, vertical = 8.dp)) {
        Text(
            text = stringResource(label),
            style = ComposeAppTheme.typography.subheadSB,
            color = ComposeAppTheme.colors.leah,
        )
        Text(
            text = stringResource(meaning),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
    }
}
