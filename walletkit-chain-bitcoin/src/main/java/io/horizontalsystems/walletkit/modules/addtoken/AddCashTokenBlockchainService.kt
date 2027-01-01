package io.horizontalsystems.walletkit.modules.addtoken

import com.google.gson.JsonObject
import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.core.customCoinUid
import io.horizontalsystems.walletkit.core.managers.APIClient
import kotlinx.coroutines.CancellationException
import retrofit2.http.GET
import retrofit2.http.Url

/**
 * Adds a CashToken by its category. The blockchain has only the amounts of a token. Its name, symbol and decimals are in
 * the metadata registry (BCMR) that the issuer publishes. The indexer of Paytaca serves these registries, and the one of
 * Cauldron is asked when Paytaca does not answer or does not know the token.
 */
class AddCashTokenBlockchainService(
    private val blockchain: Blockchain,
    private val metadata: suspend (url: String) -> JsonObject = { registry.metadata(it) },
) : AddTokenModule.IAddTokenBlockchainService {

    override fun isValid(reference: String) = parse(reference) != null

    override fun tokenQuery(reference: String): TokenQuery {
        val category = parse(reference) ?: throw IllegalArgumentException("Invalid token category")
        return TokenQuery(BlockchainType.BitcoinCash, TokenType.CashToken(category))
    }

    override suspend fun token(reference: String): Token {
        val tokenQuery = tokenQuery(reference)
        val category = (tokenQuery.tokenType as TokenType.CashToken).category

        return runCatching {
            token(blockchain, tokenQuery, metadata("$PAYTACA_URL$category/"))
        }.getOrElse { error ->
            if (error is CancellationException) throw error
            token(blockchain, tokenQuery, metadata("$CAULDRON_URL$category"))
        }
    }

    private fun parse(reference: String): String? =
        reference.trim().lowercase().takeIf { categoryRegex.matches(it) }

    private interface RegistryApi {
        @GET
        suspend fun metadata(@Url url: String): JsonObject
    }

    companion object {
        private const val PAYTACA_URL = "https://bcmr.paytaca.com/api/tokens/"
        private const val CAULDRON_URL = "https://indexer.cauldron.quest/bcmr/token/"
        private const val TIMEOUT = 10L // seconds, so that the second indexer does not wait for long
        private const val MAX_TEXT = 64
        private const val MAX_DECIMALS = 18 // the limit of the registry format
        private val categoryRegex = Regex("[0-9a-f]{64}")
        private val registry by lazy { APIClient.retrofit(PAYTACA_URL, TIMEOUT).create(RegistryApi::class.java) }

        internal fun token(blockchain: Blockchain, tokenQuery: TokenQuery, metadata: JsonObject): Token {
            val info = requireNotNull(metadata.get("token") as? JsonObject) { "${tokenQuery.id} has no token metadata" }
            val category = (tokenQuery.tokenType as TokenType.CashToken).category
            require(info.text("category")?.equals(category, ignoreCase = true) ?: true) { "${tokenQuery.id} got the metadata of another token" }
            val symbol = requireNotNull(info.text("symbol")) { "${tokenQuery.id} has no token symbol" }
            // The format allows to leave the decimals out for a token without any
            val decimals = info.get("decimals")?.takeIf { !it.isJsonNull }?.asBigDecimal?.intValueExact() ?: 0
            require(decimals in 0..MAX_DECIMALS) { "${tokenQuery.id} has invalid decimals" }

            return Token(
                coin = Coin(
                    uid = tokenQuery.customCoinUid,
                    name = metadata.text("name") ?: symbol,
                    code = symbol,
                    image = null,
                ),
                blockchain = blockchain,
                type = tokenQuery.tokenType,
                decimals = decimals,
            )
        }

        private fun JsonObject.text(name: String): String? =
            get(name)?.takeIf { it.isJsonPrimitive }?.asString?.trim()?.take(MAX_TEXT)?.takeIf { it.isNotEmpty() }
    }
}
