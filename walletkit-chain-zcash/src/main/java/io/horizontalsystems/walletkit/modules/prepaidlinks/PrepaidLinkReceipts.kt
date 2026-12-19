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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoPage
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoPayload
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import timber.log.Timber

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
            value = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.receipt(receiptId) }
        }
        val view = LocalView.current
        val scope = rememberCoroutineScope()
        // The wallet's own page shows the transaction's live status. Funds sent to a Zcash name never
        // reach this wallet, so those receipts have no button.
        var opening by remember { mutableStateOf(false) }
        val viewTransaction: (PrepaidLinkReceipt) -> Unit = viewTransaction@{ shown ->
            if (opening) return@viewTransaction
            opening = true
            scope.launch {
                try {
                    val record = findReceiptTransaction(shown)
                    if (record != null) {
                        TransactionInfoPayload.record = record
                        navigation.slideFromBottom(TransactionInfoPage)
                    } else {
                        HudHelper.showErrorMessage(view, R.string.PrepaidLinkReceipt_TxNotInWallet)
                    }
                } finally {
                    opening = false
                }
            }
        }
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
                            onClick = { viewTransaction(shown) },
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
                VSpacer(32.dp)
            }
        }
    }
}

/** The wallet transaction that redeemed [receipt], or null when this account's wallet has none. */
private suspend fun findReceiptTransaction(receipt: PrepaidLinkReceipt): TransactionRecord? = attempt {
    withContext(Dispatchers.IO) {
        // Another account's wallet can't hold it, so its history is not searched.
        receipt.takeIf { it.accountId == App.accountManager.activeAccount?.id }
            ?.txIds?.firstNotNullOfOrNull { findWalletTransaction(it) }
    }
}.onFailure { Timber.w("Prepaid link transaction lookup failed: %s", it::class.java.simpleName) }.getOrNull()

/** The active account's Zcash transaction with [txId], searched newest first through a bounded history. */
private suspend fun findWalletTransaction(txId: String): TransactionRecord? {
    val wallet = App.walletManager.activeWallets.firstOrNull { it.token.blockchainType == BlockchainType.Zcash }
    val adapter = wallet?.let { App.transactionAdapterManager.getAdapter(it.transactionSource) }
    var from: TransactionRecord? = null
    var found: TransactionRecord? = null
    var pages = 0
    while (adapter != null && found == null && pages < HISTORY_PAGES) {
        val page = adapter.getTransactions(from, null, HISTORY_PAGE_SIZE, FilterTransactionType.All, null)
        found = page.firstOrNull { it.transactionHash.equals(txId, ignoreCase = true) }
        pages = if (page.size < HISTORY_PAGE_SIZE) HISTORY_PAGES else pages + 1
        from = page.lastOrNull()
    }
    return found
}

private const val HISTORY_PAGE_SIZE = 50
private const val HISTORY_PAGES = 10
