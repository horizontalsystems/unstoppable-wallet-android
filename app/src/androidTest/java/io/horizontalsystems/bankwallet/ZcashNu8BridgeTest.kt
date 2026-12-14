package io.horizontalsystems.bankwallet

import androidx.test.ext.junit.runners.AndroidJUnit4
import cash.z.ecc.android.sdk.internal.jni.RustBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The NU8 activation height the wallet hands to the Zcash SDK's Rust core at runtime, checked
 * through the real native library. Testnet has a height compiled in, so the override is moved
 * there and put back; mainnet, whose height the wallet sets itself, must stay untouched by it.
 */
@RunWith(AndroidJUnit4::class)
class ZcashNu8BridgeTest {

    @Test
    fun runtimeHeightMovesTheConsensusBranch() = runBlocking {
        RustBackend.loadLibrary()
        val mainnetBefore = RustBackend.nu8Height(MAINNET, false)

        assertEquals(TESTNET_NU8, RustBackend.nu8Height(TESTNET, true))
        assertEquals(TESTNET_NU8, RustBackend.nu8Height(TESTNET, false))

        // Refused: not a height, not after NU7, not a network.
        assertFalse(RustBackend.setNu8Height(TESTNET, -1L))
        assertFalse(RustBackend.setNu8Height(TESTNET, 1L))
        assertFalse(RustBackend.setNu8Height(2, EARLIER))
        assertEquals(NU7, RustBackend.nu8BranchForHeight(TESTNET, EARLIER))

        try {
            assertTrue(RustBackend.setNu8Height(TESTNET, EARLIER))
            assertEquals(EARLIER, RustBackend.nu8Height(TESTNET, false))
            assertEquals(TESTNET_NU8, RustBackend.nu8Height(TESTNET, true))
            assertEquals(NU7, RustBackend.nu8BranchForHeight(TESTNET, EARLIER - 1))
            assertEquals(NU8, RustBackend.nu8BranchForHeight(TESTNET, EARLIER))
            assertEquals(mainnetBefore, RustBackend.nu8Height(MAINNET, false))
        } finally {
            assertTrue(RustBackend.setNu8Height(TESTNET, 0L))
        }

        assertEquals(NU7, RustBackend.nu8BranchForHeight(TESTNET, TESTNET_NU8 - 1))
        assertEquals(NU8, RustBackend.nu8BranchForHeight(TESTNET, TESTNET_NU8))
    }

    @Test
    fun mainnetHasNoCompiledHeightAndTakesTheZip280One() = runBlocking {
        RustBackend.loadLibrary()
        val before = RustBackend.nu8Height(MAINNET, false)

        assertEquals(-1L, RustBackend.nu8Height(MAINNET, true))
        try {
            assertTrue(RustBackend.setNu8Height(MAINNET, MAINNET_NU8))
            assertEquals(NU7, RustBackend.nu8BranchForHeight(MAINNET, MAINNET_NU8 - 1))
            assertEquals(NU8, RustBackend.nu8BranchForHeight(MAINNET, MAINNET_NU8))
        } finally {
            RustBackend.setNu8Height(MAINNET, before.coerceAtLeast(0L))
        }
    }

    // Addresses of one test seed, printed by the SDK fork's Rust test `sapling_only_unified_addresses`.
    @Test
    fun aSaplingOnlyUnifiedAddressIsToldApart() = runBlocking {
        RustBackend.loadLibrary()

        assertTrue(RustBackend.isSaplingOnlyUnifiedAddress(UA_SAPLING))
        // the SDK pays the shielded receiver, so a transparent one beside it changes nothing
        assertTrue(RustBackend.isSaplingOnlyUnifiedAddress(UA_SAPLING_TRANSPARENT))

        assertFalse(RustBackend.isSaplingOnlyUnifiedAddress(UA_ORCHARD_SAPLING))
        assertFalse(RustBackend.isSaplingOnlyUnifiedAddress(UA_ORCHARD))
        assertFalse(RustBackend.isSaplingOnlyUnifiedAddress(UA_ORCHARD_SAPLING_TRANSPARENT))

        // Not Unified Addresses at all.
        assertFalse(RustBackend.isSaplingOnlyUnifiedAddress("t1Hsc1LR8yKnbbe3twRp88p6vFfC5t7DLbs"))
        assertFalse(RustBackend.isSaplingOnlyUnifiedAddress("not an address"))
    }

    private companion object {
        const val TESTNET = 0
        const val MAINNET = 1
        const val NU7 = 0x77190ad9L
        const val NU8 = 0x42e13092L
        const val TESTNET_NU8 = 4_726_000L
        const val EARLIER = 4_720_144L
        const val MAINNET_NU8 = 3_685_000L

        const val UA_SAPLING =
            "u1clfeup6nenzw04qghmrypvte0mgswpdkxft4dksl6ckrt8wp4yck6upcue0rru8t9hnwwfc8ta6yr9anzaxjrdvydxfmt6gxncyhvyed"
        const val UA_SAPLING_TRANSPARENT =
            "u16ad6s58t7vgmqwwkemqymv3hzp6ngvf48lpstkptfgvwkw3l6ekctaayc3cuhstgl4mkumyvtvwmxzdq9fzzv0n4ljtgljp5cl2u655s" +
                "llru3ak3095tlxmn6l2pv6ufjz0m5jnzcrm"
        const val UA_ORCHARD_SAPLING =
            "u1u2nwj5k0vj3rlhu4les65z3hpj5hvrrtal6nfexq4nh3cw79dqzg0sskhysp2qc9uptrmcyd5lu5zrtc36vgd89vuyr8xrq92dusfmga" +
                "64a4x9ehpr7v0h8nvn83m5j40efakz9szuc2vp08aq2ra2x3ypn2apxhmlcdxrxwacct3e6f"
        const val UA_ORCHARD =
            "u1slqj8czntzrta99ttue9dt6v7xlsfpcg2fyr2ege088w6vzte9x7vk2368qm4yt7z7cfw9xa2lq0z5a92fjfuf7xue62r9wumul6udng"
        const val UA_ORCHARD_SAPLING_TRANSPARENT =
            "u19t839272r2jaadkp2zglqjc44hfgc6akls8vdwcf6c7e8xltqsr73fg78vlvz9pt23edl8hevc3k4y5s38r9t346utn5wrljttnzt2k7" +
                "jrv9ldqm23e44s3elvmp9n6lh659pf7h9nj7hgfn60gs2f2u8tt6sx5kv4qgk3uyt0zgtrcdfndlxtkgan6fjqk906ucjmx9kmvj2ly" +
                "l4u4"
    }
}
