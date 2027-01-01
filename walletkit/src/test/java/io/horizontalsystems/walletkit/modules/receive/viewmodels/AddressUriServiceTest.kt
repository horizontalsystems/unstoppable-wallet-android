package io.horizontalsystems.walletkit.modules.receive.viewmodels

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class AddressUriServiceTest {

    @Test
    fun cashToken_isReceivedWithoutAnAmount() {
        val service = service(TokenType.CashToken("aa".repeat(32)))
        service.setAddress("bitcoincash:z")
        service.setAmount(BigDecimal("12.34"))

        assertFalse(service.amountSupported)
        assertEquals("bitcoincash:z", service.stateFlow.value.uri)
    }

    @Test
    fun coin_isReceivedWithAnAmount() {
        assertTrue(service(TokenType.AddressTyped(TokenType.AddressType.Type145)).amountSupported)
    }

    private fun service(type: TokenType) = AddressUriService(
        Token(Coin("uid", "Name", "CODE"), Blockchain(BlockchainType.BitcoinCash, "Bitcoin Cash", null), type, 8)
    )
}
