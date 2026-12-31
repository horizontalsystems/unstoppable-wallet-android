package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.stellar

import io.horizontalsystems.stellarkit.ISigner
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.walletkit.chain.stellar.StellarChainPlugin
import io.horizontalsystems.walletkit.core.chain.NodeError
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.stellar.sdk.exception.BadRequestException
import org.stellar.sdk.exception.BadResponseException
import org.stellar.sdk.exception.ConnectionErrorException
import org.stellar.sdk.exception.RequestTimeoutException
import org.stellar.sdk.exception.TooManyRequestsException
import org.stellar.sdk.exception.UnexpectedException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

// Checklist TX-4: a lost or ambiguous submit response is "unknown", not "failed".
class StellarSendOutcomeTest {

    private val hash = ByteArray(32) { 0xAB.toByte() }
    private val hashHex = "ab".repeat(32)

    @Test
    fun aLostAnswer_isUnknown() {
        assertTrue(isStellarSendOutcomeUnknown(RequestTimeoutException(SocketTimeoutException("timeout"))))
        assertTrue(isStellarSendOutcomeUnknown(ConnectionErrorException(IOException("unexpected end of stream"))))
        assertTrue(isStellarSendOutcomeUnknown(BadRequestException(408, "", null, null)))
    }

    @Test
    fun aServerFailure_isUnknown() {
        assertTrue(isStellarSendOutcomeUnknown(RequestTimeoutException(504, "", null)))
        assertTrue(isStellarSendOutcomeUnknown(BadResponseException(500, "", null, null)))
    }

    @Test
    fun anAnswerThatCannotBeRead_isUnknown() {
        assertTrue(isStellarSendOutcomeUnknown(UnexpectedException("Unexpected error", IOException("closed"))))
        assertTrue(isStellarSendOutcomeUnknown(IllegalStateException("not the JSON that was expected")))
    }

    @Test
    fun aRefusal_isAFailure() {
        assertFalse(isStellarSendOutcomeUnknown(BadRequestException(400, "tx_failed", null, null)))
        assertFalse(isStellarSendOutcomeUnknown(TooManyRequestsException(1)))
        assertFalse(isStellarSendOutcomeUnknown(StellarKit.SignError.InvalidSignature))
    }

    @Test
    fun aRequestThatNeverLeft_isAFailure() {
        assertFalse(isStellarSendOutcomeUnknown(ConnectionErrorException(UnknownHostException("no network"))))
        assertFalse(isStellarSendOutcomeUnknown(ConnectionErrorException(ConnectException("refused"))))
    }

    @Test
    fun aLostAnswerBeforeARetryThatNeverLeft_isUnknown() {
        val retry = ConnectException("refused").apply { addSuppressed(IOException("unexpected end of stream")) }

        assertTrue(isStellarSendOutcomeUnknown(ConnectionErrorException(retry)))
    }

    @Test
    fun attemptsThatAllNeverLeft_areAFailure() {
        val retry = ConnectException("refused").apply { addSuppressed(ConnectException("unreachable")) }

        assertFalse(isStellarSendOutcomeUnknown(ConnectionErrorException(retry)))
    }

    @Test
    fun aLookupThatTimesOutBeforeTheSignature_isAFailure() {
        val timeout = RequestTimeoutException(SocketTimeoutException("timeout"))

        assertSame(timeout, failureOf { signAndSubmitStellar(signer) { throw timeout } })
    }

    @Test
    fun aSubmitThatTimesOutAfterTheSignature_isUnknownAndNamesTheTransaction() {
        val timeout = RequestTimeoutException(504, "", null)

        val failure = failureOf {
            signAndSubmitStellar(signer) {
                it.sign(hash)
                throw timeout
            }
        }

        assertEquals(hashHex, (failure as StellarSendUnknownException).transactionHash)
        assertSame(timeout, failure.cause)
    }

    @Test
    fun aSubmitRefusedAfterTheSignature_isAFailure() {
        val refusal = BadRequestException(400, "tx_failed", null, null)

        val failure = failureOf {
            signAndSubmitStellar(signer) {
                it.sign(hash)
                throw refusal
            }
        }

        assertSame(refusal, failure)
    }

    @Test
    fun aSignerThatFails_isAFailure() {
        val refusal = IOException("the signer is gone")
        val failing = object : ISigner {
            override val publicKey = ByteArray(32)
            override suspend fun sign(hash: ByteArray): ByteArray = throw refusal
        }

        val failure = failureOf {
            signAndSubmitStellar(failing) {
                it.sign(hash)
                "never submitted"
            }
        }

        assertSame(refusal, failure)
    }

    @Test
    fun aCancelledSend_staysCancelled() {
        val cancellation = CancellationException("the page was left")

        val failure = failureOf {
            signAndSubmitStellar(signer) {
                it.sign(hash)
                throw cancellation
            }
        }

        assertSame(cancellation, failure)
    }

    @Test
    fun onlyAnUnknownOutcome_closesTheSend() {
        val plugin = StellarChainPlugin()
        val timeout = RequestTimeoutException(504, "", null)

        assertEquals(
            NodeError(preBroadcast = false, transactionHash = hashHex),
            plugin.classifyNodeError(StellarSendUnknownException(hashHex, timeout)),
        )
        assertNull(plugin.classifyNodeError(timeout))
        assertNull(plugin.classifyNodeError(TooManyRequestsException(1)))
    }

    private val signer = object : ISigner {
        override val publicKey = ByteArray(32)
        override suspend fun sign(hash: ByteArray) = ByteArray(64)
    }

    private fun failureOf(send: suspend () -> Unit): Throwable =
        runBlocking { runCatching { send() }.exceptionOrNull() } ?: throw AssertionError("The send did not fail")
}
