package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkBuilderTest {

    private val secret = ByteArray(32) { it.toByte() }
    private val key = Bech32m.encode("zgift", secret)

    @Test
    fun minimalLink_hasVersionKeyAndHeight() {
        assertEquals(
            "https://unstoppable.money/prepaid#v=1&key=$key&height=3100000",
            PrepaidLinkBuilder.build(secret, 3_100_000, amount = null, description = null),
        )
    }

    @Test
    fun amountIsPlainZecWithoutTrailingZeros() {
        val link = PrepaidLinkBuilder.build(secret, 1, BigDecimal("0.00100000"), null)
        assertTrue(link.endsWith("&height=1&amount=0.001"))
    }

    @Test
    fun descriptionIsPercentEncodedWithSpacesAsPercent20() {
        val link = PrepaidLinkBuilder.build(secret, 1, null, " Happy birthday & 🎂 ")
        assertTrue(link, link.endsWith("&desc=Happy%20birthday%20%26%20%F0%9F%8E%82"))
    }

    @Test
    fun blankDescriptionIsLeftOut() {
        assertTrue(PrepaidLinkBuilder.build(secret, 1, null, "  ").endsWith("&height=1"))
    }

    @Test
    fun builtLink_isDetectedAsPrepaidLink() {
        val link = PrepaidLinkBuilder.build(secret, 1, BigDecimal("0.5"), "hi")
        assertEquals(link, PrepaidLinkDetector.normalize(link))
    }

    @Test
    fun keyInLink_decodesToSecret() {
        val link = PrepaidLinkBuilder.build(secret, 1, null, null)
        val encodedKey = link.substringAfter("key=").substringBefore("&")
        assertArrayEquals(secret, Bech32m.decode(encodedKey)!!.second)
    }

    @Test
    fun secretOf_readsBackTheBuiltSecret() {
        val secret = ByteArray(PrepaidLinkBuilder.SECRET_BYTES) { (it * 7).toByte() }
        val link = PrepaidLinkBuilder.build(secret, 3_000_000, null, null)
        assertArrayEquals(secret, PrepaidLinkBuilder.secretOf(link))
        assertArrayEquals(secret, PrepaidLinkBuilder.secretOf(link.replace("key=", "KEY=")))
    }

    @Test
    fun secretOf_rejectsLinksWithoutAValidKey() {
        assertNull(PrepaidLinkBuilder.secretOf("https://unstoppable.money/prepaid#v=1&height=1"))
        assertNull(PrepaidLinkBuilder.secretOf("https://unstoppable.money/prepaid#v=1&key=zgift1qqqq&height=1"))
    }
}
