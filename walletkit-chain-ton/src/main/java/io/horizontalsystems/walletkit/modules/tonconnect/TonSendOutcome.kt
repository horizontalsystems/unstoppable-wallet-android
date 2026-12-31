package io.horizontalsystems.walletkit.modules.tonconnect

import io.tonapi.infrastructure.ClientException
import io.tonapi.infrastructure.ServerException
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.UnknownHostException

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
