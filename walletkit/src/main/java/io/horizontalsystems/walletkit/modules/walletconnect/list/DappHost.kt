package io.horizontalsystems.walletkit.modules.walletconnect.list

import java.net.URI
import java.net.URISyntaxException
import java.util.Locale

/**
 * Lowercased host of a dApp's metadata url, or null when the url has no usable host
 * (blank, malformed, or without a scheme, in which case [URI] reads it as a path).
 */
fun dappHost(url: String): String? {
    val host = try {
        URI(url).host
    } catch (_: URISyntaxException) {
        null
    }
    return host?.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT)
}
