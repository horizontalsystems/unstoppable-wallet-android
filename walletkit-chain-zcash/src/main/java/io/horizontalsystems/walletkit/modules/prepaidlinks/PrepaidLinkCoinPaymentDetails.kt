package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.layout.Column
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer

/** What a link paid through CrossPay holds; the CrossPay screen shows what the coin costs. */
@Composable
internal fun PrepaidLinkCoinPaymentDetails(
    step: PrepaidLinkCreateStep.PayWithCoin,
    coin: String,
    message: String,
    orderCheckFailed: Boolean,
) {
    Column {
        DetailRow(
            stringResource(R.string.PrepaidLinkCreate_Confirm_Amount),
            PrepaidLinkAmounts.format(step.input.amount - PrepaidLinkAmounts.REDEEM_FEE_RESERVE),
        )
        DetailRow(
            stringResource(R.string.PrepaidLinkCreate_Confirm_RedeemFee),
            PrepaidLinkAmounts.format(PrepaidLinkAmounts.REDEEM_FEE_RESERVE),
        )
        DetailRow(stringResource(R.string.PrepaidLinkCreate_PayWith), coin)
        message.trim().takeIf { it.isNotEmpty() }?.let {
            VSpacer(16.dp)
            PrepaidLinkMessage(it)
        }
        VSpacer(16.dp)
        Text(
            text = stringResource(R.string.PrepaidLinkCreate_CoinNote, coin),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
        if (orderCheckFailed) {
            VSpacer(16.dp)
            Text(
                text = stringResource(R.string.PrepaidLinkCreate_Error_OrderCheck),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.lucian,
            )
        }
    }
}
