package io.horizontalsystems.walletkit.modules.prepaidlinks

import java.net.URLDecoder

/** The sender's message in a prepaid link: its encoding in links and codes, and its display form. */
internal object PrepaidLinkText {

    const val MAX_LENGTH = 200

    // A message of non-Latin letters or emoji encodes to several times its length, so the limit is
    // on the encoded form, which is what lengthens the code and thickens its QR.
    const val MAX_ENCODED_LENGTH = 300
    private const val ASCII_LIMIT = 0x80
    private const val BYTE_MASK = 0xff

    // Bidi marks, overrides and isolates can reorder the text around them, for example to fake an
    // address; zero-width characters can hide text.
    private val hidden = setOf('\u061C', '\u200E', '\u200F', '\u2060', '\uFEFF') +
        ('\u200B'..'\u200D') + ('\u202A'..'\u202E') + ('\u2066'..'\u2069')
    private val spaces = Regex(" {2,}")

    /** Percent-encodes every byte but ASCII letters and digits, so the text survives in a code and a link. */
    fun encode(text: String): String = buildString {
        text.toByteArray(Charsets.UTF_8).forEach { byte ->
            val value = byte.toInt() and BYTE_MASK
            val char = value.toChar()
            if (value < ASCII_LIMIT && char.isLetterOrDigit()) append(char) else append("%%%02X".format(value))
        }
    }

    /** Whether [text], trimmed, fits in a code as a message. */
    fun fits(text: String): Boolean = encode(text.trim()).length <= MAX_ENCODED_LENGTH

    /** The text of percent-encoded [encoded]; a literal '+' stays a '+'. Null when it is not valid. */
    fun decode(encoded: String): String? = runCatching {
        URLDecoder.decode(encoded.replace("+", "%2B"), Charsets.UTF_8.name())
    }.getOrNull()

    /**
     * [text] as shown to the recipient: control characters become spaces, hidden and reordering
     * characters are removed, and the result is trimmed and capped without splitting a character.
     */
    fun forDisplay(text: String): String? {
        val visible = text.map { if (it.isISOControl()) ' ' else it }.filterNot { it in hidden }.joinToString("")
        val capped = visible.replace(spaces, " ").trim().take(MAX_LENGTH)
        return capped.dropLastWhile { it.isHighSurrogate() }.trim().takeIf { it.isNotEmpty() }
    }
}
