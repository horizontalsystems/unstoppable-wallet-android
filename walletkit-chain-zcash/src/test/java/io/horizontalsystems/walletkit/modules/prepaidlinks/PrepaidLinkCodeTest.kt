package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkCodeTest {

    // A fixed test pattern, never funded.
    private val secret = ByteArray(PrepaidLinkBuilder.SECRET_BYTES) { it.toByte() }
    private val link = PrepaidLinkBuilder.build(secret, 3_000_000, BigDecimal("0.5"), "hi")
    private val key = Bech32m.encode(PrepaidLinkBuilder.KEY_HRP, secret)

    @Test
    fun fromLink_isTheKeyHeightAndMessage() {
        assertEquals("$key:3000000:hi", PrepaidLinkCode.fromLink(link))
    }

    @Test
    fun fromLink_withoutMessage_isTheKeyAndHeight() {
        assertEquals("$key:3000000", PrepaidLinkCode.fromLink(PrepaidLinkBuilder.build(secret, 3_000_000, null, null)))
    }

    @Test
    fun appLink_isOnTheSchemeAndOpensAsTheSameLink() {
        val code = "$key:3000000:hi"
        val appLink = PrepaidLinkCode.toAppLink(code, "unstoppable-dev")!!
        assertEquals("unstoppable-dev://prepaid#v=1&key=$key&height=3000000&desc=hi", appLink)
        assertEquals(PrepaidLinkCode.toLink(code), PrepaidLinkDetector.normalize(appLink))
    }

    @Test
    fun appLink_ofNoCode_isNull() {
        assertNull(PrepaidLinkCode.toAppLink("not a code", "unstoppable"))
    }

    @Test
    fun message_survivesCodeAndLink() {
        val withMessage = PrepaidLinkBuilder.build(secret, 3_000_000, null, "Happy birthday, Ana. 🎂")
        val rebuilt = PrepaidLinkCode.toLink(PrepaidLinkCode.fromLink(withMessage)!!)!!
        val desc = rebuilt.substringAfter("&desc=")
        assertEquals("Happy birthday, Ana. 🎂", PrepaidLinkText.decode(desc))
    }

    @Test
    fun messageFromAnotherWalletsLink_isReEncodedForTheCode() {
        val other = "https://wallet.example/gift#v=1&key=$key&height=3000000&desc=Hi.+there"
        assertEquals("$key:3000000:Hi%2E%2Bthere", PrepaidLinkCode.fromLink(other))
    }

    @Test
    fun brokenMessage_isDroppedAndTheCodeStillWorks() {
        val withoutMessage = PrepaidLinkCode.toLink("$key:3000000")
        assertEquals(withoutMessage, PrepaidLinkCode.toLink("$key:3000000:Hi%2"))
        assertEquals(withoutMessage, PrepaidLinkCode.toLink("$key:3000000:%"))
        assertEquals(withoutMessage, PrepaidLinkCode.toLink("$key:3000000:%G1"))
    }

    @Test
    fun codeWithMessage_isFoundInsideASentence() {
        val code = "$key:3000000:Hi%2E"
        assertEquals(PrepaidLinkCode.toLink(code), PrepaidLinkDetector.normalize("Your code: $code."))
    }

    @Test
    fun toLink_rebuildsALinkWithTheSameKeyAndHeight() {
        assertEquals("${PrepaidLinkBuilder.SDK_PARSE_URL}#v=1&key=$key&height=3000000", PrepaidLinkCode.toLink("$key:3000000"))
    }

    @Test
    fun toLink_acceptsSurroundingSpaceAndUppercase() {
        assertEquals(PrepaidLinkCode.toLink("$key:3000000"), PrepaidLinkCode.toLink("  ${key.uppercase()}:3000000\n"))
    }

    @Test
    fun toLink_rejectsCorruptedKeysAndMissingHeights() {
        val corrupted = key.dropLast(1) + if (key.last() == 'q') 'p' else 'q'
        assertNull(PrepaidLinkCode.toLink("$corrupted:3000000"))
        assertNull(PrepaidLinkCode.toLink(key))
        assertNull(PrepaidLinkCode.toLink("$key:"))
        assertNull(PrepaidLinkCode.toLink("$key:abc"))
        assertNull(PrepaidLinkCode.toLink("$key:3000000:"))
        assertNull(PrepaidLinkCode.toLink("$key:3000000:a b"))
        assertNull(PrepaidLinkCode.toLink("hello:3000000"))
        assertNull(PrepaidLinkCode.toLink("${Bech32m.encode("zgift", ByteArray(16))}:3000000"))
    }

    @Test
    fun fromLink_needsKeyAndHeight() {
        assertNull(PrepaidLinkCode.fromLink("${PrepaidLinkBuilder.SDK_PARSE_URL}#v=1&key=$key"))
        assertNull(PrepaidLinkCode.fromLink("${PrepaidLinkBuilder.SDK_PARSE_URL}#v=1&height=3000000"))
    }

    @Test
    fun detector_acceptsCodes() {
        assertEquals(PrepaidLinkCode.toLink("$key:3000000"), PrepaidLinkDetector.normalize("$key:3000000"))
    }
}
