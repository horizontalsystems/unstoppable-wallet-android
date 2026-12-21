package io.horizontalsystems.walletkit.modules.prepaidlinks

import java.math.BigDecimal

/** Builds ZIP 324 links on [SDK_PARSE_URL]: `#v=1&key=<zgift1…>&height=<birthday>[&amount][&desc]`. */
object PrepaidLinkBuilder {

    const val KEY_HRP = "zgift"
    const val SECRET_BYTES = 32
    // The SDK parses only https URLs, so codes are wrapped in this form in memory. It is never
    // shown, shared or opened, and nothing is served at this address.
    const val SDK_PARSE_URL = "https://unstoppable.money/prepaid"
    private const val VERSION = 1

    fun build(secret: ByteArray, birthdayHeight: Long, amount: BigDecimal?, description: String?): String {
        require(secret.size == SECRET_BYTES)
        val params = buildList {
            add("v=$VERSION")
            add("key=${Bech32m.encode(KEY_HRP, secret)}")
            add("height=$birthdayHeight")
            amount?.let { add("amount=${it.stripTrailingZeros().toPlainString()}") }
            description?.takeIf { it.isNotBlank() }?.let { add("desc=${PrepaidLinkText.encode(it.trim())}") }
        }
        return "$SDK_PARSE_URL#${params.joinToString("&")}"
    }

    /** The secret in a ZIP 324 [link]'s key, or null when it has no valid `zgift` key. */
    fun secretOf(link: String): ByteArray? {
        val decoded = link.substringAfter('#', "").split('&')
            .firstOrNull { it.lowercase().startsWith("key=") }
            ?.substringAfter('=')
            ?.let(Bech32m::decode)
        return decoded?.second?.takeIf { decoded.first == KEY_HRP && it.size == SECRET_BYTES }
    }
}

