package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.signer.ISigner
import io.horizontalsystems.walletkit.chain.ton.TonChainPlugin
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.tonapi.infrastructure.ClientException
import io.tonapi.infrastructure.ServerException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

// Checklist TX-4: a lost or ambiguous submit response is "unknown", not "failed".
class TonSendOutcomeTest {

    @Test
    fun aLostAnswer_isUnknown() {
        assertTrue(isTonSendOutcomeUnknown(SocketTimeoutException("timeout")))
        assertTrue(isTonSendOutcomeUnknown(IOException("unexpected end of stream")))
        assertTrue(isTonSendOutcomeUnknown(ClientException("Client error : 408", 408)))
    }

    @Test
    fun aServerFailure_isUnknown() {
        assertTrue(isTonSendOutcomeUnknown(ServerException("Server error : 500", 500)))
        assertTrue(isTonSendOutcomeUnknown(ServerException("Server error : 504", 504)))
    }

    // The kit reads the body of a successful answer, and throws these when it is not the JSON it expects
    @Test
    fun anAcceptedBroadcastWithAnUnreadableAnswer_isUnknown() {
        assertTrue(isTonSendOutcomeUnknown(UnsupportedOperationException("only supports JSON body")))
        assertTrue(isTonSendOutcomeUnknown(RuntimeException("Expected a Unit but was a String")))
    }

    @Test
    fun aRefusal_isAFailure() {
        assertFalse(isTonSendOutcomeUnknown(ClientException("Client error : 400", 400)))
        assertFalse(isTonSendOutcomeUnknown(ClientException("Client error : 429", 429)))
    }

    @Test
    fun aRequestThatNeverLeft_isAFailure() {
        assertFalse(isTonSendOutcomeUnknown(UnknownHostException("no network")))
        assertFalse(isTonSendOutcomeUnknown(ConnectException("refused")))
        assertFalse(isTonSendOutcomeUnknown(TonKit.WalletError.WatchOnly))
        assertFalse(isTonSendOutcomeUnknown(TonKit.SignError.SignerMismatch))
    }

    @Test
    fun aLostAnswerBeforeARetryThatNeverLeft_isUnknown() {
        val retry = ConnectException("refused").apply { addSuppressed(IOException("unexpected end of stream")) }

        assertTrue(isTonSendOutcomeUnknown(retry))
    }

    @Test
    fun attemptsThatAllNeverLeft_areAFailure() {
        val retry = ConnectException("refused").apply { addSuppressed(ConnectException("unreachable")) }

        assertFalse(isTonSendOutcomeUnknown(retry))
    }

    @Test
    fun aLookupThatTimesOutBeforeTheSignature_isAFailure() {
        val timeout = SocketTimeoutException("timeout")

        assertSame(timeout, failureOf { signAndBroadcastTon(signer) { throw timeout } })
    }

    @Test
    fun aBroadcastThatTimesOutAfterTheSignature_isUnknown() {
        val timeout = SocketTimeoutException("timeout")

        val failure = failureOf {
            signAndBroadcastTon(signer) {
                it.sign(ByteArray(32))
                throw timeout
            }
        }

        assertTrue(failure is TonSendUnknownException)
        assertSame(timeout, failure.cause)
    }

    @Test
    fun aBroadcastRefusedAfterTheSignature_isAFailure() {
        val refusal = ClientException("Client error : 429", 429)

        val failure = failureOf {
            signAndBroadcastTon(signer) {
                it.sign(ByteArray(32))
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
            override suspend fun sign(message: ByteArray): ByteArray = throw refusal
        }

        assertSame(refusal, failureOf { signAndBroadcastTon(failing) { it.sign(ByteArray(32)) } })
    }

    @Test
    fun aReadyMessage_isOnlyBroadcast() {
        val timeout = SocketTimeoutException("timeout")
        val refusal = ClientException("Client error : 429", 429)

        assertTrue(failureOf { broadcastTon { throw timeout } } is TonSendUnknownException)
        assertSame(refusal, failureOf { broadcastTon { throw refusal } })
    }

    @Test
    fun aCancelledSend_staysCancelled() {
        val cancellation = CancellationException("the page was left")

        assertSame(cancellation, failureOf { broadcastTon { throw cancellation } })
    }

    @Test
    fun onlyAnUnknownOutcome_closesTheSend() {
        val plugin = TonChainPlugin()

        assertEquals(
            NodeError(preBroadcast = false),
            plugin.classifyNodeError(TonSendUnknownException(SocketTimeoutException("timeout"))),
        )
        assertNull(plugin.classifyNodeError(SocketTimeoutException("timeout")))
        assertNull(plugin.classifyNodeError(ClientException("Client error : 429", 429)))
    }

    private val signer = object : ISigner {
        override val publicKey = ByteArray(32)
        override suspend fun sign(message: ByteArray) = ByteArray(64)
    }

    private fun failureOf(send: suspend () -> Unit): Throwable =
        runBlocking { runCatching { send() }.exceptionOrNull() } ?: throw AssertionError("The send did not fail")
}
