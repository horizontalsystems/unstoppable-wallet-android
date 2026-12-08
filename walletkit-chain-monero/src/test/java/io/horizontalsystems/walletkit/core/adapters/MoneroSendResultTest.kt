package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.monerokit.SendResult
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.LocalizedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class MoneroSendResultTest {

    // The amount fits the balance by the fee estimate, and the transfer the wallet builds
    // does not: the user is told the balance is short, not the wallet's sums
    @Test
    fun insufficientFundsIsToldInTheAppsWords() {
        val result = SendResult.NotSent(
            SendResult.Reason.InsufficientFunds,
            "Create Transaction failed: not enough money to transfer, available only 2.151080880000, " +
                "transaction amount 2.151182320000 = 2.150900000000 + 0.000282320000 (fee)",
        )

        val error = assertThrows(LocalizedException::class.java) { result.transactionHash() }

        assertEquals(R.string.Swap_ErrorInsufficientBalance, error.errorTextRes)
    }

    @Test
    fun otherFailuresKeepTheirReason() {
        val result = SendResult.NotSent(SendResult.Reason.Failed, "daemon refused")

        val error = assertThrows(MoneroNotSentException::class.java) { result.transactionHash() }

        assertEquals(SendResult.Reason.Failed, error.reason)
    }
}
