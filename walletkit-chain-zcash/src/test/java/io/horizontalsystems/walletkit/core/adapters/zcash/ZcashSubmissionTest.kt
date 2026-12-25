package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.SubmitRejection
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// What the SDK's answer to one submission means for the send
class ZcashSubmissionTest {

    private val txId = FirstClassByteArray(ByteArray(32) { it.toByte() })

    private fun failure(
        grpcError: Boolean,
        code: Int = 3,
        description: String = "why",
        rejection: SubmitRejection? = null,
    ) = TransactionSubmitResult.Failure(txId, grpcError = grpcError, code = code, description = description, rejection = rejection)

    @Test
    fun aSubmittedTransactionIsTaken() {
        assertEquals(Submission.Taken, TransactionSubmitResult.Success(txId).toSubmission())
    }

    @Test
    fun aCallThatFailedGaveNoAnswer() {
        assertTrue(failure(grpcError = true).toSubmission() is Submission.Unanswered)
    }

    // The SDK submits such a transaction again every few minutes: "not sent" would invite a
    // second payment
    @Test
    fun aRefusalTheSdkDoesNotTakeAsFinalSettlesNothing() {
        val notYet = failure(grpcError = false, code = -25, description = "bad-txns-orchard-unknown-anchor")
        val nodeBehindUpgrade = failure(grpcError = false, code = -26, description = "bad-tx-consensus-branch-id-mismatch")
        val unknownText = failure(grpcError = false, code = -26, description = "something new")

        assertTrue(notYet.toSubmission() is Submission.Unanswered)
        assertTrue(nodeBehindUpgrade.toSubmission() is Submission.Unanswered)
        assertTrue(unknownText.toSubmission() is Submission.Unanswered)
    }

    @Test
    fun aRefusalTheSdkJudgedFinalIsRefused() {
        val invalid = failure(
            grpcError = false,
            code = -26,
            description = "bad-txns-sapling-bundle-invalid",
            rejection = SubmitRejection.INVALID,
        )

        val refusal = invalid.toSubmission() as Submission.Refused

        // One server's mempool says nothing of a server that gave no answer before it
        assertEquals(false, refusal.neverMinable)
    }

    @Test
    fun aTransactionTheWalletHeldBackCanNeverBeMined() {
        val expired = failure(grpcError = false, code = TransactionSubmitResult.Failure.CODE_EXPIRED)
        val wrongBranch = failure(grpcError = false, code = TransactionSubmitResult.Failure.CODE_WRONG_CONSENSUS_BRANCH)

        assertEquals(true, (expired.toSubmission() as Submission.Refused).neverMinable)
        assertEquals(true, (wrongBranch.toSubmission() as Submission.Refused).neverMinable)
    }

    // It is stored in the wallet, which submits what it stored
    @Test
    fun aTransactionThatWasNotAttemptedSettlesNothing() {
        assertTrue(TransactionSubmitResult.NotAttempted(txId).toSubmission() is Submission.Unanswered)
    }
}
