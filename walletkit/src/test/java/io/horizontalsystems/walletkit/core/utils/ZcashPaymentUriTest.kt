package io.horizontalsystems.walletkit.core.utils

import io.horizontalsystems.walletkit.entities.AddressUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.util.Base64

// Vectors from ZIP-321 (https://zips.z.cash/zip-0321) where possible
class ZcashPaymentUriTest {
    private val parser = AddressUriParser(null, null)
    private val sapling = "ztestsapling10yy2ex5dcqkclhc7z7yrnjq2z6feyjad56ptwlfgmy77dmaqqrl9gyhprdx59qgmsnyfska2kez"
    private val transparent = "tmEZhbWHTpdKMw5it8YDspUXSMGQyFwovpU"

    private fun parse(uri: String): AddressUri {
        val result = parser.parse(uri)
        assertTrue("$uri should parse", result is AddressUriResult.Uri)
        return (result as AddressUriResult.Uri).addressUri
    }

    private fun assertRejected(uri: String) {
        assertTrue("$uri should be rejected", parser.parse(uri) is AddressUriResult.WrongUri)
    }

    private fun encode(bytes: ByteArray) = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    @Test
    fun specExample_memoLabelMessage() {
        val uri = parse("zcash:$sapling?amount=1&memo=VGhpcyBpcyBhIHNpbXBsZSBtZW1vLg&message=Thank%20you%20for%20your%20purchase")

        assertEquals(sapling, uri.address)
        assertEquals(AddressUri.Amount.Decimals(BigDecimal("1")), uri.amount)
        assertEquals("This is a simple memo.", uri.memo)
        assertEquals("Thank you for your purchase", uri.message)
    }

    @Test
    fun specExample_unicodeMemo() {
        val uri = parse("zcash:$sapling?memo=VGhpcyBpcyBhIHVuaWNvZGUgbWVtbyDinKjwn6aE8J-PhvCfjok")

        assertEquals("This is a unicode memo ✨🦄🏆🎉", uri.memo)
    }

    @Test
    fun donationReferenceMemo() {
        val uri = parse("zcash:$sapling?amount=0.01&memo=QVExfGJhc3BhbmEtYWxtYXR5fFFNRzRLOFlIfGZvciB0aGUgc2hlbHRlcg&label=Ashyq%20Qor")

        assertEquals("AQ1|baspana-almaty|QMG4K8YH|for the shelter", uri.memo)
        assertEquals("Ashyq Qor", uri.label)
    }

    @Test
    fun addressInQuery_isUsed() {
        val uri = parse("zcash:?address=$sapling&amount=0.5")

        assertEquals(sapling, uri.address)
        assertEquals(AddressUri.Amount.Decimals(BigDecimal("0.5")), uri.amount)
    }

    @Test
    fun noMemo_givesNull() {
        assertNull(parse("zcash:$sapling?amount=1").memo)
    }

    @Test
    fun memoOfMaxSize_isKept() {
        val text = "a".repeat(512)
        assertEquals(text, parse("zcash:$sapling?memo=${encode(text.toByteArray())}").memo)
    }

    @Test
    fun memoOverMaxSize_isRejected() {
        assertRejected("zcash:$sapling?memo=${encode("a".repeat(513).toByteArray())}")
    }

    @Test
    fun paddedOrStandardBase64Memo_isRejected() {
        assertRejected("zcash:$sapling?memo=YQ==")
        assertRejected("zcash:$sapling?memo=${encode(byteArrayOf(-5, -1)).replace('-', '+').replace('_', '/')}")
    }

    @Test
    fun malformedBase64Memo_isRejected() {
        assertRejected("zcash:$sapling?memo=Y")
    }

    @Test
    fun nonUtf8Memo_isRejected() {
        assertRejected("zcash:$sapling?memo=${encode(byteArrayOf(0xFF.toByte(), 0xFE.toByte()))}")
    }

    @Test
    fun memoToTransparentAddress_isRejected() {
        assertRejected("zcash:$transparent?amount=1&memo=VGhpcyBpcyBhIHNpbXBsZSBtZW1vLg")
    }

    @Test
    fun unknownRequiredParameter_isRejected() {
        assertRejected("zcash:$sapling?amount=1&req-futureparam=1")
    }

    @Test
    fun unknownOptionalParameter_isIgnored() {
        assertEquals(sapling, parse("zcash:$sapling?amount=1&futureparam=1").address)
    }

    @Test
    fun multiplePayments_areRejected() {
        assertRejected("zcash:?address=$transparent&amount=123.456&address.1=$sapling&amount.1=0.789&memo.1=VGhpcyBpcyBhIHVuaWNvZGUgbWVtbyDinKjwn6aE8J-PhvCfjok")
    }

    @Test
    fun addressInPathAndQuery_isRejected() {
        assertRejected("zcash:$sapling?address=$sapling")
    }

    @Test
    fun otherSchemes_doNotReadMemo() {
        assertNull(parse("bitcoin:bc1qndm0dw0clq4ucr3gnrvpjdculf9xqje3g53gc7?memo=VGhpcyBpcyBhIHNpbXBsZSBtZW1vLg").memo)
        assertTrue(parse("bitcoin:bc1qndm0dw0clq4ucr3gnrvpjdculf9xqje3g53gc7?req-futureparam=1").address.isNotEmpty())
    }

    @Test
    fun optionalParameterWithoutValue_isIgnored() {
        assertEquals(sapling, parse("zcash:$sapling?amount=1&futureparam").address)
    }

    @Test
    fun emptyQueryComponent_isSkipped() {
        assertEquals(sapling, parse("zcash:$sapling?amount=1&").address)
    }

    @Test
    fun paymentParameterWithoutValue_isRejected() {
        assertRejected("zcash:$sapling?amount")
        assertRejected("zcash:$sapling?amount=1&memo")
        assertRejected("zcash:$sapling?amount=1&req-futureparam")
    }

    @Test
    fun missingRecipient_isRejected() {
        assertRejected("zcash:?amount=1&memo=VGhpcyBpcyBhIHNpbXBsZSBtZW1vLg")
        assertRejected("zcash:?amount=1")
    }

    @Test
    fun repeatedParameter_isRejected() {
        assertRejected("zcash:$sapling?amount=1&amount=100")
        assertRejected("zcash:?address=$sapling&address=$sapling")
        assertRejected("zcash:$sapling?memo=VGhpcyBpcyBhIHNpbXBsZSBtZW1vLg&memo=YQ")
        assertRejected("zcash:$sapling?amount=1&futureparam&futureparam")
    }

    @Test
    fun percentEncoding_isRejectedInNamesAddressesAmountsAndMemos() {
        // decoded, `1%30` would read as 10 ZEC
        assertRejected("zcash:$sapling?amount=1%30")
        assertRejected("zcash:?address=%7A$sapling")
        assertRejected("zcash:$sapling?amount=1&%6Demo=YQ")
        val uri = parse("zcash:$sapling?amount=1&message=Thank%20you")
        assertEquals("Thank you", uri.value<String>(AddressUri.Field.Message))
        // an unknown optional parameter is a qchar value too
        parse("zcash:$sapling?amount=1&futureparam=a%20b")
    }

    @Test
    fun txDescription_isNotAZcashMemo() {
        val uri = parse("zcash:$sapling?tx_description=reference")
        assertNull(uri.value<String>(AddressUri.Field.Memo))
    }
}
