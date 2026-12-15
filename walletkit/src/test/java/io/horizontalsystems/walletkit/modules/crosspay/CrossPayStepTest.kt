package io.horizontalsystems.walletkit.modules.crosspay

import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class CrossPayStepTest {

    private val amount = BigDecimal("0.5")
    private val quoted = CrossPayQuoteState.Success(sellAmount = BigDecimal("100"))

    private fun step(
        tokenOutSelected: Boolean = true,
        amountOut: BigDecimal? = amount,
        tokenSelected: Boolean = true,
        quote: CrossPayQuoteState? = quoted,
        hasPayWallet: Boolean = true,
        availableBalance: BigDecimal? = BigDecimal("150"),
        spendStep: (BigDecimal) -> ISwapProviderAction? = { null },
        hasAddress: Boolean = true,
    ) = crossPayStep(tokenOutSelected, amountOut, tokenSelected, quote, hasPayWallet, availableBalance, spendStep, hasAddress)

    @Test
    fun recipientTokenIsAskedForFirst() {
        assertEquals(CrossPayStep.SelectTokenOut, step(tokenOutSelected = false, amountOut = null, tokenSelected = false, quote = null, hasAddress = false))
        assertEquals(CrossPayStep.SelectTokenOut, step(tokenOutSelected = false))
    }

    @Test
    fun amountIsAskedForOnceThereIsARecipientToken() {
        assertEquals(CrossPayStep.EnterAmount, step(amountOut = null, tokenSelected = false, quote = null))
        assertEquals(CrossPayStep.EnterAmount, step(amountOut = BigDecimal.ZERO, quote = null))
    }

    @Test
    fun addressIsAskedForOnceThereIsAnAmount() {
        assertEquals(CrossPayStep.EnterAddress, step(tokenSelected = false, quote = null, hasAddress = false))
        assertEquals(CrossPayStep.EnterAddress, step(hasAddress = false))
        assertEquals(CrossPayStep.EnterAddress, step(hasAddress = false, availableBalance = BigDecimal.ONE))
    }

    @Test
    fun payingTokenIsAskedForOnceThereIsAnAddress() {
        assertEquals(CrossPayStep.SelectToken, step(tokenSelected = false, quote = null))
    }

    @Test
    fun waitsForTheQuote() {
        assertEquals(CrossPayStep.Quoting, step(quote = CrossPayQuoteState.Loading))
        assertEquals(CrossPayStep.Quoting, step(quote = null))
    }

    @Test
    fun proceedsWhenTheBalanceCoversTheQuote() {
        assertEquals(CrossPayStep.Proceed, step())
        assertEquals(CrossPayStep.Proceed, step(availableBalance = BigDecimal("100")))
    }

    @Test
    fun balanceBelowTheQuoteIsInsufficient() {
        assertEquals(CrossPayStep.InsufficientBalance, step(availableBalance = BigDecimal("99.99")))
    }

    @Test
    fun tokenWithoutAWalletIsInsufficient() {
        assertEquals(CrossPayStep.InsufficientBalance, step(hasPayWallet = false, availableBalance = null))
    }

    @Test
    fun quoteErrorIsReported() {
        val error = CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.NoRoute)

        assertEquals(CrossPayStep.QuoteError(error), step(quote = error))
    }

    @Test
    fun unsupportedPairIsReportedBeforeAnAmountIsAskedFor() {
        val error = CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.NotSupported)

        assertEquals(CrossPayStep.QuoteError(error), step(amountOut = null, quote = error))
    }

    @Test
    fun otherQuoteErrorsWaitForAnAmount() {
        val error = CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.NoRoute)

        assertEquals(CrossPayStep.EnterAmount, step(amountOut = null, quote = error))
    }

    @Test
    fun spendStepIsAskedWithTheQuotedDeposit() {
        var asked: BigDecimal? = null

        val result = step(spendStep = { asked = it; null })

        assertEquals(CrossPayStep.Proceed, result)
        assertTrue(asked?.compareTo(BigDecimal("100")) == 0)
    }
}
