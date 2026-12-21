package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapStatus
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeSpace
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

/**
 * A created link and its code. The code spends the link, so screenshots are blocked and the
 * passcode is asked first; only the link's id is in the page.
 */
@Serializable
data class PrepaidLinkSharePage(
    val linkId: String,
    // Set only right after paying; it is not saved, so a restored page asks for the passcode again.
    @Transient val skipAuthorization: Boolean = false,
) : HSPage(screenshotEnabled = false, requireAuthorization = !skipAuthorization) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val version by PrepaidLinkStore.instance.version.collectAsState()
        val record by produceState<PrepaidLinkRecord?>(null, linkId, version) {
            value = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.visibleLinks().firstOrNull { it.id == linkId } }
        }
        var checking by remember(linkId) { mutableStateOf(false) }
        LaunchedEffect(linkId) { PrepaidLinkChainCheck.watchOne(PrepaidLinkStore.instance, linkId) { checking = it } }
        val openTransaction = rememberTransactionOpener(navigation)
        HSScaffold(
            title = stringResource(R.string.PrepaidLinkShare_Title),
            onBack = navigation::removeLastOrNull,
            bottomBar = {
                record?.takeIf { it.fundingTxId != null || it.payCoinCode != null }?.let { shown ->
                    ButtonsGroupWithShade {
                        // The creator can take back a link nobody has redeemed, through the usual redeem screen.
                        if (shown.chainStatus == PrepaidLinkChainStatus.Ready) {
                            HSButton(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .testTag(TestTags.PREPAID_LINK_SHARE_RECLAIM),
                                title = stringResource(R.string.PrepaidLinkRedeem_ToWallet),
                                onClick = {
                                    PrepaidLinkRedeemRequests.submit(shown.link, openFromMain = false)
                                    navigation.slideFromRight(PrepaidLinkRedeemPage)
                                },
                            )
                            VSpacer(12.dp)
                        }
                        HSButton(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag(TestTags.PREPAID_LINK_SHARE_VIEW_TX),
                            variant = ButtonVariant.Secondary,
                            style = ButtonStyle.Solid,
                            title = stringResource(R.string.PrepaidLinkReceipt_ViewTx),
                            onClick = { openTransaction { findPaymentTransaction(shown) } },
                        )
                    }
                }
            },
        ) {
            record?.let { PrepaidLinkShareContent(it, checking) }
        }
    }
}

@Composable
private fun PrepaidLinkShareContent(record: PrepaidLinkRecord, checking: Boolean) {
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
        shareNotice(record, checking)?.let {
            ShareNotice(it)
            VSpacer(16.dp)
        }
        if (record.chainStatus == PrepaidLinkChainStatus.Confirming) {
            record.chainConfirmations?.let { ConfirmationsBar(it) }
        }
        if (canShare(record)) {
            PrepaidLinkShareCode(
                code = PrepaidLinkCode.fromLink(record.link).orEmpty(),
                message = record.description,
                qrShown = qrShown,
                onShowQr = { qrShown = true },
            )
        }
        if (checking) {
            VSpacer(16.dp)
            CircularProgressIndicator(modifier = Modifier.size(24.dp), color = ComposeAppTheme.colors.grey, strokeWidth = 2.dp)
        }
        SlowCheckHint(checking && record.chainStatus == null, R.string.PrepaidLinkShare_SlowHint)
        VSpacer(32.dp)
        PrepaidLinkInvoice(record)
        BottomBarShadeSpace()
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

// A code is shared only while it may still hold funds for its recipient.
// A CrossPay order's "completed" is the provider's word, so its link waits until the chain shows the funds.
private fun canShare(record: PrepaidLinkRecord): Boolean = record.state == PrepaidLinkState.Funded &&
    (record.payCoinCode == null || record.fundsSeen) &&
    record.chainStatus != PrepaidLinkChainStatus.Redeeming && record.chainStatus != PrepaidLinkChainStatus.Redeemed &&
    !paymentMissing(record)

// The running order's step, and the exchange's own estimate of the time left when it gave one.
@Composable
private fun orderNotice(record: PrepaidLinkRecord): String {
    val coin = record.payCoinCode ?: stringResource(R.string.PrepaidLinkShare_YourCoin)
    val step = when (record.orderStatus) {
        SwapStatus.Depositing.name -> stringResource(R.string.PrepaidLinkShare_OrderDepositing, coin)
        SwapStatus.Swapping.name -> stringResource(R.string.PrepaidLinkShare_OrderSwapping, coin)
        SwapStatus.Sending.name -> stringResource(R.string.PrepaidLinkShare_OrderSending)
        else -> stringResource(R.string.PrepaidLinkShare_Paying, coin)
    }
    val minutesLeft = record.orderExpectedAt?.let { (it - System.currentTimeMillis()) / MILLIS_PER_MINUTE }
    return if (minutesLeft != null && minutesLeft > 0) {
        step + "\n" + stringResource(R.string.PrepaidLinkShare_OrderEta, minutesLeft.toInt())
    } else {
        step
    }
}

private const val MILLIS_PER_MINUTE = 60_000L

// What keeps a link from being shared before its funds were ever seen.
@Composable
private fun paymentNotice(record: PrepaidLinkRecord): String? = when {
    record.state == PrepaidLinkState.Sending -> stringResource(R.string.PrepaidLinkShare_Sending)
    record.state == PrepaidLinkState.NotSent -> stringResource(R.string.PrepaidLinkShare_NotSent)
    record.state == PrepaidLinkState.Created -> stringResource(R.string.PrepaidLinkShare_NotPaid)
    record.state == PrepaidLinkState.Paying -> orderNotice(record)
    record.state == PrepaidLinkState.PaymentFailed -> stringResource(R.string.PrepaidLinkShare_PaymentFailed)
    paymentMissing(record) -> stringResource(R.string.PrepaidLinkShare_NotArrived)
    record.payCoinCode != null && !record.fundsSeen -> stringResource(R.string.PrepaidLinkShare_CoinArriving)
    else -> null
}

@Composable
private fun shareNotice(record: PrepaidLinkRecord, checking: Boolean): String? {
    val confirmations = record.chainConfirmations
    val paymentNotice = paymentNotice(record)
    return when {
        record.chainStatus == null && checking -> stringResource(R.string.PrepaidLinkShare_Checking)
        paymentNotice != null -> paymentNotice
        record.chainStatus == PrepaidLinkChainStatus.Redeemed -> stringResource(R.string.PrepaidLinkShare_Redeemed)
        record.chainStatus == PrepaidLinkChainStatus.Redeeming -> stringResource(R.string.PrepaidLinkShare_Redeeming)
        record.chainStatus == PrepaidLinkChainStatus.Ready -> null
        record.chainStatus == PrepaidLinkChainStatus.Confirming && confirmations != null -> stringResource(
            R.string.PrepaidLinkRedeem_Confirming,
            confirmations,
            PrepaidLinkConfirmations.REQUIRED,
            PrepaidLinkConfirmations.minutesLeft(confirmations, record.chainBlockSeconds),
        )
        else -> stringResource(R.string.PrepaidLinkShare_NotInBlockYet)
    }
}

// The transaction that paid the link: its ZEC funding send, or the coin payment of its CrossPay order.
private suspend fun findPaymentTransaction(record: PrepaidLinkRecord): TransactionRecord? {
    val funding = record.fundingTxId?.takeIf { record.payCoinCode == null }
    return if (funding != null) {
        findWalletTransaction(funding, BlockchainType.Zcash)
    } else {
        App.swapRecordManager.getAll()
            .filter { it.recipientAddress == record.address }
            .maxByOrNull { it.timestamp }
            ?.let { swap -> swap.transactionHash?.let { findWalletTransaction(it, BlockchainType.fromUid(swap.tokenInBlockchainTypeUid)) } }
    }
}
