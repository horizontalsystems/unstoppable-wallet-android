package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaidLinkDetectorTest {

    private val fragment = "v=1&key=zgift1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqq&height=3000000"

    @Test
    fun zip324HttpsLink_isKeptAsIs() {
        val link = "https://wallet.example/gift#$fragment"
        assertEquals(link, PrepaidLinkDetector.normalize(link))
    }

    @Test
    fun zip324LinkWithAmountAndDescription_isAccepted() {
        val link = "https://wallet.example/gift#$fragment&amount=0.5&desc=Happy%20birthday"
        assertEquals(link, PrepaidLinkDetector.normalize(link))
    }

    @Test
    fun uppercaseKey_isAccepted() {
        val link = "https://wallet.example/gift#v=1&KEY=ZGIFT1QQQQ&height=1"
        assertEquals(link, PrepaidLinkDetector.normalize(link))
    }

    @Test
    fun surroundingWhitespace_isTrimmed() {
        val link = "https://wallet.example/gift#$fragment"
        assertEquals(link, PrepaidLinkDetector.normalize("  $link\n"))
    }

    @Test
    fun appSchemeWithHost_isRewrittenToHttpsOnTheDefaultHost() {
        assertEquals(
            "https://unstoppable.money/gift#$fragment",
            PrepaidLinkDetector.normalize("unstoppable.money://gift#$fragment"),
        )
    }

    @Test
    fun debugAppSchemeWithoutHost_getsDefaultHost() {
        assertEquals(
            "https://unstoppable.money/#$fragment",
            PrepaidLinkDetector.normalize("unstoppable-dev://#$fragment"),
        )
    }

    @Test
    fun legacyPaymentLinks_areAccepted() {
        listOf("v1=abc", "v2=abc", "v3=abc").forEach { legacy ->
            val link = "https://wallet.example/payment-links/open#$legacy"
            assertEquals(link, PrepaidLinkDetector.normalize(link))
        }
    }

    @Test
    fun legacyPaymentLinkOnAppScheme_keepsItsPath() {
        assertEquals(
            "https://unstoppable.money/payment-links/open#v1=abc",
            PrepaidLinkDetector.normalize("unstoppable.money://payment-links/open#v1=abc"),
        )
    }

    @Test
    fun appSchemeWithEmptyAuthority_getsASingleSlash() {
        assertEquals(
            "https://unstoppable.money/payment-links/open#v1=abc",
            PrepaidLinkDetector.normalize("unstoppable.money:///payment-links/open#v1=abc"),
        )
    }

    @Test
    fun linkInsideAMessage_isFound() {
        val link = "https://wallet.example/gift#$fragment"
        assertEquals(link, PrepaidLinkDetector.normalize("Here's your link:\n$link enjoy"))
    }

    @Test
    fun punctuationAroundAWord_isIgnored() {
        val link = "https://wallet.example/gift#$fragment"
        assertEquals(link, PrepaidLinkDetector.normalize("Redeem it: $link."))
        assertEquals(link, PrepaidLinkDetector.normalize("($link)"))
        assertEquals(link, PrepaidLinkDetector.normalize("$link."))
        val code = PrepaidLinkCode.fromLink(link)!!
        assertEquals(PrepaidLinkCode.toLink(code), PrepaidLinkDetector.normalize("Your code: $code."))
    }

    @Test
    fun legacyFragmentOnAnotherPath_isRejected() {
        assertNull(PrepaidLinkDetector.normalize("https://wallet.example/other#v1=abc"))
    }

    @Test
    fun tonConnectLinkOnSharedScheme_isRejected() {
        assertNull(PrepaidLinkDetector.normalize("unstoppable.money://ton-connect?v=2&id=abc&r=%7B%7D"))
    }

    @Test
    fun walletConnectAndReferralLinks_areRejected() {
        assertNull(PrepaidLinkDetector.normalize("wc:abc@2?relay-protocol=irn&symKey=00"))
        assertNull(PrepaidLinkDetector.normalize("https://unstoppable.money/referral?code=abc"))
    }

    @Test
    fun linkWithoutFragmentOrKey_isRejected() {
        assertNull(PrepaidLinkDetector.normalize("https://wallet.example/gift"))
        assertNull(PrepaidLinkDetector.normalize("https://wallet.example/gift#v=1&height=1"))
    }

    @Test
    fun otherSchemesAndPlainText_areRejected() {
        assertNull(PrepaidLinkDetector.normalize("http://wallet.example/gift#$fragment"))
        assertNull(PrepaidLinkDetector.normalize("zcash:u1abc?amount=1"))
        assertNull(PrepaidLinkDetector.normalize("not a link"))
        assertNull(PrepaidLinkDetector.normalize(""))
    }

    @Test
    fun zillionsClaimLink_passesThroughUnchanged() {
        assertTrue(PrepaidLinkDetector.isZillionsLink(ZILLIONS_LINK))
        assertEquals(ZILLIONS_LINK, PrepaidLinkDetector.normalize("Here you go: $ZILLIONS_LINK"))
    }

    @Test
    fun zillionsLinksWithoutKeyOrOnOtherPaths_areRejected() {
        assertFalse(PrepaidLinkDetector.isPrepaidLink("https://app.zillions.money/claim#v=1&a=0.1"))
        assertFalse(PrepaidLinkDetector.isPrepaidLink("https://app.zillions.money/send#v=1&k=$FAKE_KEY"))
        assertFalse(PrepaidLinkDetector.isPrepaidLink("http://app.zillions.money/claim#v=1&k=$FAKE_KEY"))
        assertFalse(PrepaidLinkDetector.isPrepaidLink("https://zillions.money.example/claim#v=1&k=$FAKE_KEY"))
    }

    @Test
    fun zip324Link_isNotZillions() {
        assertFalse(PrepaidLinkDetector.isZillionsLink("https://wallet.example/#v=1&key=zgift1abc&height=1"))
    }

    private companion object {
        // Not a real key: links in tests never hold funds.
        const val FAKE_KEY = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"
        const val ZILLIONS_LINK = "https://app.zillions.money/claim#v=1&k=$FAKE_KEY&a=0.1&s=1&n=main&t=1"
    }
}
