package io.horizontalsystems.walletkit.core.address

import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.managers.EvmBlockchainManager
import io.horizontalsystems.walletkit.core.managers.SpamManager
import io.horizontalsystems.walletkit.entities.Address

interface AddressChecker {
    suspend fun isClear(address: Address, token: Token): Boolean
    fun supports(token: Token): Boolean
}

class PhishingAddressChecker(
    private val spamManager: SpamManager
) : AddressChecker {

    override suspend fun isClear(address: Address, token: Token): Boolean {
        val spamTransaction = spamManager.findSpamByAddress(address.hex, token.blockchainType)
        return spamTransaction == null
    }

    override fun supports(token: Token): Boolean = supports(token.blockchainType)

    companion object {
        private val supportedBlockchainTypes = EvmBlockchainManager.blockchainTypes + listOf(
            BlockchainType.Tron,
            BlockchainType.Stellar,
            BlockchainType.Xrp,
            BlockchainType.Near,
            BlockchainType.Solana,
        )

        fun supports(blockchainType: BlockchainType): Boolean = blockchainType in supportedBlockchainTypes
    }
}
