package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.transaction.TransactionSender.SendError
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
}
