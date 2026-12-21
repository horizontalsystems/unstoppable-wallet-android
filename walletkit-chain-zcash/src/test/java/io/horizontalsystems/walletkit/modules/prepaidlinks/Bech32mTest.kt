package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class Bech32mTest {

    // Valid and invalid bech32m strings from BIP-350.
    private val valid = listOf(
        "A1LQFN3A",
        "a1lqfn3a",
        "an83characterlonghumanreadablepartthatcontainsthetheexcludedcharactersbioandnumber11sg7hg6",
        "abcdef1l7aum6echk45nj3s0wdvt2fg8x9yrzpqzd3ryx",
        "11llllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllllludsr8",
        "split1checkupstagehandshakeupstreamerranterredcaperredlc445v",
        "?1v759aa",
    )

    private val invalid = listOf(
        " 1xj0phk",
        "\u007F1g6xzxy",
        "\u00801vctc34",
        "an84characterslonghumanreadablepartthatcontainsthetheexcludedcharactersbioandnumber11d6pts4",
        "qyrz8wqd2c9m",
        "1qyrz8wqd2c9m",
        "y1b0jsk6g",
        "lt1igcx5c0",
        "in1muywd",
        "mm1crxm3i",
        "au1s5cgom",
        "M1VUXWEZ",
        "16plkw9",
        "1p2gdwpf",
    )

    @Test
    fun bip350ValidStrings_decodeAndReencode() {
        valid.forEach { text ->
            val (hrp, words) = Bech32m.decodeWords(text) ?: throw AssertionError("rejected $text")
            assertEquals(text.lowercase(), Bech32m.encodeWords(hrp, words))
        }
    }

    @Test
    fun bip350InvalidStrings_areRejected() {
        invalid.forEach { assertNull("accepted $it", Bech32m.decodeWords(it)) }
    }

    @Test
    fun bech32ChecksumIsNotBech32m() {
        // A valid BIP-173 (bech32) string: the bech32m constant must reject it.
        assertNull(Bech32m.decodeWords("a12uel5l"))
    }

    @Test
    fun prepaidLinkKey_roundTrips() {
        val secret = ByteArray(32) { it.toByte() }
        val encoded = Bech32m.encode("zgift", secret)

        assertEquals("zgift1", encoded.take(6))
        val (hrp, bytes) = Bech32m.decode(encoded)!!
        assertEquals("zgift", hrp)
        assertArrayEquals(secret, bytes)
    }

    @Test
    fun corruptedPrepaidLinkKey_isRejected() {
        val encoded = Bech32m.encode("zgift", ByteArray(32) { 7 })
        val corrupted = encoded.dropLast(1) + if (encoded.last() == 'q') 'p' else 'q'

        assertNotNull(Bech32m.decode(encoded))
        assertNull(Bech32m.decode(corrupted))
    }
}
