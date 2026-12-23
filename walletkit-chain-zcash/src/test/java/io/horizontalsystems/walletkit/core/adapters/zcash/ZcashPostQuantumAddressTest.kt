package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.model.QuantumSafeConditions
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ZcashPostQuantumAddressTest {

    private val standing = "u1standing"
    private val postQuantum = "u1postquantum"

    private fun conditions(seedAccount: Boolean = true, upgradeActive: Boolean = true) =
        QuantumSafeConditions(isSeedAccount = seedAccount, isUpgradeActive = upgradeActive)

    @Test
    fun aSeedWalletAfterTheUpgradeIsOfferedTheAddress() {
        assertTrue(ZcashPostQuantumAddress.offered(isSeedWallet = true, conditions = conditions()))
    }

    @Test
    fun aViewingKeyWalletIsNotOfferedTheAddress() {
        assertFalse(ZcashPostQuantumAddress.offered(isSeedWallet = false, conditions = conditions()))
        // What the SDK itself reports for an account imported from a viewing key.
        assertFalse(
            ZcashPostQuantumAddress.offered(isSeedWallet = true, conditions = conditions(seedAccount = false))
        )
    }

    @Test
    fun theAddressIsNotOfferedBeforeTheUpgradeIsActive() {
        // Also the answer of a wallet that has not scanned yet.
        assertFalse(
            ZcashPostQuantumAddress.offered(isSeedWallet = true, conditions = conditions(upgradeActive = false))
        )
    }

    @Test
    fun theAddressIsNotOfferedWhenTheWalletCannotReportItsConditions() {
        assertFalse(ZcashPostQuantumAddress.offered(isSeedWallet = true, conditions = null))
    }

    @Test
    fun theStandingAddressIsTheWalletsOwn() {
        assertTrue(ZcashPostQuantumAddress.isOwn(standing, standing, postQuantum = null))
        assertTrue(ZcashPostQuantumAddress.isOwn(standing, standing, postQuantum))
    }

    @Test
    fun thePostQuantumAddressIsTheWalletsOwnOnceItIsKnown() {
        assertTrue(ZcashPostQuantumAddress.isOwn(postQuantum, standing, postQuantum))
        assertFalse(ZcashPostQuantumAddress.isOwn(postQuantum, standing, postQuantum = null))
    }

    @Test
    fun anotherAddressIsNotTheWalletsOwn() {
        assertFalse(ZcashPostQuantumAddress.isOwn("u1someoneelse", standing, postQuantum))
        assertFalse(ZcashPostQuantumAddress.isOwn("u1someoneelse", standing, postQuantum = null))
    }
}
