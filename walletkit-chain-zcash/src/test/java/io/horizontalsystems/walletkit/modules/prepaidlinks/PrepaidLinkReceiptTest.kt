package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkReceiptTest {

    private val zec: (BigDecimal) -> String = { "${it.toPlainString()} ZEC" }

    private fun receipt(amount: String? = "0.0009", description: String? = null, txIds: List<String> = listOf("tx1")) =
        PrepaidLinkReceipt(
            id = "r",
            amount = amount,
            description = description,
            redeemedAt = 0,
            toName = null,
            txIds = txIds,
            accountId = "a",
            accountName = "Wallet 1",
        )

    @Test
    fun receipt_showsAmountDateDestinationAndTransaction() {
        val lines = receiptLines(receipt(), date = "Dec 19", to = "This wallet", zec = zec)
        assertEquals(listOf("amount", "redeemed", "to", "tx_0"), lines.map { it.key })
        assertEquals("0.0009 ZEC", lines.first().value)
        assertEquals(listOf(false, false, false, true), lines.map { it.copyable })
    }

    @Test
    fun message_isShownWhenTheLinkHadOne() {
        val lines = receiptLines(receipt(description = "Happy birthday"), date = "d", to = "t", zec = zec)
        assertEquals("Happy birthday", lines.single { it.key == "message" }.value)
    }

    @Test
    fun unknownAmount_isLeftOut() {
        val lines = receiptLines(receipt(amount = null), date = "d", to = "t", zec = zec)
        assertEquals(false, lines.any { it.key == "amount" })
    }

    @Test
    fun everyTransaction_isListed() {
        val lines = receiptLines(receipt(txIds = listOf("a", "b")), date = "d", to = "t", zec = zec)
        val transactions = lines.filter { it.key.startsWith("tx_") }
        assertEquals(listOf("a", "b"), transactions.map { it.value })
        assertEquals(listOf("tx_0", "tx_1"), transactions.map { it.key })
    }
}
