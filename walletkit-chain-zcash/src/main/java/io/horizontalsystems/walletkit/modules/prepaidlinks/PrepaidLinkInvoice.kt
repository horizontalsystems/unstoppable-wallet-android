package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.text.DateFormat
import java.util.Date

/** One line of a link's invoice; [key] names it in test tags, and a [copyable] line copies its value when tapped. */
internal data class InvoiceLine(
    val key: String,
    @param:StringRes val label: Int,
    val value: String,
    val copyable: Boolean = false,
)

/** The CrossPay order that paid a link, as the invoice shows it. */
internal data class InvoiceOrder(
    val amountIn: String,
    val coin: String,
    val amountOut: String?,
    val provider: String,
    val paymentTx: String?,
    val payoutTx: String?,
    val orderId: String?,
)

/** What the creator paid for [record] and where it went. Nothing here can spend the link. */
internal fun invoiceLines(
    record: PrepaidLinkRecord,
    order: InvoiceOrder?,
    created: String,
    zec: (BigDecimal) -> String = PrepaidLinkAmounts::format,
): List<InvoiceLine> = buildList {
    val amount = BigDecimal(record.amount)
    add(InvoiceLine("amount", R.string.PrepaidLinkCreate_Confirm_Amount, zec(amount)))
    add(InvoiceLine("redeem_fee", R.string.PrepaidLinkCreate_Confirm_RedeemFee, zec(PrepaidLinkAmounts.REDEEM_FEE_RESERVE)))
    val coin = record.payCoinCode
    when {
        // Without its swap record, a coin-paid link shows only the coin, never a ZEC total.
        coin != null && order == null -> add(InvoiceLine("paid_with", R.string.PrepaidLinkInvoice_PaidWith, coin))
        order != null -> addOrder(order, zec)
        else -> {
            val fee = record.networkFee?.toBigDecimalOrNull()
            fee?.let { add(InvoiceLine("network_fee", R.string.PrepaidLinkCreate_Confirm_NetworkFee, zec(it))) }
            val total = PrepaidLinkAmounts.fundingAmount(amount) + (fee ?: BigDecimal.ZERO)
            add(InvoiceLine("total", R.string.PrepaidLinkCreate_Confirm_Total, zec(total)))
            record.fundingTxId?.let { add(InvoiceLine("funding_tx", R.string.PrepaidLinkInvoice_FundingTx, it, true)) }
        }
    }
    add(InvoiceLine("created", R.string.PrepaidLinkInvoice_Created, created))
    add(InvoiceLine("address", R.string.PrepaidLinkInvoice_Address, record.address, true))
}

private fun MutableList<InvoiceLine>.addOrder(order: InvoiceOrder, zec: (BigDecimal) -> String) {
    add(InvoiceLine("paid_with", R.string.PrepaidLinkInvoice_PaidWith, "${order.amountIn} ${order.coin}"))
    order.amountOut?.let { add(InvoiceLine("delivered", R.string.PrepaidLinkInvoice_Delivered, zec(BigDecimal(it)))) }
    add(InvoiceLine("exchange", R.string.PrepaidLinkInvoice_Exchange, order.provider))
    order.paymentTx?.takeIf { it.isNotBlank() }?.let { add(InvoiceLine("payment_tx", R.string.PrepaidLinkInvoice_PaymentTx, it, true)) }
    order.payoutTx?.takeIf { it.isNotBlank() }?.let { add(InvoiceLine("payout_tx", R.string.PrepaidLinkInvoice_PayoutTx, it, true)) }
    order.orderId?.takeIf { it.isNotBlank() }?.let { add(InvoiceLine("order_id", R.string.PrepaidLinkInvoice_OrderId, it, true)) }
}

/** The creator's record of [record]: its status, what was paid, and the transactions that paid it. */
@Composable
internal fun PrepaidLinkInvoice(record: PrepaidLinkRecord) {
    val order by produceState<InvoiceOrder?>(null, record.id, record.state, record.orderStatus) {
        value = record.payCoinCode?.let {
            withContext(Dispatchers.IO) {
                App.swapRecordManager.getAll()
                    .filter { it.recipientAddress == record.address }
                    .maxByOrNull { it.timestamp }
                    ?.let { InvoiceOrder(it.amountIn, it.tokenInCoinCode, it.amountOut, it.providerName, it.transactionHash, it.outboundTransactionHash, it.providerSwapId) }
            }
        }
    }
    val created = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(record.createdAt))
    val lines = listOf(InvoiceLine("status", R.string.PrepaidLinkInvoice_Status, statusLabel(record))) + invoiceLines(record, order, created)
    InvoiceTable(lines, Modifier.testTag(TestTags.PREPAID_LINK_INVOICE))
}

/** Labelled lines under a "Details" header; a copyable line copies its value when tapped. */
@Composable
internal fun InvoiceTable(lines: List<InvoiceLine>, modifier: Modifier = Modifier) {
    val view = LocalView.current
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.PrepaidLinkInvoice_Title),
            style = ComposeAppTheme.typography.subheadSB,
            color = ComposeAppTheme.colors.grey,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        lines.forEach { line ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.prepaidLinkInvoiceLine(line.key))
                    .clickable(enabled = line.copyable, onClickLabel = stringResource(R.string.Button_Copy)) {
                        TextHelper.copyText(line.value)
                        HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)
                    }
                    .padding(vertical = 8.dp),
            ) {
                Text(
                    text = stringResource(line.label),
                    modifier = Modifier.weight(1f),
                    style = ComposeAppTheme.typography.subhead,
                    color = ComposeAppTheme.colors.grey,
                )
                Text(
                    text = line.value,
                    modifier = Modifier.weight(1f),
                    style = ComposeAppTheme.typography.subhead,
                    color = ComposeAppTheme.colors.leah,
                    textAlign = TextAlign.End,
                    maxLines = if (line.copyable) 1 else 3,
                    overflow = TextOverflow.MiddleEllipsis,
                )
            }
        }
    }
}
