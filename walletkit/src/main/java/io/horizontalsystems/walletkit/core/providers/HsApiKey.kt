package io.horizontalsystems.walletkit.core.providers

import java.net.URI

/** The API key our own backend expects, [IAppConfigProvider.marketApiKey], as a request header. */
object HsApiKey {
    const val HEADER_NAME = "X-API-Key"

    private val ownDomains = listOf("blocksdecoded.com", "unstoppable.money")

    fun headers(apiKey: String): Map<String, String> = mapOf(HEADER_NAME to apiKey)

    /**
     * The header for a request to [uri], empty unless [uri] is one of our own hosts.
     * RPC URLs come from the build configuration, which a build may point at another
     * provider, and that provider must not receive the key.
     */
    fun headers(uri: URI, apiKey: String): Map<String, String> =
        if (isOwnHost(uri)) headers(apiKey) else emptyMap()

    fun isOwnHost(uri: URI): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme == "https" && ownDomains.any { host == it || host.endsWith(".$it") }
    }
}
