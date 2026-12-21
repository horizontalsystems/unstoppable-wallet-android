package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.transaction.TransactionSender.SendError
import io.horizontalsystems.walletkit.modules.thorchainbond.BondError
import io.horizontalsystems.walletkit.modules.thorchainbond.BondRefusedException
import io.horizontalsystems.walletkit.modules.thorchainbond.RequestNotNeededException
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainSendFailures
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException

// Checklist TX-4: a lost or ambiguous submit response is "unknown", not "failed".
class ThorchainSendFailuresTest {

    @Test
    fun aBroadcastWhoseAnswerWasLost_isAnUnknownOutcome() {
        assertTrue(ThorchainSendFailures.isOutcomeUnknown(SendError.PossiblyAccepted("AB12")))
        assertTrue(ThorchainSendFailures.isOutcomeUnknown(SendError.PossiblyAccepted("AB12", IOException("timeout"))))
    }

    @Test
    fun aRefusalOrNoNetwork_isAFailure_andMayBeSentAgain() {
        assertFalse(ThorchainSendFailures.isOutcomeUnknown(UnknownHostException("no network")))
        assertFalse(ThorchainSendFailures.isOutcomeUnknown(IllegalStateException("insufficient funds")))
        assertFalse(ThorchainSendFailures.isOutcomeUnknown(ArithmeticException("not a whole number of base units")))
    }

    @Test
    fun sendingIsOn_untilAnOutcomeIsUnknown() {
        assertTrue(ThorchainSendFailures(8).sendEnabled)
    }

    // Nothing was signed, so nothing may be on its way: an expected refusal, and sending
    // stays possible once the reason is gone.
    @Test
    fun whatWasNotSignedBecauseTheNodeChanged_isAnExpectedFailure_notAnUnknownOutcome() {
        for (error in listOf(BondRefusedException(BondError.NodeActive), RequestNotNeededException())) {
            val failures = ThorchainSendFailures(8)

            val result = failures.result(error)

            assertTrue(result.expected)
            assertFalse(result.shownOnScreen)
            assertTrue(failures.sendEnabled)
        }
    }
}
