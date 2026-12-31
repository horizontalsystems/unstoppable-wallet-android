package io.horizontalsystems.walletkit.modules.opencryptopay

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.modules.multiswap.DepositMaybeSentException
import io.horizontalsystems.walletkit.modules.send.SendDeliveryGuard
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.concurrent.thread

class OcpSignedPaymentSubmissionTest {

    private var submissions = 0
    private val waits = mutableListOf<Long>()

    private fun http(code: Int) = HttpException(Response.error<Unit>(code, "reason".toResponseBody()))

    // Every attempt ends as the next of [outcomes] says; null is an accepted submission
    private suspend fun submit(vararg outcomes: Throwable?) =
        submitWithRetry("the-payment", wait = { waits.add(it) }) {
            outcomes[submissions++]?.let { throw it }
        }

    private suspend fun failureOf(vararg outcomes: Throwable?): Throwable {
        try {
            submit(*outcomes)
        } catch (expected: Exception) {
            return expected
        }
        throw AssertionError("The submission was accepted")
    }

    @Test
    fun acceptedSubmissionIsNotRepeated() = runBlocking {
        submit(null)

        assertEquals(1, submissions)
        assertEquals(emptyList<Long>(), waits)
    }

    // The same bytes again: the merchant has them now, whatever became of the first attempt
    @Test
    fun submissionAcceptedAfterALostAnswerSucceeds() = runBlocking {
        submit(SocketTimeoutException(), null)

        assertEquals(2, submissions)
        assertEquals(1, waits.size)
    }

    @Test
    fun lostAnswerMeansThatTheMerchantMayHaveThePayment() = runBlocking {
        val failure = failureOf(SocketTimeoutException(), SocketTimeoutException(), SocketTimeoutException())

        assertEquals("the-payment", (failure as OcpSubmissionUnknownException).transactionHash)
        assertEquals(NodeError(preBroadcast = false, transactionHash = "the-payment"), ocpSubmissionError(failure))
        assertEquals(3, submissions)
    }

    @Test
    fun failureOfTheMerchantsServerMeansThatItMayHaveThePayment() = runBlocking {
        assertTrue(failureOf(http(502), http(502), http(502)) is OcpSubmissionUnknownException)
    }

    // The merchant refuses the repeated transaction because the first attempt delivered it
    @Test
    fun refusalAfterALostAnswerDoesNotSettleIt() = runBlocking {
        assertTrue(failureOf(SocketTimeoutException(), http(400), http(400)) is OcpSubmissionUnknownException)
    }

    @Test
    fun noNetworkAfterALostAnswerDoesNotSettleIt() = runBlocking {
        val noNetwork = UnknownHostException()

        assertTrue(failureOf(SocketTimeoutException(), noNetwork, noNetwork) is OcpSubmissionUnknownException)
    }

    @Test
    fun refusalIsAFailureWithTheMerchantsReason() = runBlocking {
        val failure = failureOf(http(400), http(400), http(400))

        assertFalse(failure is OcpSubmissionUnknownException)
        assertEquals("HTTP 400: reason", failure.message)
        assertNull(ocpSubmissionError(failure))
    }

    @Test
    fun noNetworkIsAFailureAsItIs() = runBlocking {
        val error = UnknownHostException("merchant.example")

        assertSame(error, failureOf(error, error, error))
        assertNull(ocpSubmissionError(error))
    }

    // OkHttp would repeat the request after this answer. The server is gone by then, and the
    // caller would only learn that it could not connect
    @Test
    fun serverFailureThatAllowsARetryAtOnceIsNotRepeatedByTheClient() = runBlocking {
        val server = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}/"
        val answering = thread {
            server.accept().use { connection ->
                server.close()
                val request = connection.getInputStream().bufferedReader()
                while (!request.readLine().isNullOrEmpty()) Unit
                connection.getOutputStream().write(
                    "HTTP/1.1 503 Busy\r\nRetry-After: 0\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()
                )
            }
        }

        try {
            OcpProofService.submissionService(url).submitProofHex(url + "tx/1", "quote", "Bitcoin", "00")
            fail("The submission was accepted")
        } catch (expected: HttpException) {
            assertEquals(503, expected.code())
        } finally {
            server.close()
            answering.join()
        }
    }

    @Test
    fun cancelledSubmissionIsNotRepeated() = runBlocking {
        try {
            submit(CancellationException("the screen was left"))
            fail("The cancellation was swallowed")
        } catch (expected: CancellationException) {
            assertEquals("the screen was left", expected.message)
        }
        assertEquals(1, submissions)
    }

    // Together with the guard of the confirmation screen

    private var listed = emptyList<String>()

    private fun guard(): SendDeliveryGuard {
        val bitcoin = Token(Coin("bitcoin", "Bitcoin", "BTC"), Blockchain(BlockchainType.Bitcoin, "Bitcoin", null), TokenType.Native, 8)
        val failover = SendNodeFailover(
            token = bitcoin,
            classify = ::ocpSubmissionError,
            switchNode = { null },
            backgroundScope = CoroutineScope(Dispatchers.Unconfined),
            sentTransferIds = { listed },
            lookupTimeMs = 0,
            switchesNode = false,
        )
        return SendDeliveryGuard(failover, string = { id, _ -> "$id" }, onChange = {})
    }

    private suspend fun pay(guard: SendDeliveryGuard, error: Throwable) = guard.hashOfPayment {
        submit(error, error, error)
        "the-payment"
    }

    @Test
    fun paymentTheMerchantBroadcastIsFoundByItsHash() = runBlocking {
        val guard = guard()
        listed = listOf("the-payment")

        assertEquals("the-payment", pay(guard, SocketTimeoutException()))
        assertNull(guard.caution)
    }

    @Test
    fun paymentThatIsNotFoundClosesTheSend() = runBlocking {
        val guard = guard()

        try {
            pay(guard, SocketTimeoutException())
            fail("The payment was reported as sent")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(guard.caution?.text, expected.message)
        }
        assertNotNull(guard.caution)
        try {
            guard.requireNothingMaybeSent()
            fail("A second payment was let through")
        } catch (expected: DepositMaybeSentException) {
            assertEquals(guard.caution?.text, expected.message)
        }
    }

    @Test
    fun refusedPaymentLeavesTheSendOpen() = runBlocking {
        val guard = guard()

        try {
            pay(guard, http(400))
            fail("The payment was reported as sent")
        } catch (expected: Exception) {
            assertEquals("HTTP 400: reason", expected.message)
        }
        assertNull(guard.caution)
        guard.requireNothingMaybeSent()
    }
}
