package io.horizontalsystems.walletkit.modules.tonconnect

import io.horizontalsystems.tonkit.core.TonKit
import io.tonapi.infrastructure.ClientException
import io.tonapi.infrastructure.ServerException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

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
}
