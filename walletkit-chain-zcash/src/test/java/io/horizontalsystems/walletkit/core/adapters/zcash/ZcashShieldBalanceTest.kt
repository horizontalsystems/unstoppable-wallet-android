package io.horizontalsystems.walletkit.core.adapters.zcash

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

// Mirrors iOS ZcashShieldStepTests (a: available, f: full, t: transparent, A: amount), so the
// two apps keep one rule.
class ZcashShieldBalanceTest {

    private val threshold = BigDecimal("0.0004")

    private fun balance(
        a: String,
        f: String,
        t: String,
        shielding: Boolean = false,
        held: String = "0",
        pq: String = "0",
    ) = ZcashShieldBalance(
        available = BigDecimal(a),
        full = BigDecimal(f),
        transparent = BigDecimal(t),
        threshold = threshold,
        shielding = shielding,
        heldOutput = BigDecimal(held),
        postQuantum = BigDecimal(pq),
    )

    @Test
    fun postQuantumFundsAreOfferedToEveryForm() {
        val balance = balance(a = "10", f = "10", t = "0", pq = "5")

        assertDecimal("15", balance.balance)
        assertDecimal("10", balance.shieldedBalance)
        assertDecimal("10", balance.spendable)
    }

    @Test
    fun postQuantumFundsAreNeverShieldable() {
        // nothing transparent to shield: post-quantum funds alone offer no shielding
        val balance = balance(a = "0", f = "0", t = "0", pq = "5")

        assertDecimal("0", balance.shieldable)
        assertNull(balance.step(BigDecimal("5")))
        assertDecimal("5", balance.balance)
    }

    @Test
    fun aPaymentThePostQuantumFundsCoverNeedsNoShielding() {
        // nothing shielded, 0.5 transparent, 1 post-quantum: 0.3 goes out now, with the warning
        assertNull(balance(a = "0", f = "0", t = "0.5", pq = "1").step(BigDecimal("0.3")))
        assertEquals(ZcashSpendStep.Shield, balance(a = "0", f = "0", t = "0.5").step(BigDecimal("0.3")))
    }

    @Test
    fun aPaymentAboveShieldedAndPostQuantumFundsStillOffersShield() {
        val balance = balance(a = "0", f = "0", t = "0.5", pq = "1")

        assertEquals(ZcashSpendStep.Shield, balance.step(BigDecimal("1.2")))
        // and one above everything the wallet holds offers nothing
        assertNull(balance.step(BigDecimal("1.6")))
    }

    @Test
    fun confirmingShieldedFundsAreNotWaitedForWhenPostQuantumFundsCover() {
        // 0.1 spendable, 0.5 shielded in all, 1 post-quantum
        assertNull(balance(a = "0.1", f = "0.5", t = "0", pq = "1").step(BigDecimal("0.4")))
        assertEquals(ZcashSpendStep.Confirming, balance(a = "0.1", f = "0.5", t = "0").step(BigDecimal("0.4")))
        assertEquals(
            ZcashSpendStep.Confirming,
            balance(a = "0.1", f = "0.5", t = "0", pq = "1").step(BigDecimal("1.3")),
        )
    }

    @Test
    fun anAmountThatNeedsAShieldingAndPostQuantumFundsOffersShield() {
        // 0.2 shielded, 0.5 transparent, 1 post-quantum: 1.5 needs all three
        assertEquals(
            ZcashSpendStep.Shield,
            balance(a = "0.2", f = "0.2", t = "0.5", pq = "1").step(BigDecimal("1.5")),
        )
    }

    @Test
    fun aRunningShieldingIsWaitedOutForAnAmountAbovePostQuantumFunds() {
        val balance = balance(a = "0", f = "0", t = "0.5", shielding = true, pq = "1")

        assertNull(balance.step(BigDecimal("1")))
        assertEquals(ZcashSpendStep.Shielding, balance.step(BigDecimal("1.2")))
    }

    @Test
    fun aHeldShieldingOutputIsNotWaitedForWhenPostQuantumFundsCover() {
        // 5 of the 7 available are a shielding's output short of the anchor: 2 spendable
        val balance = balance(a = "7", f = "7", t = "0", held = "5", pq = "3")

        assertNull(balance.step(BigDecimal("5")))
        assertEquals(ZcashSpendStep.Confirming, balance.step(BigDecimal("6")))
    }

    private fun assertDecimal(expected: String, actual: BigDecimal) =
        assertEquals(0, BigDecimal(expected).compareTo(actual))

    @Test
    fun amountWithinSpendableNeedsNoStep() {
        assertNull(balance("2", "2", "5").step(BigDecimal("2")))
    }

    @Test
    fun amountJustAboveSpendableOffersShield() {
        assertEquals(ZcashSpendStep.Shield, balance("2", "2", "5").step(BigDecimal("2.00000001")))
    }

    @Test
    fun amountEqualToBalanceOffersShield() {
        assertEquals(ZcashSpendStep.Shield, balance("2", "2", "5").step(BigDecimal("7")))
    }

    @Test
    fun amountJustAboveBalanceIsInsufficient() {
        assertNull(balance("2", "2", "5").step(BigDecimal("7.00000001")))
    }

    @Test
    fun transparentAtThresholdOffersNothing() {
        val b = balance("2", "2", "0.0004")
        assertDecimal("2", b.balance)
        assertNull(b.step(BigDecimal("2.0001")))
    }

    @Test
    fun transparentJustAboveThresholdOffersShield() {
        val b = balance("2", "2", "0.00040001")
        assertDecimal("2.00040001", b.balance)
        assertEquals(ZcashSpendStep.Shield, b.step(BigDecimal("2.0001")))
    }

    @Test
    fun onlyTransparentOffersShield() {
        val b = balance("0", "0", "5")
        assertDecimal("5", b.balance)
        assertEquals(ZcashSpendStep.Shield, b.step(BigDecimal("3")))
    }

    @Test
    fun unconfirmedPrivateFundsWaitForConfirmation() {
        assertEquals(ZcashSpendStep.Confirming, balance("2", "4", "0").step(BigDecimal("3")))
    }

    @Test
    fun amountEqualToBalanceWaitsForConfirmation() {
        assertEquals(ZcashSpendStep.Confirming, balance("2", "4", "0").step(BigDecimal("4")))
    }

    @Test
    fun changeAfterSendWaitsForConfirmation() {
        assertEquals(ZcashSpendStep.Confirming, balance("0", "3.9998", "0").step(BigDecimal("1")))
    }

    @Test
    fun amountCoveredByConfirmingFundsWaitsEvenWithTransparent() {
        assertEquals(ZcashSpendStep.Confirming, balance("0", "3.4", "2").step(BigDecimal("1")))
    }

    @Test
    fun shieldOfferedWhenConfirmingFundsFallShort() {
        assertEquals(ZcashSpendStep.Shield, balance("0", "3.4", "2").step(BigDecimal("3.5")))
    }

    @Test
    fun sentShieldingBeforeRecordIsShielding() {
        // Broadcast, but the transparent funds are still in the summary.
        assertEquals(ZcashSpendStep.Shielding, balance("2", "2", "5", shielding = true).step(BigDecimal("3")))
    }

    @Test
    fun shieldingTakesPrecedenceOverNewTransparent() {
        assertEquals(ZcashSpendStep.Shielding, balance("2", "7", "1", shielding = true).step(BigDecimal("8")))
    }

    @Test
    fun shieldingWithinSpendableNeedsNoStep() {
        assertNull(balance("2", "7", "0", shielding = true).step(BigDecimal("2")))
    }

    @Test
    fun shieldingAboveBalanceIsInsufficient() {
        assertNull(balance("2", "7", "0", shielding = true).step(BigDecimal("7.00000001")))
    }

    @Test
    fun heldBackIsZeroWithoutHeldOutput() {
        assertDecimal("0", balance("7", "7", "0").heldBack)
    }

    @Test
    fun heldBackIsZeroWhileOutputPending() {
        val b = balance("2", "7", "0", held = "5")
        assertDecimal("0", b.heldBack)
        assertDecimal("2", b.spendable)
    }

    @Test
    fun heldBackLimitsSpendableOnceSummaryCountsOutput() {
        val b = balance("7", "7", "0", shielding = true, held = "5")
        assertDecimal("2", b.spendable)
        assertEquals(ZcashSpendStep.Shielding, b.step(BigDecimal("3")))
    }

    @Test
    fun outputIsHeldUntilTheShieldingIsAnchored() {
        assertFalse(ZcashShieldBalance.isHeld(minedHeight = null, lastBlockHeight = 100))
        assertTrue(ZcashShieldBalance.isHeld(minedHeight = 100, lastBlockHeight = 100))
        assertTrue(ZcashShieldBalance.isHeld(minedHeight = 100, lastBlockHeight = 101))
        assertFalse(ZcashShieldBalance.isHeld(minedHeight = 100, lastBlockHeight = 102))
    }

    @Test
    fun heldOutputKeepsShieldingUntilAnchored() {
        // Past the threshold the shielding is no longer in flight, but its output is still held.
        val b = balance("7", "7", "0", shielding = false, held = "5")
        assertEquals(ZcashSpendStep.Confirming, b.step(BigDecimal("3")))
    }

    @Test
    fun heldBackNeverExceedsAvailable() {
        val b = balance("1", "1", "0", held = "5")
        assertDecimal("1", b.heldBack)
        assertDecimal("0", b.spendable)
    }

    @Test
    fun balanceStaysStableWithHeldBack() {
        assertDecimal("7", balance("7", "7", "0", held = "5").balance)
    }

    @Test
    fun staleAvailableAboveFullKeepsBalanceAtSpendable() {
        assertTrue(balance("3", "2", "0").balance >= BigDecimal("3"))
    }

    @Test
    fun unknownHeightIsNotInFlight() {
        assertFalse(ZcashShieldBalance.isShieldingInFlight(minedHeight = null, lastBlockHeight = 0))
    }

    @Test
    fun unminedIsInFlight() {
        assertTrue(ZcashShieldBalance.isShieldingInFlight(minedHeight = null, lastBlockHeight = 100))
    }

    @Test
    fun minedAboveLastBlockIsInFlight() {
        assertTrue(ZcashShieldBalance.isShieldingInFlight(minedHeight = 105, lastBlockHeight = 100))
    }

    @Test
    fun ninthConfirmationIsStillInFlight() {
        assertTrue(ZcashShieldBalance.isShieldingInFlight(minedHeight = 100, lastBlockHeight = 108))
    }

    @Test
    fun tenthConfirmationEndsShielding() {
        assertFalse(ZcashShieldBalance.isShieldingInFlight(minedHeight = 100, lastBlockHeight = 109))
    }

    @Test
    fun latestOwnTransactionPrefersUnmined() {
        val mined = own("a", minedHeight = 90)
        val unmined = own("b", minedHeight = null, expiryHeight = 140)
        assertEquals(unmined, ZcashOwnTransaction.latest(listOf(mined, unmined), lastBlockHeight = 100))
    }

    @Test
    fun latestOwnTransactionSkipsExpired() {
        val mined = own("a", minedHeight = 90)
        val expired = own("b", minedHeight = null, expiryHeight = 100)
        assertEquals(mined, ZcashOwnTransaction.latest(listOf(mined, expired), lastBlockHeight = 100))
    }

    @Test
    fun latestOwnTransactionBreaksUnminedTieByExpiry() {
        val older = own("a", minedHeight = null, expiryHeight = 130, timestamp = 2)
        val newer = own("b", minedHeight = null, expiryHeight = 140, timestamp = 1)
        assertEquals(newer, ZcashOwnTransaction.latest(listOf(older, newer), lastBlockHeight = 100))
    }

    @Test
    fun latestOwnTransactionSkipsReportedExpired() {
        val mined = own("a", minedHeight = 90)
        val expired = own("b", minedHeight = null, expiryHeight = 140).copy(expired = true)
        assertEquals(mined, ZcashOwnTransaction.latest(listOf(mined, expired), lastBlockHeight = 100))
    }

    private fun own(
        txId: String,
        minedHeight: Long?,
        expiryHeight: Long? = null,
        timestamp: Long = 0,
    ) = ZcashOwnTransaction(
        txId = txId,
        isShielding = true,
        minedHeight = minedHeight,
        expiryHeight = expiryHeight,
        timestamp = timestamp,
        received = BigDecimal.ONE,
    )
}
