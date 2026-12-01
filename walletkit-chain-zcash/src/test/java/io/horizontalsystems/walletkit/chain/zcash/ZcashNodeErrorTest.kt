package io.horizontalsystems.walletkit.chain.zcash

import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter.ZcashSubmitException
import io.horizontalsystems.walletkit.core.chain.NodeError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ZcashNodeErrorTest {

    // The adapter wraps what the submission raised
    private fun wrapped(cause: Throwable) = RuntimeException("Unexpected error while sending Zcash: ${cause.message}", cause)

    // The transaction is built and kept by the wallet, so it may have arrived or go out later
    @Test
    fun submissionTheServerNeverAnsweredMayHaveSent() {
        val error = wrapped(ZcashSubmitException("Transaction submission failed.", grpcError = true))

        assertEquals(NodeError(preBroadcast = false), zcashNodeError(error))
    }

    @Test
    fun transactionTheServerRefusedIsNotANodeFailure() {
        val error = wrapped(ZcashSubmitException("Transaction submission failed.", grpcError = false))

        assertNull(zcashNodeError(error))
    }

    // A later transaction was refused after an earlier one was taken: part of the transfer is
    // out. The screen must not offer the send again, and has no transaction to look for
    @Test
    fun transferThatIsPartlyOutMayHaveSentAndNamesNothing() {
        val error = wrapped(ZcashSubmitException("Transaction submission failed.", grpcError = false, partlySent = true))

        assertEquals(NodeError(preBroadcast = false, transactionHash = null, partlySent = true), zcashNodeError(error))
    }

    @Test
    fun otherSendErrorsAreNotNodeFailures() {
        assertNull(zcashNodeError(wrapped(IllegalStateException("Transaction not attempted. TxId: abc"))))
        assertNull(zcashNodeError(IllegalArgumentException("Invalid proposal: bad memo")))
    }

    @Test
    fun transactionThatMayBeOutIsNamed() {
        val error = wrapped(ZcashSubmitException("Transaction submission failed.", grpcError = true, transactionHash = "abc123"))

        assertEquals("abc123", zcashNodeError(error)?.transactionHash)
    }
}
