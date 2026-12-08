package io.horizontalsystems.walletkit.core.chain

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OwnWalletAddressTest {

    private val ethereum = Token(
        Coin("ethereum", "Ethereum", "ETH"),
        Blockchain(BlockchainType.Ethereum, "Ethereum", null),
        TokenType.Native,
        18,
    )
    private val solana = Token(
        Coin("solana", "Solana", "SOL"),
        Blockchain(BlockchainType.Solana, "Solana", null),
        TokenType.Native,
        9,
    )

    private fun account(type: AccountType) = Account("id", "Wallet", type, AccountOrigin.Restored, 0)

    private class SwapOnlyPlugin : ChainPlugin {
        override val blockchainType = BlockchainType.Ethereum
        override fun clearAccountData(accountId: String) = Unit
        override suspend fun swapDestinationAddress(account: Account, token: Token): String? = "swap"
    }

    @Test
    fun swapDestinationIsOfferedWhenTheChainNamesNoOther() = runBlocking {
        val mnemonic = account(AccountType.Mnemonic(listOf("word"), ""))

        assertEquals("swap", SwapOnlyPlugin().ownWalletAddress(mnemonic, ethereum))
    }

    @Test
    fun watchOnlyWalletOffersTheAddressItWatches() = runBlocking {
        val watch = account(AccountType.EvmAddress("0x1"))

        assertEquals("0x1", SwapOnlyPlugin().ownWalletAddress(watch, ethereum))
    }

    @Test
    fun walletThatCannotHoldTheTokenIsNotAskedForAnAddress() = runBlocking {
        val litecoinWatch = account(
            AccountType.BitcoinAddress("ltc1address", BlockchainType.Litecoin, TokenType.Native)
        )
        val bitcoin = Token(
            Coin("bitcoin", "Bitcoin", "BTC"),
            Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
            TokenType.Native,
            8,
        )

        assertNull(SwapOnlyPlugin().ownWalletAddress(litecoinWatch, bitcoin))
    }

    @Test
    fun watchedAddressIsOfferedWhateverDerivationTheTokenUses() = runBlocking {
        val bip44Watch = account(
            AccountType.BitcoinAddress("1address", BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip44))
        )
        val bip84Bitcoin = Token(
            Coin("bitcoin", "Bitcoin", "BTC"),
            Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
            TokenType.Derived(TokenType.Derivation.Bip84),
            8,
        )

        assertEquals("1address", SwapOnlyPlugin().ownWalletAddress(bip44Watch, bip84Bitcoin))
    }

    @Test
    fun watchedAddressOfAnotherBlockchainIsNotOffered() {
        assertNull(AccountType.EvmAddress("0x1").watchedAddress(solana))
    }

    @Test
    fun viewingKeyIsNotAnAddress() {
        val zcash = Token(
            Coin("zcash", "Zcash", "ZEC"),
            Blockchain(BlockchainType.Zcash, "Zcash", null),
            TokenType.Native,
            8,
        )

        assertNull(AccountType.ZcashViewingKey("uview1", 0).watchedAddress(zcash))
    }
}
