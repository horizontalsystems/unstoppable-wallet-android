package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.type.AddressType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private const val NU8_HEIGHT = 3_685_000L

class ZcashSaplingDepositTest {

    private var unifiedChecks = 0

    private fun closedFor(
        recipient: AddressType,
        tip: Long?,
        saplingOnlyUnified: Boolean = false,
    ) = runBlocking {
        saplingDepositsClosedFor(
            recipient = recipient,
            address = "address",
            tip = tip,
            isSaplingOnlyUnified = { unifiedChecks++; saplingOnlyUnified },
            // as the SDK answers: the block after the tip is the one a new transaction lands in
            isNu8ActiveAfter = { it + 1 >= NU8_HEIGHT },
        )
    }

    @Test
    fun `a Sapling address is refused from the block that activates NU8`() {
        assertFalse(closedFor(AddressType.Shielded, tip = NU8_HEIGHT - 2))
        // the next block is the activation block: a payment made now would be mined under NU8
        assertTrue(closedFor(AddressType.Shielded, tip = NU8_HEIGHT - 1))
        assertTrue(closedFor(AddressType.Shielded, tip = NU8_HEIGHT))
    }

    @Test
    fun `a unified address is refused only when it has no Orchard receiver`() {
        assertTrue(closedFor(AddressType.Unified, tip = NU8_HEIGHT, saplingOnlyUnified = true))
        assertFalse(closedFor(AddressType.Unified, tip = NU8_HEIGHT, saplingOnlyUnified = false))
        assertFalse(closedFor(AddressType.Unified, tip = NU8_HEIGHT - 2, saplingOnlyUnified = true))
    }

    @Test
    fun `transparent and invalid recipients are never refused for Sapling`() {
        assertFalse(closedFor(AddressType.Transparent, tip = NU8_HEIGHT))
        assertFalse(closedFor(AddressType.Tex, tip = NU8_HEIGHT))
        assertFalse(closedFor(AddressType.Invalid("not an address"), tip = NU8_HEIGHT))
        // only a unified address needs its receivers read
        assertEquals(0, unifiedChecks)
    }

    @Test
    fun `nothing is refused while the wallet does not know the chain tip`() {
        assertFalse(closedFor(AddressType.Shielded, tip = null))
        assertFalse(closedFor(AddressType.Unified, tip = null, saplingOnlyUnified = true))
    }
}
