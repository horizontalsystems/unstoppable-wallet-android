package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter.ZcashSubmitException
import org.junit.Assert.assertEquals
import org.junit.Test

class PrepaidLinkFundingTest {

    // The adapter wraps every send failure but an invalid proposal in a RuntimeException.
    private fun wrapped(error: Throwable) = RuntimeException("Unexpected error while sending Zcash", error)

    @Test
    fun aTransactionId_isSent() {
        assertEquals(FundingOutcome.Sent("tx"), fundingOutcomeOf("tx", null))
    }

    @Test
    fun aWrappedRefusal_isNotSent() {
        assertEquals(FundingOutcome.NotSent, fundingOutcomeOf(null, wrapped(ZcashSubmitException("refused", grpcError = false))))
    }

    @Test
    fun aWrappedServerFailure_isUnknownWithItsHash() {
        val error = wrapped(ZcashSubmitException("timeout", grpcError = true, transactionHash = "abc"))
        assertEquals(FundingOutcome.Unknown("abc"), fundingOutcomeOf(null, error))
    }

    @Test
    fun aWrappedPartlySentRefusal_isUnknown() {
        val error = wrapped(ZcashSubmitException("refused", grpcError = false, partlySent = true))
        assertEquals(FundingOutcome.Unknown(null), fundingOutcomeOf(null, error))
    }

    @Test
    fun anInvalidProposal_isNotSent() {
        assertEquals(FundingOutcome.NotSent, fundingOutcomeOf(null, IllegalArgumentException("Invalid proposal")))
    }

    @Test
    fun anyOtherFailure_isUnknown() {
        assertEquals(FundingOutcome.Unknown(null), fundingOutcomeOf(null, wrapped(IllegalStateException("lost"))))
    }
}
