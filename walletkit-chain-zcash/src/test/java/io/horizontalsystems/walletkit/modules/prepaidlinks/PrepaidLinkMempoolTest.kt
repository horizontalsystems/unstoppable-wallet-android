package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepaidLinkMempoolTest {

    private val nullifier = ByteArray(32) { (it * 7 + 3).toByte() }

    @Test
    fun spends_findsANullifierAnywhereInATransaction() {
        val raw = ByteArray(40) { 0x11 } + nullifier + ByteArray(820) { 0x22 }
        assertTrue(PrepaidLinkMempool.spends(raw, listOf(nullifier)))
    }

    @Test
    fun spends_ignoresAPartialOrMissingNullifier() {
        val raw = ByteArray(40) { 0x11 } + nullifier.copyOf(31) + ByteArray(10)
        assertFalse(PrepaidLinkMempool.spends(raw, listOf(nullifier)))
        assertFalse(PrepaidLinkMempool.spends(raw, emptyList()))
    }

    @Test
    fun hex_roundTrips() {
        val hex = PrepaidLinkMempool.toHex(nullifier)
        assertEquals(64, hex.length)
        assertArrayEquals(nullifier, PrepaidLinkMempool.fromHex(hex))
    }

    @Test
    fun redeemedLink_namesTheLinkWhoseNoteIsSpent() {
        val a = ByteArray(32) { 1 }
        val b = ByteArray(32) { 2 }
        val links = mapOf("A" to listOf(a), "B" to listOf(b))
        assertEquals("B", PrepaidLinkMempool.redeemedLink(byteArrayOf(9) + b + byteArrayOf(9), links))
        assertNull(PrepaidLinkMempool.redeemedLink(ByteArray(80) { 7 }, links))
        assertTrue(PrepaidLinkMempool.redeemedLink(a + b, links) in setOf("A", "B"))
    }

    @Test
    fun redeemedLink_neverMatchesALinkWithoutNullifiers() {
        val links = mapOf("A" to emptyList<ByteArray>(), "B" to listOf(ByteArray(0)))
        assertNull(PrepaidLinkMempool.redeemedLink(ByteArray(64) { 3 }, links))
    }
}
