package io.horizontalsystems.walletkit.modules.opencryptopay

import io.horizontalsystems.walletkit.core.chain.NodeError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import retrofit2.HttpException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import javax.net.ssl.SSLHandshakeException

private const val ATTEMPTS = 3
private const val RETRY_DELAY_MS = 2_000L
private val CLIENT_ERRORS = 400..499

/**
 * The merchant may hold the signed transaction [transactionHash] and broadcast it, although it
 * did not confirm that. Another transaction must not be signed for the same payment.
 */
class OcpSubmissionUnknownException(val transactionHash: String, cause: Throwable) : Exception(cause.message, cause)

/** For `SendNodeFailover`: the merchant's failures, which no chain knows. */
fun ocpSubmissionError(error: Throwable): NodeError? =
    (error as? OcpSubmissionUnknownException)
        ?.let { NodeError(preBroadcast = false, transactionHash = it.transactionHash) }

/**
 * Gives the merchant a signed transaction to broadcast. Every attempt submits the same bytes, so
 * the attempts cannot pay twice among themselves.
 *
 * @throws OcpSubmissionUnknownException when the merchant may have taken the transaction. Any
 * other exception means that it has not.
 */
suspend fun submitSignedOcpPayment(
    proofUrl: String,
    quoteId: String,
    method: String,
    hex: String,
    transactionHash: String,
) {
    val baseUrl = proofUrl.substringBefore("/tx/").trimEnd('/') + "/"
    submitWithRetry(transactionHash) {
        OcpProofService.submissionService(baseUrl)
            .submitProofHex(url = proofUrl, quote = quoteId, method = method, hex = hex)
    }
}

internal suspend fun submitWithRetry(
    transactionHash: String,
    wait: suspend (Long) -> Unit = { delay(it) },
    submit: suspend () -> Unit,
) {
    var maybeTaken: Throwable? = null
    var attempt = 1
    while (true) {
        val error = try {
            submit()
            return
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Exception) {
            expected
        }
        // Kept over a later refusal: the merchant may refuse a transaction because an earlier
        // attempt, whose answer was lost, has already delivered it
        if (maybeTaken == null && mayHaveBeenTaken(error)) maybeTaken = error

        if (attempt++ == ATTEMPTS) {
            throw maybeTaken?.let { OcpSubmissionUnknownException(transactionHash, it) } ?: readable(error)
        }
        wait(RETRY_DELAY_MS)
    }
}

private fun readable(error: Exception): Exception =
    if (error is HttpException) {
        Exception("HTTP ${error.code()}: ${error.response()?.errorBody()?.string()}", error)
    } else {
        error
    }

private fun mayHaveBeenTaken(error: Throwable): Boolean = when (error) {
    is HttpException -> error.code() !in CLIENT_ERRORS || answers(error).any(::leavesItOpen)
    is IOException -> !neverConnected(error)
    else -> false
}

// The last answer and those OkHttp got before it: it repeats a request by itself after some of
// them, such as a 503 that allows a retry at once
private fun answers(error: HttpException): Sequence<Int> =
    generateSequence(error.response()?.raw()) { it.priorResponse }.map { it.code }

// A server that failed while it handled the request may have broadcast the transaction before
private fun leavesItOpen(code: Int): Boolean =
    code >= HttpURLConnection.HTTP_INTERNAL_ERROR || code == HttpURLConnection.HTTP_CLIENT_TIMEOUT

private fun neverConnected(error: IOException): Boolean =
    error is UnknownHostException ||
            error is ConnectException ||
            error is NoRouteToHostException ||
            error is SSLHandshakeException
