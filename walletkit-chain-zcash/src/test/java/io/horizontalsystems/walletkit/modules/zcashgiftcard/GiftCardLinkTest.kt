package io.horizontalsystems.walletkit.modules.zcashgiftcard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

/** Gift / prepaid links of other wallets: which texts are read and the https form handed to the SDK. */
class GiftCardLinkTest {
    private val keyBytes = ByteArray(32) { (it * 7 + 3).toByte() }
    private val key = Bech32m.encode("zgift", keyBytes)
    private val fragment = "v=1&key=$key&height=3100000"

    @Test
    fun bech32mReadsTheVectorsOfBip350AndRefusesBech32() {
        assertEquals("a", Bech32m.decode("A1LQFN3A")?.first)
        assertNotNull(Bech32m.decode("abcdef1l7aum6echk45nj3s0wdvt2fg8x9yrzpqzd3ryx"))
        // a valid BIP 173 (Bech32) string is not valid Bech32m
        assertNull(Bech32m.decode("a12uel5l"))
        assertNull(Bech32m.decode("A1LQFN3a"))
    }

    @Test
    fun aZgiftKeyRoundTripsThroughBech32m() {
        val decoded = Bech32m.decode(key)
        assertEquals("zgift", decoded?.first)
        assertTrue(keyBytes.contentEquals(decoded?.second))
    }

    @Test
    fun aZip324LinkOfAnyHostIsReadWithItsBirthday() {
        val text = "https://wallet.example/gift#$fragment&amount=0.5&desc=Happy%20birthday"
        val link = GiftCardLink.parse(text)
        assertEquals(GiftCardLinkFormat.Zip324, link?.format)
        assertEquals(3_100_000L, link?.birthday)
        assertEquals(text, link?.sdkLink())
    }

    @Test
    fun aRootLinkKeepsItsSlash() {
        assertEquals("https://wallet.example/#$fragment", GiftCardLink.parse("https://wallet.example/#$fragment")?.sdkLink())
        assertEquals("https://wallet.example/#$fragment", GiftCardLink.parse("https://wallet.example#$fragment")?.sdkLink())
    }

    @Test
    fun anAppSchemeLinkGetsAnHttpsForm() {
        val link = GiftCardLink.parse("unstoppable://prepaid#$fragment")
        assertEquals("https://unstoppable.money/prepaid#$fragment", link?.sdkLink())
    }

    @Test
    fun legacyPaymentLinksAreRead() {
        listOf("v1", "v2", "v3").forEach { version ->
            val text = "https://wallet.example/payment-links/open#$version=AbC123"
            val link = GiftCardLink.parse(text)
            assertEquals(GiftCardLinkFormat.LegacyPaymentLink, link?.format)
            assertNull(link?.birthday)
            assertEquals(text, link?.sdkLink())
        }
        assertNull(GiftCardLink.parse("https://wallet.example/payment-links/open#v4=AbC123"))
        assertNull(GiftCardLink.parse("https://wallet.example/payment-links/open#v1="))
        assertNull(GiftCardLink.parse("https://wallet.example/elsewhere#v1=AbC123"))
    }

    @Test
    fun aCodeBecomesALink() {
        val link = GiftCardLink.parse("$key:3100000:Happy%20birthday")
        assertEquals(GiftCardLinkFormat.Code, link?.format)
        assertEquals("${GiftCardLink.CODE_LINK_BASE}#v=1&key=$key&height=3100000&desc=Happy%20birthday", link?.sdkLink())
        assertEquals(3_100_000L, GiftCardLink.parse("${key.uppercase()}:3100000")?.birthday)
    }

    @Test
    fun aKeyWithABadChecksumOrLengthIsRefused() {
        val typo = key.dropLast(1) + (if (key.last() == 'q') 'p' else 'q')
        assertNull(GiftCardLink.parse("https://wallet.example/#v=1&key=$typo&height=1"))
        assertNull(GiftCardLink.parse("$typo:1"))
        val short = Bech32m.encode("zgift", ByteArray(16))
        assertNull(GiftCardLink.parse("https://wallet.example/#v=1&key=$short&height=1"))
        val otherHrp = Bech32m.encode("zxviews", keyBytes)
        assertNull(GiftCardLink.parse("https://wallet.example/#v=1&key=$otherHrp&height=1"))
    }

    @Test
    fun aLinkWithoutBirthdayOrWithARepeatedFieldIsRefused() {
        assertNull(GiftCardLink.parse("https://wallet.example/#v=1&key=$key"))
        assertNull(GiftCardLink.parse("https://wallet.example/#v=1&key=$key&height=abc"))
        assertNull(GiftCardLink.parse("https://wallet.example/#$fragment&height=5"))
        assertNull(GiftCardLink.parse("https://wallet.example/#$fragment&key=$key"))
    }

    @Test
    fun otherTextsAreNotLinks() {
        assertNull(GiftCardLink.parse("http://wallet.example/#$fragment"))
        assertNull(GiftCardLink.parse("zcash:u1abc?amount=1"))
        assertNull(GiftCardLink.parse("wc:abc@2?relay-protocol=irn&symKey=00"))
        assertNull(GiftCardLink.parse("tc://?v=2&id=abc"))
        assertNull(GiftCardLink.parse("https://wallet.example/gift"))
        assertNull(GiftCardLink.parse("not a link"))
        assertNull(GiftCardLink.parse(""))
        assertNull(GiftCardLink.find("   "))
    }

    @Test
    fun aLinkInAMessageIsFound() {
        val text = "https://wallet.example/gift#$fragment"
        assertEquals(text, GiftCardLink.find("Here is your gift:\n$text enjoy")?.sdkLink())
        assertEquals(text, GiftCardLink.find("($text).")?.sdkLink())
        assertEquals(GiftCardLinkFormat.Code, GiftCardLink.find("Your code: $key:3100000.")?.format)
    }

    @Test
    fun theKeyIsNeverPrinted() {
        val link = GiftCardLink.parse("https://wallet.example/gift#$fragment")!!
        assertFalse(link.toString().contains(key))
        assertFalse(link.redacted.contains(key))
        assertEquals("https://wallet.example/gift#…", link.redacted)
    }

    @Test
    fun theSdkCheckBecomesAPhase() {
        assertEquals(GiftCardPhase.Ready(BigDecimal("0.4999"), BigDecimal("0.0001")), GiftCardPhase.checked(49_990_000, 10_000, null))
        assertEquals(GiftCardPhase.Pending(BigDecimal("0.5")), GiftCardPhase.checked(null, 0, 50_000_000))
        assertEquals(GiftCardPhase.Empty, GiftCardPhase.checked(0, 10_000, 0))
        assertEquals(GiftCardPhase.Empty, GiftCardPhase.checked(null, 0, null))
    }

    @Test
    fun theInboxHandsALinkOverOnce() {
        val link = GiftCardLink.parse("https://wallet.example/gift#$fragment")!!
        GiftCardInbox.put(link)
        assertEquals(link, GiftCardInbox.take())
        assertNull(GiftCardInbox.take())
    }
}
