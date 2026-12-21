package io.horizontalsystems.walletkit.modules.prepaidlinks

/**
 * A prepaid link as a code to paste or scan: its ZIP 324 key, birthday height and the sender's
 * optional message, `<zgift key>:<height>[:<message>]`, the message percent-encoded. The code
 * carries no web address, and the app turns it back into the link the SDK parses.
 */
object PrepaidLinkCode {

    private const val SEPARATOR = ":"
    // An app-scheme link opens the app from a phone camera: `<scheme>://prepaid#<ZIP 324 fragment>`.
    private const val APP_LINK_PATH = "prepaid"
    private val codePattern = Regex(
        "^(${PrepaidLinkBuilder.KEY_HRP}1[a-z0-9]+)$SEPARATOR(\\d+)(?:$SEPARATOR([A-Za-z0-9%]+))?$",
        RegexOption.IGNORE_CASE,
    )

    /** The code of a ZIP 324 [link], with its message if it has one; null when it has no key or height. */
    fun fromLink(link: String): String? {
        val params = link.substringAfter('#', "").split('&')
            .mapNotNull { param -> param.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
        val key = params["key"]
        val height = params["height"]
        val message = params["desc"]?.let(PrepaidLinkText::decode)?.takeIf { it.isNotBlank() }
            ?.let { "$SEPARATOR${PrepaidLinkText.encode(it)}" }.orEmpty()
        return if (key != null && height != null) "${key.lowercase()}$SEPARATOR$height$message" else null
    }

    /** [code] as a link on the app's own [scheme], or null when [toLink] rejects it. */
    fun toAppLink(code: String, scheme: String): String? =
        toLink(code)?.let { "$scheme://$APP_LINK_PATH#${it.substringAfter('#')}" }

    /** The https link of [code], or null when it is no code or its key fails its checksum. */
    fun toLink(code: String): String? {
        val match = codePattern.matchEntire(code.trim()) ?: return null
        val key = match.groupValues[1].lowercase()
        val height = match.groupValues[2]
        // A message cut mid-escape is dropped, so a copy accident doesn't cost the funds' key.
        val message = match.groupValues[3].takeIf { it.isNotEmpty() && PrepaidLinkText.decode(it) != null }
            ?.let { "&desc=$it" }.orEmpty()
        val decoded = Bech32m.decode(key)
        return if (decoded?.first == PrepaidLinkBuilder.KEY_HRP && decoded.second.size == PrepaidLinkBuilder.SECRET_BYTES) {
            "${PrepaidLinkBuilder.SDK_PARSE_URL}#v=1&key=$key&height=$height$message"
        } else {
            null
        }
    }
}
