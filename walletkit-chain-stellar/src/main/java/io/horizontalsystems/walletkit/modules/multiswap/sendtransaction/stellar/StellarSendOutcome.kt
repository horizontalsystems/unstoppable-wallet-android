package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.stellar

import io.horizontalsystems.stellarkit.ISigner
import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.walletkit.core.toRawHexString
import org.stellar.sdk.exception.AccountRequiresMemoException
import org.stellar.sdk.exception.BadRequestException
import org.stellar.sdk.exception.ConnectionErrorException
import org.stellar.sdk.exception.TooManyRequestsException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.UnknownHostException
import kotlin.coroutines.cancellation.CancellationException

/**
 * Runs [send], which looks up what the transaction needs, has it signed by the signer it is
 * given and submits it, all in one call of the kit. A lookup and the submit fail with the same
 * exceptions. The kit asks the signer between the two, so a failure before the signature was
 * given sent nothing, whatever it is. What the signer signs is the transaction's hash, which
 * names a transaction whose submit was not answered.
 *
 * The SDK looks up the recipient once more after the signature, for a payment without a memo.
 * That lookup cannot be told from the submit, so its lost answer counts as unknown as well.
 */
internal suspend fun signAndSubmitStellar(signer: ISigner, send: suspend (ISigner) -> String): String {
    val signingObserver = SigningObserver(signer)
    return try {
        send(signingObserver)
    } catch (e: CancellationException) {
        throw e
    } catch (expected: Throwable) {
        val hash = signingObserver.signedHash?.takeIf { isStellarSendOutcomeUnknown(expected) }
        throw hash?.let { StellarSendUnknownException(it.toRawHexString(), expected) } ?: expected
    }
}

/**
 * True when a signed transaction whose submit threw [error] may still have been accepted: the
 * answer was lost or could not be read, or Horizon stopped waiting for the ledger (checklist
 * TX-4). Only a refusal and a request that never left the phone are failures; whatever else
 * comes after the signature leaves the question open.
 */
internal fun isStellarSendOutcomeUnknown(error: Throwable): Boolean = when (error) {
    is StellarKit.SignError, is AccountRequiresMemoException, is TooManyRequestsException -> false
    is BadRequestException -> error.code == HttpURLConnection.HTTP_CLIENT_TIMEOUT
    is ConnectionErrorException ->
        generateSequence<Throwable>(error) { it.cause }
            .firstOrNull { it !is ConnectionErrorException }
            ?.let(::mayHaveLeft)
            ?: true
    else -> true
}

// The HTTP client submits again by itself when a connection breaks, and throws the last failure
// with the earlier ones suppressed in it. One attempt that may have arrived is enough.
private fun mayHaveLeft(error: Throwable): Boolean =
    (error !is UnknownHostException && error !is ConnectException) || error.suppressed.any(::mayHaveLeft)

private class SigningObserver(private val signer: ISigner) : ISigner {
    @Volatile
    var signedHash: ByteArray? = null
        private set

    override val publicKey: ByteArray
        get() = signer.publicKey

    override suspend fun sign(hash: ByteArray): ByteArray = signer.sign(hash).also { signedHash = hash }
}
