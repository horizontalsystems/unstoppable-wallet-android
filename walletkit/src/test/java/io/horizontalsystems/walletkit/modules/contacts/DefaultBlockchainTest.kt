package io.horizontalsystems.walletkit.modules.contacts

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.modules.contacts.viewmodel.defaultBlockchain
import org.junit.Assert.assertEquals
import org.junit.Test

class DefaultBlockchainTest {

    private val bitcoin = Blockchain(BlockchainType.Bitcoin, "Bitcoin", null)
    private val ethereum = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
    private val available = listOf(bitcoin, ethereum)

    @Test
    fun preferredBlockchainIsChosenWhenAvailable() {
        assertEquals(ethereum, defaultBlockchain(available, BlockchainType.Ethereum))
    }

    @Test
    fun firstBlockchainIsChosenWithoutAPreference() {
        assertEquals(bitcoin, defaultBlockchain(available, null))
    }

    @Test
    fun firstBlockchainIsChosenWhenThePreferredOneIsNotAvailable() {
        assertEquals(bitcoin, defaultBlockchain(available, BlockchainType.Monero))
    }
}
