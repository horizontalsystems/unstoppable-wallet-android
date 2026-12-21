package io.horizontalsystems.walletkit.modules.prepaidlinks

import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.model.Zatoshi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaidLinkChainCheckTest {

    private val record = PrepaidLinkRecord(
        id = "id",
        link = "link",
        address = "address",
        amount = "0.0002",
        description = null,
        createdAt = 0,
        state = PrepaidLinkState.Funded,
    )
    private val balance = GiftCardRedeemer.Balance(Zatoshi(30_000), Zatoshi(30_000), Zatoshi(0))
    private val nullifier = ByteArray(32) { 1 }

    private fun scan(
        status: GiftCardRedeemer.Status,
        nullifiers: List<ByteArray> = emptyList(),
        confirmations: Int? = null,
        spentOnChain: Boolean = false,
    ) = PrepaidLinkChainCheck.Scan(status, confirmations, nullifiers, spentOnChain = spentOnChain)

    @Test
    fun confirmingFunds_keepTheirCount() {
        val after = applyScan(record, scan(GiftCardRedeemer.Status.Pending(balance), listOf(nullifier), confirmations = 4))
        assertEquals(PrepaidLinkChainStatus.Confirming, after.chainStatus)
        assertEquals(4, after.chainConfirmations)
        assertTrue(after.fundsSeen)
    }

    @Test
    fun spendableFunds_areReady() {
        val after = applyScan(record, scan(GiftCardRedeemer.Status.Ready(balance, Zatoshi(10_000)), listOf(nullifier)))
        assertEquals(PrepaidLinkChainStatus.Ready, after.chainStatus)
        assertNull(after.chainConfirmations)
    }

    @Test
    fun aMinedSpend_isRedeemedEvenOnTheFirstCheck() {
        val after = applyScan(record, scan(GiftCardRedeemer.Status.Empty, listOf(nullifier), spentOnChain = true))
        assertEquals(PrepaidLinkChainStatus.Redeemed, after.chainStatus)
    }

    @Test
    fun anEmptyWalletThatHeldFunds_withoutAMinedSpend_keepsItsStatus() {
        val ready = record.copy(fundsSeen = true, chainStatus = PrepaidLinkChainStatus.Ready)
        assertEquals(PrepaidLinkChainStatus.Ready, applyScan(ready, scan(GiftCardRedeemer.Status.Empty)).chainStatus)
        assertTrue(keepsChecking(applyScan(ready, scan(GiftCardRedeemer.Status.Empty))))
    }

    @Test
    fun anEmptyWalletWithNotesButNoMinedSpend_isNotRedeemed() {
        val after = applyScan(record, scan(GiftCardRedeemer.Status.Empty, listOf(nullifier)))
        assertEquals(PrepaidLinkChainStatus.Confirming, after.chainStatus)
    }

    @Test
    fun anEmptyWalletThatNeverHeldFunds_hasNoFunds() {
        assertEquals(PrepaidLinkChainStatus.NoFunds, applyScan(record, scan(GiftCardRedeemer.Status.Empty)).chainStatus)
    }

    @Test
    fun fundsOnChain_settleALinkWhosePaymentWasUnclearOrReportedNotSent() {
        listOf(PrepaidLinkState.Sending, PrepaidLinkState.NotSent).forEach { state ->
            val after = applyScan(record.copy(state = state), scan(GiftCardRedeemer.Status.Pending(balance), listOf(nullifier)))
            assertEquals(PrepaidLinkState.Funded, after.state)
        }
    }

    @Test
    fun aSpottedRedemption_staysUntilTheWatchOrABlockSettlesIt() {
        val redeeming = record.copy(chainStatus = PrepaidLinkChainStatus.Redeeming)
        val after = applyScan(redeeming, scan(GiftCardRedeemer.Status.Ready(balance, Zatoshi(10_000))))
        assertEquals(PrepaidLinkChainStatus.Redeeming, after.chainStatus)
    }

    @Test
    fun afterWatch_movesOnlyBetweenReadyAndRedeeming() {
        assertEquals(PrepaidLinkChainStatus.Redeeming, afterWatch(PrepaidLinkChainStatus.Ready, true))
        assertEquals(PrepaidLinkChainStatus.Ready, afterWatch(PrepaidLinkChainStatus.Redeeming, false))
        assertEquals(PrepaidLinkChainStatus.Redeemed, afterWatch(PrepaidLinkChainStatus.Redeemed, false))
        assertEquals(PrepaidLinkChainStatus.Confirming, afterWatch(PrepaidLinkChainStatus.Confirming, true))
    }

    @Test
    fun keepsChecking_skipsSettledLinksAndOnesThatCanNoLongerBePaid() {
        val young = record.copy(createdAt = NOW - HOUR)
        val old = record.copy(createdAt = NOW - 3 * HOUR)
        assertTrue(keepsChecking(young, NOW))
        assertTrue(keepsChecking(young.copy(chainStatus = PrepaidLinkChainStatus.NoFunds), NOW))
        assertTrue(keepsChecking(old.copy(chainStatus = PrepaidLinkChainStatus.Confirming), NOW))
        assertFalse(keepsChecking(old.copy(chainStatus = PrepaidLinkChainStatus.NoFunds), NOW))
        assertFalse(keepsChecking(young.copy(chainStatus = PrepaidLinkChainStatus.Redeemed), NOW))
        assertFalse(keepsChecking(young.copy(state = PrepaidLinkState.NotSent), NOW))
    }

    @Test
    fun paymentMissing_onlyOnceTheWindowHasPassedWithoutFunds() {
        assertFalse(paymentMissing(record.copy(createdAt = NOW - HOUR), NOW))
        assertTrue(paymentMissing(record.copy(createdAt = NOW - 3 * HOUR), NOW))
        assertFalse(paymentMissing(record.copy(createdAt = NOW - 3 * HOUR, fundsSeen = true), NOW))
        assertFalse(paymentMissing(record.copy(createdAt = NOW - 3 * HOUR, state = PrepaidLinkState.NotSent), NOW))
        // A CrossPay link follows its order's status instead.
        for (state in listOf(PrepaidLinkState.Created, PrepaidLinkState.Paying, PrepaidLinkState.PaymentFailed)) {
            assertFalse(paymentMissing(record.copy(createdAt = NOW - 3 * HOUR, state = state), NOW))
        }
    }

    @Test
    fun theWindowRunsFromWhenThePaymentLeft() {
        // A CrossPay link saved hours before its order completed is still waiting for the payout.
        val late = record.copy(createdAt = NOW - 5 * HOUR, paidAt = NOW - HOUR, payCoinCode = "SOL")
        assertFalse(paymentMissing(late, NOW))
        assertTrue(keepsChecking(late.copy(chainStatus = PrepaidLinkChainStatus.NoFunds), NOW))
        assertTrue(paymentMissing(late.copy(paidAt = NOW - 3 * HOUR), NOW))
    }

    @Test
    fun aLinkWithNoOrderIsNotRescanned() {
        assertFalse(keepsChecking(record.copy(createdAt = NOW - HOUR, state = PrepaidLinkState.Created), NOW))
    }

    @Test
    fun aWatchThatCannotRun_clearsAnUnconfirmedRedemption() {
        assertEquals(PrepaidLinkChainStatus.Ready, afterWatch(PrepaidLinkChainStatus.Redeeming, null))
        assertEquals(PrepaidLinkChainStatus.Ready, afterWatch(PrepaidLinkChainStatus.Ready, null))
    }

    private companion object {
        const val HOUR = 60 * 60 * 1000L
        const val NOW = 100 * HOUR
    }
}
