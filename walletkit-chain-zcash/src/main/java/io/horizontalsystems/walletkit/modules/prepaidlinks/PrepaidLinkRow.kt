package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.uiv3.TestTags
import java.text.DateFormat
import java.util.Date

@Composable
internal fun PrepaidLinkRow(record: PrepaidLinkRecord, background: Color, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(background)
            .clickable(onClick = onClick)
            .testTag(TestTags.prepaidLinksItem(record.id))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = PrepaidLinkAmounts.format(record.amount.toBigDecimal()),
                style = ComposeAppTheme.typography.body,
                color = ComposeAppTheme.colors.leah,
            )
            Text(
                text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.createdAt)),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
            )
        }
        Text(
            text = statusLabel(record),
            style = ComposeAppTheme.typography.subhead,
            color = if (record.chainStatus == PrepaidLinkChainStatus.Ready) ComposeAppTheme.colors.remus else ComposeAppTheme.colors.grey,
        )
    }
}

@Composable
internal fun statusLabel(record: PrepaidLinkRecord): String {
    val confirmations = record.chainConfirmations
    val coin = record.payCoinCode
    return if (record.state == PrepaidLinkState.Paying && coin != null) {
        stringResource(R.string.PrepaidLinks_State_Paying, coin)
    } else if (record.chainStatus == PrepaidLinkChainStatus.Confirming && confirmations != null) {
        stringResource(R.string.PrepaidLinks_State_ConfirmingCount, confirmations, PrepaidLinkConfirmations.REQUIRED)
    } else {
        stringResource(statusText(record))
    }
}

/** The list sections, in the order they show: what can be shared first, what is done last. */
internal enum class PrepaidLinkGroup(@param:StringRes val title: Int) {
    Ready(R.string.PrepaidLinks_State_Ready),
    InProgress(R.string.PrepaidLinks_GroupInProgress),
    NotPaid(R.string.PrepaidLinks_State_NotPaid),
    Redeemed(R.string.PrepaidLinks_State_Redeemed),
}

internal fun groupOf(record: PrepaidLinkRecord): PrepaidLinkGroup = when (statusText(record)) {
    R.string.PrepaidLinks_State_Ready -> PrepaidLinkGroup.Ready
    R.string.PrepaidLinks_State_Redeemed -> PrepaidLinkGroup.Redeemed
    R.string.PrepaidLinks_State_NotArrived,
    R.string.PrepaidLinks_State_NotSent,
    R.string.PrepaidLinks_State_NotPaid,
    R.string.PrepaidLinks_State_PaymentFailed -> PrepaidLinkGroup.NotPaid
    else -> PrepaidLinkGroup.InProgress
}

// A paid link shows what the chain last showed; before any check it has only been sent.
private fun statusText(record: PrepaidLinkRecord): Int = when {
    paymentMissing(record) -> R.string.PrepaidLinks_State_NotArrived
    record.state == PrepaidLinkState.Sending -> R.string.PrepaidLinks_State_Sending
    record.state == PrepaidLinkState.NotSent -> R.string.PrepaidLinks_State_NotSent
    record.state == PrepaidLinkState.Created -> R.string.PrepaidLinks_State_NotPaid
    record.state == PrepaidLinkState.Paying -> R.string.PrepaidLinks_State_PayingCoin
    record.state == PrepaidLinkState.PaymentFailed -> R.string.PrepaidLinks_State_PaymentFailed
    else -> when (record.chainStatus) {
        null, PrepaidLinkChainStatus.NoFunds -> R.string.PrepaidLinks_State_Paid
        PrepaidLinkChainStatus.Confirming -> R.string.PrepaidLinks_State_Confirming
        PrepaidLinkChainStatus.Ready -> R.string.PrepaidLinks_State_Ready
        PrepaidLinkChainStatus.Redeeming -> R.string.PrepaidLinks_State_Redeeming
        PrepaidLinkChainStatus.Redeemed -> R.string.PrepaidLinks_State_Redeemed
    }
}
