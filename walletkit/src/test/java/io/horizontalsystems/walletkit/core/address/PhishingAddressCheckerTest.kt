package io.horizontalsystems.walletkit.core.address

import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.managers.EvmBlockchainManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PhishingAddressCheckerTest {

    @Test
    fun supportsEveryEvmNetwork() {
        EvmBlockchainManager.blockchainTypes.forEach {
            assertTrue(it.uid, PhishingAddressChecker.supports(it))
        }
    }

    @Test
    fun supportsTronSolanaNearStellarAndXrp() {
        listOf(
            BlockchainType.Tron,
            BlockchainType.Solana,
            BlockchainType.Near,
            BlockchainType.Stellar,
            BlockchainType.Xrp,
        ).forEach {
            assertTrue(it.uid, PhishingAddressChecker.supports(it))
        }
    }

    @Test
    fun doesNotSupportOtherNetworks() {
        listOf(
            BlockchainType.Bitcoin,
            BlockchainType.Litecoin,
            BlockchainType.Zcash,
            BlockchainType.Monero,
            BlockchainType.Ton,
        ).forEach {
            assertFalse(it.uid, PhishingAddressChecker.supports(it))
        }
    }
}
