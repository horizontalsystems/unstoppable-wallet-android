package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import io.horizontalsystems.nearkit.NearKit
import io.horizontalsystems.nearkit.transaction.TransactionSender.SendError
import io.horizontalsystems.walletkit.core.ISendNearAdapter
import io.horizontalsystems.walletkit.core.NearSendEstimate
import io.horizontalsystems.walletkit.core.signing.AccountSignerError
import io.horizontalsystems.walletkit.core.signing.NearSignerAdapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.IOException
import java.math.BigDecimal

class NearSendTest {
    private val data = SendTransactionData.Near("alice.near", BigDecimal.ONE, null)
    private val estimate = NearSendEstimate(BigDecimal.ZERO, null, BigDecimal.ONE)

    /** Fails to send with [failure], or succeeds without one; [pendingAfter] are pending from then on. */
    private class FakeAdapter(private val pendingAfter: Set<String>, private val failure: Exception?) : ISendNearAdapter {
        override var pendingTransactionHashes = setOf("old")
            private set
        override val maxSendableBalance: BigDecimal = BigDecimal.TEN
        override val fee: BigDecimal = BigDecimal.ZERO

        override fun validate(address: String) = Unit

        override suspend fun estimate(address: String, amount: BigDecimal, memo: String?) = error("Not estimated here")

        override suspend fun send(amount: BigDecimal, address: String, memo: String?, estimate: NearSendEstimate): String {
            pendingTransactionHashes = pendingAfter
            failure?.let { throw it }
            return "sent"
        }
    }

    private fun send(pendingAfter: Set<String>, failure: Exception?) = runBlocking {
        FakeAdapter(pendingAfter, failure).sendOrFindPending(data, estimate)
    }

    @Test
    fun hashOfASuccessfulSendIsReturned() {
        assertEquals("sent", send(setOf("old", "new"), failure = null))
    }

    @Test
    fun failedBroadcastThatLeftANewPendingTransactionCountsAsSent() {
        for (failure in listOf(IOException(), SendError.Rejected("InvalidNonce"))) {
            assertEquals("new", send(setOf("old", "new"), failure))
        }
    }

    @Test
    fun failedBroadcastWithoutANewPendingTransactionIsThrown() {
        for (failure in listOf(IOException(), SendError.Rejected("InvalidNonce"))) {
            assertSame(failure, assertThrows(failure.javaClass) { send(setOf("old"), failure) })
        }
    }

    // Nothing was broadcast, so a pending transaction that appeared meanwhile is another one:
    // giving its hash would report a payment that was never made.
    @Test
    fun failureBeforeTheBroadcastIsThrownDespiteANewPendingTransaction() {
        val failures = listOf(
            AccountSignerError.SecretUnavailable(),
            AccountSignerError.UserCancelled(),
            NearSignerAdapter.SigningError(),
            NearKit.SignError.InvalidSignature(),
            SendError.AccessKeyNotFound(),
            CancellationException(),
        )
        for (failure in failures) {
            assertSame(failure, assertThrows(failure.javaClass) { send(setOf("old", "new"), failure) })
        }
    }
}
