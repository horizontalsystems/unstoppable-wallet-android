package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincore.models.CashToken
import io.horizontalsystems.bitcoincore.models.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CashTokenTransferTest {

    private val category = CATEGORY
    private val otherCategory = "bb".repeat(32)
    private val nft = CashToken.Nft(CashToken.Capability.None, "01")

    @Test
    fun incoming() {
        val transaction = transaction(
            inputs = listOf(input(mine = false, tokens = 500)),
            outputs = listOf(output("mine", mine = true, tokens = 120), output("sender", tokens = 380)),
        )

        assertEquals(CashTokenTransfer(TransactionType.Incoming, 120, null), transaction.cashTokenTransfer(category))
    }

    @Test
    fun outgoing_isWhatLeftTheWallet() {
        val transaction = transaction(
            inputs = listOf(input(tokens = 500), input()),
            outputs = listOf(output("recipient", tokens = 120), output("change", mine = true, change = true, tokens = 380)),
        )

        assertEquals(CashTokenTransfer(TransactionType.Outgoing, 120, "recipient"), transaction.cashTokenTransfer(category))
    }

    @Test
    fun sentToSelf_hasTheAmountWithoutTheChange() {
        val transaction = transaction(
            inputs = listOf(input(tokens = 500)),
            outputs = listOf(
                output("change", mine = true, change = true, tokens = 380),
                output("own", mine = true, tokens = 120),
            ),
        )

        assertEquals(CashTokenTransfer(TransactionType.SentToSelf, 120, "own"), transaction.cashTokenTransfer(category))
    }

    @Test
    fun burn_hasNoRecipient() {
        val transaction = transaction(
            inputs = listOf(input(tokens = 500)),
            outputs = listOf(output("own", mine = true)),
        )

        assertEquals(CashTokenTransfer(TransactionType.Outgoing, 500, null), transaction.cashTokenTransfer(category))
    }

    @Test
    fun otherTokens_areLeftOut() {
        val transaction = transaction(
            inputs = listOf(input(mine = false, tokens = 7)),
            outputs = listOf(
                output("other", mine = true, tokens = 7, category = otherCategory),
                output("nft", mine = true, tokens = 7, nft = nft),
                output("sender", tokens = 7),
            ),
        )

        assertNull(transaction.cashTokenTransfer(category))
        assertEquals(listOf(otherCategory), transaction.cashTokenCategories)
    }

    @Test
    fun trade_hasTheTokensOfBothSides() {
        val transaction = transaction(
            inputs = listOf(input(tokens = 5), input(mine = false, tokens = 9, category = otherCategory)),
            outputs = listOf(
                output("trader", tokens = 5),
                output("own", mine = true, tokens = 9, category = otherCategory),
            ),
        )

        assertEquals(listOf(otherCategory, category), transaction.cashTokenCategories)
        assertEquals(TransactionType.Outgoing, transaction.cashTokenTransfer(category)?.type)
        assertEquals(TransactionType.Incoming, transaction.cashTokenTransfer(otherCategory)?.type)
    }

    @Test
    fun tokensThatOnlyComeBackAsChange_areNoTransfer() {
        val transaction = transaction(
            inputs = listOf(input(tokens = 500)),
            outputs = listOf(output("shop"), output("change", mine = true, change = true, tokens = 500)),
        )

        assertNull(transaction.cashTokenTransfer(category))
        assertEquals(listOf<String>(), transaction.cashTokenCategories)
    }

    @Test
    fun tokensOfOthersInTheSameTransaction_areNoTransferToMyself() {
        val transaction = transaction(
            inputs = listOf(input(tokens = 500), input(mine = false, tokens = 120)),
            outputs = listOf(output("other", tokens = 120), output("change", mine = true, change = true, tokens = 500)),
        )

        assertNull(transaction.cashTokenTransfer(category))
    }

    @Test
    fun movesCoins_ignoresTheSatoshisBesideTheTokens() {
        val one = listOf(output("own", mine = true, tokens = 1))
        val two = one + output("own 2", mine = true, tokens = 1)

        assertFalse(transaction(outputs = one, amount = 999).movesCoins)
        assertFalse(transaction(outputs = one, amount = 1000).movesCoins)
        assertTrue(transaction(outputs = one, amount = 1001).movesCoins)
        assertFalse(transaction(outputs = two, amount = 2000).movesCoins)
        assertTrue(transaction(outputs = two, amount = 2001).movesCoins)
    }

    @Test
    fun movesCoins_looksAtTheOutputsThatAreInTheAmount() {
        val outputs = listOf(
            output("other", tokens = 1),
            output("other 2", tokens = 1),
            output("own", mine = true, tokens = 1),
            output("change", mine = true, change = true, tokens = 1),
            output("change 2", mine = true, change = true, tokens = 1),
        )

        assertFalse(transaction(outputs = outputs, amount = 3000, type = TransactionType.Incoming).movesCoins)
        assertTrue(transaction(outputs = outputs, amount = 3001, type = TransactionType.Incoming).movesCoins)
        assertFalse(transaction(outputs = outputs, amount = 2000, type = TransactionType.Outgoing).movesCoins)
        assertTrue(transaction(outputs = outputs, amount = 2001, type = TransactionType.Outgoing).movesCoins)
        assertFalse(transaction(outputs = outputs, amount = 1000, type = TransactionType.SentToSelf).movesCoins)
        assertTrue(transaction(outputs = outputs, amount = 1001, type = TransactionType.SentToSelf).movesCoins)
    }
}
