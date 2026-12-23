package io.horizontalsystems.bankwallet

import androidx.test.ext.junit.runners.AndroidJUnit4
import cash.z.ecc.android.sdk.internal.jni.RustBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What the wallet asks of the Zcash SDK's Rust core for NU8, checked through the real native
 * library: the activation heights of ZIP 280 it carries.
 */
@RunWith(AndroidJUnit4::class)
class ZcashNu8BridgeTest {

    @Test
    fun nu8ActivatesAtTheZip280Heights() = runBlocking {
        RustBackend.loadLibrary()

        assertEquals(NU7, RustBackend.consensusBranchIdForHeight(MAINNET_NU8 - 1, MAINNET))
        assertEquals(NU8, RustBackend.consensusBranchIdForHeight(MAINNET_NU8, MAINNET))
        assertEquals(NU8, RustBackend.consensusBranchIdForHeight(MAINNET_NU8 + 1, MAINNET))

        assertEquals(NU7, RustBackend.consensusBranchIdForHeight(TESTNET_NU8 - 1, TESTNET))
        assertEquals(NU8, RustBackend.consensusBranchIdForHeight(TESTNET_NU8, TESTNET))
        assertEquals(NU8, RustBackend.consensusBranchIdForHeight(TESTNET_NU8 + 1, TESTNET))
    }

    private companion object {
        const val TESTNET = 0
        const val MAINNET = 1
        const val NU7 = 0x77190ad9L
        const val NU8 = 0x42e13092L
        const val TESTNET_NU8 = 4_726_000L
        const val MAINNET_NU8 = 3_685_000L
    }
}
