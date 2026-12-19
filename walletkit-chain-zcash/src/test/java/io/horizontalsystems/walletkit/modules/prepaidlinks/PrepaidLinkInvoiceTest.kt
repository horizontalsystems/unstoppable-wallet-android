package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class PrepaidLinkInvoiceTest {

    private val record = PrepaidLinkRecord(
        id = "id",
        link = "link",
        address = "u1link",
        amount = "0.001",
        description = null,
        createdAt = 0,
        state = PrepaidLinkState.Funded,
        fundingTxId = "fundingtx",
        networkFee = "0.00015",
    )

    private fun lines(order: InvoiceOrder? = null, of: PrepaidLinkRecord = record) =
        invoiceLines(of, order, "created") { it.stripTrailingZeros().toPlainString() }

    private fun List<InvoiceLine>.value(label: Int) = first { it.label == label }.value

    @Test
    fun zecPayment_totalsTheAmountRedeemFeeAndNetworkFee() {
        val lines = lines()
        assertEquals("0.001", lines.value(R.string.PrepaidLinkCreate_Confirm_Amount))
        assertEquals("0.0001", lines.value(R.string.PrepaidLinkCreate_Confirm_RedeemFee))
        assertEquals("0.00015", lines.value(R.string.PrepaidLinkCreate_Confirm_NetworkFee))
        assertEquals("0.00125", lines.value(R.string.PrepaidLinkCreate_Confirm_Total))
        assertEquals("fundingtx", lines.value(R.string.PrepaidLinkInvoice_FundingTx))
        assertFalse(lines.any { it.label == R.string.PrepaidLinkInvoice_PaidWith })
    }

    @Test
    fun coinPayment_showsTheOrderInPlaceOfTheZecSend() {
        val order = InvoiceOrder("0.0165", "SOL", "0.0011", "NEAR Intents", "intx", null, "")
        val lines = lines(order, record.copy(payCoinCode = "SOL", fundingTxId = null, networkFee = null))
        assertEquals("0.0165 SOL", lines.value(R.string.PrepaidLinkInvoice_PaidWith))
        assertEquals("0.0011", lines.value(R.string.PrepaidLinkInvoice_Delivered))
        assertEquals("NEAR Intents", lines.value(R.string.PrepaidLinkInvoice_Exchange))
        assertEquals("intx", lines.value(R.string.PrepaidLinkInvoice_PaymentTx))
        assertFalse(lines.any { it.label == R.string.PrepaidLinkInvoice_PayoutTx })
        assertFalse(lines.any { it.label == R.string.PrepaidLinkInvoice_OrderId })
        assertFalse(lines.any { it.label == R.string.PrepaidLinkCreate_Confirm_Total })
    }

    @Test
    fun coinPaymentWithoutItsOrder_showsTheCoinAndNoZecTotal() {
        val lines = lines(of = record.copy(payCoinCode = "SOL", fundingTxId = null, networkFee = null))
        assertEquals("SOL", lines.value(R.string.PrepaidLinkInvoice_PaidWith))
        assertFalse(lines.any { it.label == R.string.PrepaidLinkCreate_Confirm_Total })
        assertFalse(lines.any { it.label == R.string.PrepaidLinkCreate_Confirm_NetworkFee })
    }

    @Test
    fun everyLineHasItsOwnKey() {
        val order = InvoiceOrder("0.0165", "SOL", "0.0011", "NEAR Intents", "intx", "outtx", "order")
        for (lines in listOf(lines(), lines(order, record.copy(payCoinCode = "SOL")))) {
            assertEquals(lines.size, lines.map { it.key }.toSet().size)
        }
    }

    @Test
    fun onlyIdsAndTheAddressAreCopyable() {
        val copyable = lines().filter { it.copyable }.map { it.label }
        assertEquals(listOf(R.string.PrepaidLinkInvoice_FundingTx, R.string.PrepaidLinkInvoice_Address), copyable)
    }
}
