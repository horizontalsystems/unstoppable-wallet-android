package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.LocalizedException
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceZcash.PostQuantumSpend
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.math.BigDecimal

class SendTransactionServiceZcashTest {

    @Test
    fun wholeBalanceIsLoweredByTheFee() {
        val message = "Error creating transaction proposal: Insufficient balance (have 6147606, need 6167606 including fee)"
        assertEquals(6127606L, SendTransactionServiceZcash.maxSendableZatoshi(message, amount = 6147606))
    }

    @Test
    fun otherErrorsGiveNothing() {
        assertNull(SendTransactionServiceZcash.maxSendableZatoshi("Must scan blocks first", amount = 100))
        assertNull(SendTransactionServiceZcash.maxSendableZatoshi(null, amount = 100))
    }

    @Test
    fun balanceBelowTheFeeGivesNothing() {
        val message = "Insufficient balance (have 5000, need 15000 including fee)"
        assertNull(SendTransactionServiceZcash.maxSendableZatoshi(message, amount = 5000))
    }

    // The wording of SDK 9.0.0, as its Rust core writes it (proposal_error/mod.rs) under the
    // typed exception the SDK wraps it in. Taken from the SDK's source, not from a device.
    @Test
    fun wholeBalanceIsLoweredByTheFeeInTheWordingOfSdk9() {
        val rust = RuntimeException("Insufficient balance (available 6147606, required 6167606)")
        val sdk = TransactionEncoderException.InsufficientFundsException(rust)

        val message = SendTransactionServiceZcash.messageChain(sdk)

        assertEquals(6127606L, SendTransactionServiceZcash.maxSendableZatoshi(message, amount = 6147606))
    }

    // Seen on a device on 2026-12-23: the lowered amount was rounded to six decimals, 0.007027,
    // which is 21 zatoshi more than the wallet could pay, and Max ended in "insufficient balance".
    @Test
    fun theLoweredAmountKeepsEveryZatoshi() {
        val message = "Insufficient balance (available 704679, required 706679)"

        val max = SendTransactionServiceZcash.maxSendableZec(message, amount = 704679)

        assertEquals(BigDecimal("0.00702679"), max)
    }

    @Test
    fun anAmountThatWouldRoundDownKeepsEveryZatoshiToo() {
        val message = "Insufficient balance (available 704640, required 706640)"

        val max = SendTransactionServiceZcash.maxSendableZec(message, amount = 704640)

        assertEquals(BigDecimal("0.00702640"), max)
    }

    @Test
    fun aMessageOfACauseIsRead() {
        val error = IllegalStateException("outer", RuntimeException("inner"))
        assertEquals("outer: inner", SendTransactionServiceZcash.messageChain(error))
    }

    @Test
    fun aProposalWithoutPostQuantumCoinsNeedsNothing() {
        assertEquals(PostQuantumSpend.None, SendTransactionServiceZcash.postQuantumSpend(0, allowed = true))
        assertEquals(PostQuantumSpend.None, SendTransactionServiceZcash.postQuantumSpend(0, allowed = false))
    }

    @Test
    fun aSendThatTakesPostQuantumCoinsIsWarned() {
        assertEquals(PostQuantumSpend.Warned, SendTransactionServiceZcash.postQuantumSpend(1, allowed = true))
    }

    @Test
    fun aSendPaidOnlyFromPostQuantumCoinsSaysTheWholeSendUsesThem() {
        assertEquals(
            R.string.Send_Zcash_PostQuantumSpend_Warning,
            SendTransactionServiceZcash.postQuantumSpendTextRes(shieldedDrawZatoshi = 0)
        )
    }

    @Test
    fun aSendThatAlsoTakesShieldedFundsSaysAPartUsesPostQuantumCoins() {
        assertEquals(
            R.string.Send_Zcash_PostQuantumSpend_PartWarning,
            SendTransactionServiceZcash.postQuantumSpendTextRes(shieldedDrawZatoshi = 1)
        )
    }

    @Test
    fun aSwapThatWouldTakePostQuantumCoinsIsRefused() {
        assertEquals(PostQuantumSpend.Refused, SendTransactionServiceZcash.postQuantumSpend(1, allowed = false))
    }

    @Test
    fun aSwapDepositDoesNotAllowPostQuantumCoinsUnlessTheSendFormSaysSo() {
        val deposit = SendTransactionData.Zcash.Regular("address", java.math.BigDecimal.ONE, "")
        assertEquals(false, deposit.postQuantumSpendAllowed)
    }

    @Test
    fun refusalsOfTheSdkGetTheWalletsTexts() {
        val cause = RuntimeException("rejected")

        val unsupported = SendTransactionServiceZcash.proposalError(
            TransactionEncoderException.ProposalUnsupportedRecipientException(cause)
        )
        assertEquals(R.string.Send_Address_Error_InvalidAddress, (unsupported as LocalizedException).errorTextRes)

        val belowMinimum = SendTransactionServiceZcash.proposalError(
            TransactionEncoderException.ProposalInvalidAmountException(cause)
        )
        assertEquals(R.string.Send_Error_MinimumAmount_Title, (belowMinimum as LocalizedException).errorTextRes)
    }

    @Test
    fun aProposalTooLargeKeepsTheSdksMessage() {
        val tooLarge = TransactionEncoderException.ProposalTooLargeException(RuntimeException("too many notes"))
        assertSame(tooLarge, SendTransactionServiceZcash.proposalError(tooLarge))

        val other = IllegalStateException("anything else")
        assertSame(other, SendTransactionServiceZcash.proposalError(other))
    }
}
