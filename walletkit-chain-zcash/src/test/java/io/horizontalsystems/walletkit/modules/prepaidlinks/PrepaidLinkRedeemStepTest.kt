package io.horizontalsystems.walletkit.modules.prepaidlinks

import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import cash.z.ecc.android.sdk.model.Zatoshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkRedeemStepTest {

    private val balance = GiftCardRedeemer.Balance(Zatoshi(30_000), Zatoshi(30_000), Zatoshi(0))
    private val ready = GiftCardRedeemer.Status.Ready(balance, Zatoshi(10_000))

    @Test
    fun spendableFunds_offerTheRedeemableAmount() {
        val step = checkedStep(ready, false, null, null, null)
        assertEquals(RedeemStep.Ready(BigDecimal("0.00020000"), BigDecimal("0.00010000")), step)
    }

    @Test
    fun spendableFundsAPendingRedemptionSpends_areNotOffered() {
        assertEquals(RedeemStep.BeingRedeemed, checkedStep(ready, true, null, null, null))
    }

    @Test
    fun confirmingFunds_showTheirCountAndTheStatedAmount() {
        val step = checkedStep(GiftCardRedeemer.Status.Pending(balance), false, 4, 70, BigDecimal("0.0002"))
        assertEquals(RedeemStep.Pending(BigDecimal("0.0002"), 4, 70), step)
    }

    @Test
    fun anEmptyWallet_isEmpty() {
        assertEquals(RedeemStep.Empty, checkedStep(GiftCardRedeemer.Status.Empty, false, null, null, null))
    }

    @Test
    fun aRedemptionCountsAsSentOnlyWithATransaction() {
        val sent = TransactionSubmitResult.Success(FirstClassByteArray(ByteArray(32)))
        assertTrue(GiftCardRedeemer.Redemption(Zatoshi(10_000), listOf(sent), true, Zatoshi(20_000)).wasSent)
        // The SDK counts a redemption with no transactions as submitted.
        val empty = GiftCardRedeemer.Redemption(Zatoshi(0), emptyList(), true, Zatoshi(0))
        assertTrue(empty.isSubmitted)
        assertFalse(empty.wasSent)
    }
}
