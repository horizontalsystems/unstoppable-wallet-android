package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeSpace
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

@Composable
internal fun PrepaidLinkReceiptList(receipts: List<PrepaidLinkReceipt>, onOpen: (PrepaidLinkReceipt) -> Unit) {
    Column {
        receipts.forEach { receipt -> PrepaidLinkReceiptRow(receipt, onClick = { onOpen(receipt) }) }
    }
}

@Composable
private fun PrepaidLinkReceiptRow(receipt: PrepaidLinkReceipt, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(TestTags.prepaidLinkReceipt(receipt.id))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = receipt.amount?.let { PrepaidLinkAmounts.format(BigDecimal(it)) }
                    ?: stringResource(R.string.PrepaidLinkReceipt_AmountUnknown),
                style = ComposeAppTheme.typography.body,
                color = ComposeAppTheme.colors.leah,
            )
            Text(
                text = formatDate(receipt.redeemedAt),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
            )
        }
        Text(
            text = destinationLabel(receipt),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
    }
}

@Composable
private fun destinationLabel(receipt: PrepaidLinkReceipt): String =
    (receipt.toName ?: receipt.accountName)?.let { stringResource(R.string.PrepaidLinkReceipt_ToName, it) }
        ?: stringResource(R.string.PrepaidLinkReceipt_ToThisWallet)

private fun formatDate(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

/** What a receipt shows: what arrived, when, where it went, and the transactions that sent it. */
internal fun receiptLines(
    receipt: PrepaidLinkReceipt,
    date: String,
    to: String,
    zec: (BigDecimal) -> String = PrepaidLinkAmounts::format,
): List<InvoiceLine> = buildList {
    receipt.amount?.let { add(InvoiceLine("amount", R.string.PrepaidLinkReceipt_Amount, zec(BigDecimal(it)))) }
    add(InvoiceLine("redeemed", R.string.PrepaidLinkReceipt_Redeemed, date))
    add(InvoiceLine("to", R.string.PrepaidLinkReceipt_To, to))
    receipt.description?.let { add(InvoiceLine("message", R.string.PrepaidLinkRedeem_Message, it)) }
    receipt.txIds.forEachIndexed { index, txId ->
        add(InvoiceLine("tx_$index", R.string.PrepaidLinkReceipt_Tx, txId, copyable = true))
    }
}

/** A prepaid link this wallet redeemed. It holds no key, so it can be screenshotted. */
@Serializable
data class PrepaidLinkReceiptPage(val receiptId: String) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val receipt by produceState<PrepaidLinkReceipt?>(null, receiptId) {
            value = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.visibleReceipts().firstOrNull { it.id == receiptId } }
        }
        val openTransaction = rememberTransactionOpener(navigation)
        HSScaffold(
            title = stringResource(R.string.PrepaidLinkReceipt_Title),
            onBack = navigation::removeLastOrNull,
            bottomBar = {
                receipt?.takeIf { it.toName == null && it.txIds.isNotEmpty() }?.let { shown ->
                    ButtonsGroupWithShade {
                        HSButton(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag(TestTags.PREPAID_LINK_RECEIPT_VIEW_TX),
                            title = stringResource(R.string.PrepaidLinkReceipt_ViewTx),
                            onClick = { openTransaction { findReceiptTransaction(shown) } },
                        )
                    }
                }
            },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
            ) {
                VSpacer(16.dp)
                receipt?.let {
                    val to = it.toName ?: it.accountName ?: stringResource(R.string.PrepaidLinkReceipt_ThisWallet)
                    InvoiceTable(receiptLines(it, formatDate(it.redeemedAt), to), Modifier.testTag(TestTags.PREPAID_LINK_RECEIPT))
                }
                BottomBarShadeSpace()
            }
        }
    }
}

/** The wallet transaction that redeemed [receipt], or null when this account's wallet has none. */
private suspend fun findReceiptTransaction(receipt: PrepaidLinkReceipt): TransactionRecord? =
    // Another account's wallet can't hold it, so its history is not searched.
    receipt.takeIf { it.accountId == App.accountManager.activeAccount?.id }
        ?.txIds?.firstNotNullOfOrNull { findWalletTransaction(it, BlockchainType.Zcash) }
