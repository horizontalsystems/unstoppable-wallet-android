package io.horizontalsystems.walletkit.modules.prepaidlinks

import java.net.URI
import java.net.URISyntaxException

/**
 * Recognizes prepaid link codes and links (ZIP 324 and the legacy payment-link formats) without
 * decoding the key, and gives them the https form that GiftCard.parse requires. Zillions claim
 * links pass through unchanged, so the redeem screen can point to Zillions.
 */
object PrepaidLinkDetector {

    // None of these is a server: they describe the text the detector recognizes, and nothing is fetched.
    private const val HTTPS = "https"

    // The app's own schemes, such as unstoppable:// and the debug build's unstoppable-dev://.
    private const val APP_SCHEME_PREFIX = "unstoppable"

    // An app-scheme link has no web host, so it gets the one of the SDK's parse URL.
    private val sdkParseHost = URI(PrepaidLinkBuilder.SDK_PARSE_URL).host

    // A ZIP 324 link carries its key after '#' as key=zgift1...
    private const val ZIP324_KEY_PREFIX = "key=zgift"

    // Older payment links from wallets before ZIP 324; the SDK still redeems them, the app never makes them.
    private const val LEGACY_PAYMENT_LINK_PATH = "/payment-links/open"
    private val legacyFragmentPrefixes = listOf("v1=", "v2=", "v3=")

    // A Zillions claim link carries a raw Orchard spending key, which the SDK cannot redeem; it is
    // recognized only to send the user to Zillions (docs/prepaid-links-other-apps.md).
    private const val ZILLIONS_HOST = "app.zillions.money"
    private const val ZILLIONS_CLAIM_PATH = "/claim"
    private const val ZILLIONS_KEY_PARAM = "k="

    private val whitespace = Regex("\\s+")
    // Codes and links never end in these, but words in a sentence often do.
    private const val WORD_PUNCTUATION = "()[]<>\"'.,;:!?"

    /**
     * The https form of the first prepaid link code or link in [text], otherwise null. Pasted text
     * may wrap it in a message, and codes and links never contain whitespace.
     */
    fun normalize(text: String): String? =
        text.trim().split(whitespace)
            .firstNotNullOfOrNull { word -> normalizeOne(word.trim { it in WORD_PUNCTUATION }) }

    private fun normalizeOne(text: String): String? =
        PrepaidLinkCode.toLink(text) ?: normalizeLink(text) ?: text.takeIf(::isZillionsLink)

    private fun normalizeLink(text: String): String? {
        val uri = parse(text) ?: return null
        val scheme = uri.scheme?.lowercase()
        val isAppScheme = scheme?.startsWith(APP_SCHEME_PREFIX) == true
        // An app-scheme link has no web host: what URI reads as its host is the first path segment.
        val authority = if (isAppScheme) uri.rawAuthority?.let { "/$it" }.orEmpty() else ""
        val path = authority + uri.rawPath.orEmpty()
        val host = uri.host?.takeIf { !isAppScheme && it.isNotEmpty() } ?: sdkParseHost
        val fragment = uri.rawFragment
        val isPrepaidLink = fragment != null && (scheme == HTTPS || isAppScheme) &&
            (isZip324(fragment) || isLegacy(path, fragment))
        return if (isPrepaidLink) "$HTTPS://$host${path.ifEmpty { "/" }}#$fragment" else null
    }

    fun isPrepaidLink(text: String): Boolean = normalize(text) != null

    /** Whether [text] is a Zillions claim link, which only the Zillions app can redeem. */
    fun isZillionsLink(text: String): Boolean {
        val uri = parse(text) ?: return false
        return uri.scheme?.lowercase() == HTTPS && uri.host?.lowercase() == ZILLIONS_HOST &&
            uri.rawPath == ZILLIONS_CLAIM_PATH &&
            uri.rawFragment?.split('&')?.any { it.startsWith(ZILLIONS_KEY_PARAM) } == true
    }

    private fun parse(text: String): URI? = try {
        URI(text)
    } catch (_: URISyntaxException) {
        null
    }

    private fun isZip324(fragment: String): Boolean =
        fragment.split('&').any { it.lowercase().startsWith(ZIP324_KEY_PREFIX) }

    private fun isLegacy(path: String, fragment: String): Boolean =
        path.endsWith(LEGACY_PAYMENT_LINK_PATH) && legacyFragmentPrefixes.any { fragment.startsWith(it) }
}
