package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
}
