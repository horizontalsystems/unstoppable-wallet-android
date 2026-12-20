package io.horizontalsystems.walletkit.modules.zcashgiftcard

import java.net.URI
import java.net.URISyntaxException

/** How the wallet that made a gift / prepaid link wrote it. */
enum class GiftCardLinkFormat {
    /** ZIP 324: `https://<host>/#v=1&key=zgift1…&height=<birthday>`. */
    Zip324,

    /** A payment link from before ZIP 324: `https://<host>/payment-links/open#v1=…` (or `v2=`, `v3=`). */
    LegacyPaymentLink,

    /** A ZIP 324 key as a short code, `zgift1…:<birthday>[:<message>]`. */
    Code,
}

/**
 * A gift / prepaid link made by another Zcash wallet. Its key is a spending key: the Zcash SDK
 * (`GiftCard.parse`, `GiftCardRedeemer`) opens the link's one-account wallet and sweeps it. This
 * class only recognises the text and gives it the `https` form the SDK parses; it checks the
 * `zgift` key's Bech32m checksum and length so a mistyped link is refused before any wallet is
 * opened.
 *
 * [toString] and [redacted] never show the key; [sdkLink] is the only way to it, for the SDK.
 */
class GiftCardLink private constructor(
    val format: GiftCardLinkFormat,
    private val link: String,
    /** The block height the link's wallet starts at, when the link says it. */
    val birthday: Long?,
) {
    /** The `https` form of the link, key included, for the Zcash SDK only. */
    fun sdkLink(): String = link

    /** The link with its key cut out: safe for logs and screens. */
    val redacted: String get() = link.substringBefore('#') + "#…"

    override fun equals(other: Any?) = other is GiftCardLink && other.link == link
    override fun hashCode() = link.hashCode()
    override fun toString() = "GiftCardLink($format, $redacted)"

    companion object {
        /** Where a code gets its web form; the SDK reads the fragment, not the host. */
        const val CODE_LINK_BASE = "https://unstoppable.money/prepaid"
        private const val KEY_HRP = "zgift"
        private const val KEY_BYTES = 32
        private const val LEGACY_PATH = "/payment-links/open"
        private val LEGACY_VERSIONS = listOf("v1", "v2", "v3")
        private val codePattern = Regex("^($KEY_HRP[a-z0-9]*1[a-z0-9]+):([0-9]{1,10})(?::([A-Za-z0-9%._~-]+))?$", RegexOption.IGNORE_CASE)
        private val heightPattern = Regex("^[0-9]{1,10}$")
        private val whitespace = Regex("\\s+")

        // links never end in these, but a sentence around a pasted link often does
        private const val WORD_PUNCTUATION = "()[]<>\"'.,;!?"

        /** The first gift link in [text] (a message may wrap it), else null. */
        fun find(text: String): GiftCardLink? =
            text.trim().split(whitespace).firstNotNullOfOrNull { word -> parse(word.trim { it in WORD_PUNCTUATION }) }

        /** [text] as a whole read as a gift link; null for anything else. */
        fun parse(text: String): GiftCardLink? = parseCode(text) ?: parseLink(text)

        private fun parseCode(text: String): GiftCardLink? {
            val match = codePattern.matchEntire(text) ?: return null
            val key = match.groupValues[1].lowercase()
            val height = match.groupValues[2]
            val desc = match.groupValues[3].takeIf { it.isNotEmpty() }?.let { "&desc=$it" }.orEmpty()
            return if (validKey(key)) {
                GiftCardLink(GiftCardLinkFormat.Code, "$CODE_LINK_BASE#v=1&key=$key&height=$height$desc", height.toLongOrNull())
            } else {
                null
            }
        }

        private fun parseLink(text: String): GiftCardLink? {
            val https = httpsForm(text) ?: return null
            val path = https.substringAfter("://").substringAfter('/', "").substringBefore('#').let { "/$it" }
            val params = https.substringAfter('#').split('&').map { it.substringBefore('=') to it.substringAfter('=', "") }
            return when {
                isZip324(params) -> GiftCardLink(GiftCardLinkFormat.Zip324, https, field(params, "height")?.toLong())
                isLegacy(path, params) -> GiftCardLink(GiftCardLinkFormat.LegacyPaymentLink, https, null)
                else -> null
            }
        }

        /**
         * [text] as `https://<host><path>#<fragment>`, or null when it is no https or app-scheme
         * link with a fragment. The app's own scheme (unstoppable://) has no web host: what URI
         * calls its host is a path there, and the link gets the host of [CODE_LINK_BASE].
         */
        private fun httpsForm(text: String): String? {
            val uri = try {
                URI(text)
            } catch (_: URISyntaxException) {
                null
            }
            val scheme = uri?.scheme?.lowercase()
            val appScheme = scheme != null && scheme != "https" && scheme.startsWith("unstoppable")
            val fragment = uri?.rawFragment?.takeIf { it.isNotEmpty() }
            val host = if (appScheme) URI(CODE_LINK_BASE).host else uri?.rawAuthority
            val path = (if (appScheme) uri?.rawAuthority?.let { "/$it" }.orEmpty() else "") + uri?.rawPath.orEmpty()
            val readable = (scheme == "https" || appScheme) && fragment != null && host != null
            return if (readable) "https://$host${path.ifEmpty { "/" }}#$fragment" else null
        }

        private fun field(params: List<Pair<String, String>>, name: String): String? =
            params.singleOrNull { it.first.equals(name, ignoreCase = true) }?.second

        // each name once, a valid zgift key and a birthday height; other fields are the SDK's to read
        private fun isZip324(params: List<Pair<String, String>>): Boolean {
            val names = params.map { it.first.lowercase() }
            val key = field(params, "key")
            val height = field(params, "height")
            return names.size == names.toSet().size && key != null && validKey(key) &&
                height != null && heightPattern.matches(height)
        }

        private fun isLegacy(path: String, params: List<Pair<String, String>>): Boolean =
            path.endsWith(LEGACY_PATH) && params.size == 1 &&
                params[0].first in LEGACY_VERSIONS && params[0].second.isNotEmpty()

        private fun validKey(key: String): Boolean {
            val decoded = Bech32m.decode(key) ?: return false
            return decoded.first.startsWith(KEY_HRP) && decoded.second.size == KEY_BYTES
        }
    }
}
