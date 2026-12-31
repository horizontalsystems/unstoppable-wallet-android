package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.signer.ISigner
import io.tonapi.infrastructure.ClientException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

/**
 * True when a signed message whose broadcast threw [error] may still have been accepted: the
 * answer was lost or could not be read, or the server failed after it took the message
 * (checklist TX-4). Only a refusal, such as a rate limit, and a message that never left the
 * phone are failures; whatever else comes after the signature leaves the question open.
 *
 * The HTTP client sends the message again by itself when a connection breaks, and throws the
 * last failure with the earlier ones suppressed in it. One lost answer among them is enough.
 */
internal fun isTonSendOutcomeUnknown(error: Throwable): Boolean =
    mayHaveArrived(error) || error.suppressed.any(::isTonSendOutcomeUnknown)

private fun mayHaveArrived(error: Throwable): Boolean = when (error) {
    is UnknownHostException, is ConnectException, is TonKit.SignError, is TonKit.WalletError -> false
    is ClientException -> error.statusCode == HttpURLConnection.HTTP_CLIENT_TIMEOUT
    else -> true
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
