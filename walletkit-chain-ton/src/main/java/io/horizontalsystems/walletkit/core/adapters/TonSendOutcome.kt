package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.tonkit.signer.ISigner
import io.tonapi.infrastructure.ClientException
import io.tonapi.infrastructure.ServerException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

/**
 * True when a broadcast that threw [error] may still have been accepted: the answer was lost, or
 * came from a server that failed after it took the message (checklist TX-4). A refusal, such as
 * a rate limit, and a request that never left the phone are failures.
 *
 * The HTTP client sends the message again by itself when a connection breaks, and throws the
 * last failure with the earlier ones suppressed in it. One lost answer among them is enough.
 */
internal fun isTonSendOutcomeUnknown(error: Throwable): Boolean =
    isAnswerLost(error) || error.suppressed.any(::isTonSendOutcomeUnknown)

private fun isAnswerLost(error: Throwable): Boolean = when (error) {
    is UnknownHostException, is ConnectException -> false
    is IOException, is ServerException -> true
    is ClientException -> error.statusCode == HttpURLConnection.HTTP_CLIENT_TIMEOUT
    else -> false
}

/** Runs [send], which only broadcasts a message that is already signed. */
internal suspend fun broadcastTon(send: suspend () -> Unit) = try {
    send()
} catch (e: CancellationException) {
    throw e
} catch (expected: Throwable) {
    throw if (isTonSendOutcomeUnknown(expected)) TonSendUnknownException(expected) else expected
}

/**
 * Runs [send], which looks up what the transfer needs, has it signed by the signer it is given
 * and broadcasts it, all in one call of the kit. A lookup and the broadcast fail with the same
 * exceptions. The kit asks the signer between the two, so a failure before the signature was
 * given sent nothing, whatever it is.
 */
internal suspend fun signAndBroadcastTon(signer: ISigner, send: suspend (ISigner) -> Unit) {
    val signingObserver = SigningObserver(signer)
    try {
        send(signingObserver)
    } catch (e: CancellationException) {
        throw e
    } catch (expected: Throwable) {
        val maybeSent = signingObserver.signed && isTonSendOutcomeUnknown(expected)
        throw if (maybeSent) TonSendUnknownException(expected) else expected
    }
}

private class SigningObserver(private val signer: ISigner) : ISigner {
    @Volatile
    var signed = false
        private set

    override val publicKey: ByteArray
        get() = signer.publicKey

    override suspend fun sign(message: ByteArray): ByteArray = signer.sign(message).also { signed = true }
}
