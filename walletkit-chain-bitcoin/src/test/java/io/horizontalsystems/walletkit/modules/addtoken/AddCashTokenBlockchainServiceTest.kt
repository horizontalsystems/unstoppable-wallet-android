package io.horizontalsystems.walletkit.modules.addtoken

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class AddCashTokenBlockchainServiceTest {

    private val category = "905c7a59452f4d2bad9a5d4938dd1c3e08aa77148b34d42ec5d5b7e419216e70"
    private val query = TokenQuery(BlockchainType.BitcoinCash, TokenType.CashToken(category))
    private val blockchain = Blockchain(BlockchainType.BitcoinCash, "Bitcoin Cash", null)
    private val service = AddCashTokenBlockchainService(blockchain)

    @Test
    fun category_isValidWith64HexDigits() {
        assertTrue(service.isValid(category))
        assertTrue(service.isValid(" ${category.uppercase()}\n"))
        assertFalse(service.isValid(category.dropLast(1)))
        assertFalse(service.isValid(category + "0"))
        assertFalse(service.isValid(category.dropLast(1) + "g"))
        assertFalse(service.isValid(""))
    }

    @Test
    fun tokenQuery_hasTheCategoryInLowerCase() {
        assertEquals(query, service.tokenQuery(category.uppercase()))
        assertThrows(IllegalArgumentException::class.java) { service.tokenQuery("musd") }
    }

    @Test
    fun token_hasNameSymbolAndDecimals() {
        val token = token("""{"name": "Moria USD", "token": {"category": "$category", "symbol": "MUSD", "decimals": 6}}""")

        assertEquals("Moria USD", token.coin.name)
        assertEquals("MUSD", token.coin.code)
        assertEquals(6, token.decimals)
        assertEquals(TokenType.CashToken(category), token.type)
    }

    @Test
    fun token_takesTheSymbolWithoutName() {
        assertEquals("ABC", token("""{"token": {"symbol": "ABC"}}""").coin.name)
    }

    @Test
    fun decimals_areInTheLimitsOfTheRegistry() {
        assertEquals(0, token("""{"token": {"symbol": "ABC"}}""").decimals)
        assertEquals(0, token("""{"token": {"symbol": "ABC", "decimals": null}}""").decimals)
        assertEquals(0, token("""{"token": {"symbol": "ABC", "decimals": 0}}""").decimals)
        assertEquals(18, token("""{"token": {"symbol": "ABC", "decimals": 18}}""").decimals)

        listOf("-1", "19", "1.5", "\"x\"").forEach { decimals ->
            assertThrows(decimals, RuntimeException::class.java) {
                token("""{"token": {"symbol": "ABC", "decimals": $decimals}}""")
            }
        }
    }

    @Test
    fun token_needsASymbol() {
        listOf("{}", """{"name": "ABC"}""", """{"token": null}""", """{"token": {"symbol": " "}}""", """{"token": {"decimals": 2}}""").forEach {
            assertThrows(it, IllegalArgumentException::class.java) { token(it) }
        }
    }

    @Test
    fun texts_areCut() {
        val token = token("""{"name": "${"n".repeat(65)}", "token": {"symbol": "${"s".repeat(64)}"}}""")

        assertEquals(64, token.coin.name.length)
        assertEquals(64, token.coin.code.length)
    }

    @Test
    fun metadata_comesFromPaytaca() {
        assertEquals("MUSD", tokenFrom(paytaca = { metadata("MUSD") }, cauldron = { metadata("OTHER") }))
        assertEquals(listOf("https://bcmr.paytaca.com/api/tokens/$category/"), asked)
    }

    @Test
    fun metadata_comesFromCauldronWhenPaytacaFails() {
        listOf<() -> JsonObject>(
            { throw IOException("no connection") },
            { json("""{"category": "$category", "error": "no valid metadata found"}""") },
            { json("""{"token": {"category": "${"0".repeat(64)}", "symbol": "OTHER"}}""") },
        ).forEach { paytaca ->
            assertEquals("MUSD", tokenFrom(paytaca, cauldron = { metadata("MUSD") }))
            assertEquals("https://indexer.cauldron.quest/bcmr/token/$category", asked.last())
            assertEquals(2, asked.size)
        }
    }

    @Test
    fun token_isNotFoundWhenBothFail() {
        assertThrows(IOException::class.java) {
            tokenFrom(paytaca = { json("{}") }, cauldron = { throw IOException("no connection") })
        }
    }

    @Test
    fun cancelledSearch_doesNotAskCauldron() {
        assertThrows(CancellationException::class.java) {
            tokenFrom(paytaca = { throw CancellationException("new text") }, cauldron = { metadata("MUSD") })
        }
        assertEquals(1, asked.size)
    }

    private val asked = mutableListOf<String>()

    private fun tokenFrom(paytaca: () -> JsonObject, cauldron: () -> JsonObject): String = runBlocking {
        asked.clear()
        val service = AddCashTokenBlockchainService(blockchain) { url ->
            asked += url
            if ("paytaca" in url) paytaca() else cauldron()
        }
        service.token(category).coin.code
    }

    private fun metadata(symbol: String) = json("""{"token": {"symbol": "$symbol"}}""")

    private fun json(text: String) = JsonParser.parseString(text) as JsonObject

    private fun token(metadata: String) =
        AddCashTokenBlockchainService.token(blockchain, query, json(metadata))
}
