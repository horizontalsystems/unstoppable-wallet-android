package io.horizontalsystems.walletkit.modules.crosspay

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossPayTokenRulesTest {

    private fun bitcoin(derivation: TokenType.Derivation) = Token(
        Coin("bitcoin", "Bitcoin", "BTC"),
        Blockchain(BlockchainType.Bitcoin, "Bitcoin", null),
        TokenType.Derived(derivation),
        8,
    )

    private val ethereumChain = Blockchain(BlockchainType.Ethereum, "Ethereum", null)
    private val ether = Token(Coin("ethereum", "Ethereum", "ETH"), ethereumChain, TokenType.Native, 18)
    private val tether = Token(
        Coin("tether", "Tether", "USDT"),
        ethereumChain,
        TokenType.Eip20("0xdac17f958d2ee523a2206206994597c13d831ec7"),
        6,
    )

    private val bip84 = bitcoin(TokenType.Derivation.Bip84)
    private val bip49 = bitcoin(TokenType.Derivation.Bip49)

    @Test
    fun `a token the user holds is used as it is`() {
        assertEquals(bip84, heldVariant(bip84, listOf(bip49, bip84)))
    }

    @Test
    fun `another derivation of the coin the user holds replaces the canonical one`() {
        assertEquals(bip49, heldVariant(bip84, listOf(ether, bip49)))
    }

    @Test
    fun `a token the user holds no variant of is kept`() {
        assertEquals(bip84, heldVariant(bip84, listOf(ether)))
        assertEquals(tether, heldVariant(tether, listOf(ether)))
    }

    @Test
    fun `the recipient stays only while the token to buy does`() {
        assertTrue(keepsRecipient(ether, ether))
        assertFalse(keepsRecipient(ether, tether))
        assertFalse(keepsRecipient(ether, bip84))
        assertFalse(keepsRecipient(null, ether))
    }
}
