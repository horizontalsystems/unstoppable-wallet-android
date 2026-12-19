package io.horizontalsystems.walletkit.entities

import io.horizontalsystems.walletkit.core.factories.uriScheme
import io.horizontalsystems.walletkit.core.managers.EvmBlockchainManager
import io.horizontalsystems.walletkit.core.supported
import io.horizontalsystems.walletkit.serializers.BigDecimalSerializer
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.serialization.Serializable
import java.math.BigDecimal

class AddressUri(
    val scheme: String,
) {
    var address: String = ""

    var parameters: MutableMap<Field, String> = mutableMapOf()
    var unhandledParameters: MutableMap<String, String> = mutableMapOf()

    inline fun <reified T> value(field: Field): T? {
        val value: Any? = when (T::class) {
            String::class -> parameters[field]
            BigDecimal::class -> parameters[field]?.toBigDecimalOrNull()
            Int::class -> parameters[field]?.toInt()
            else -> null
        }

        @Suppress("UNCHECKED_CAST")
        return value as? T
    }

    // A link can carry any number BigDecimal parses, such as 1e999999999, and arithmetic on
    // such a value overflows. An amount out of range is left out, as an unreadable one is.
    val amount: Amount?
        get() = supportedAmount(Field.Value)?.let { Amount.Points(it) }
            ?: (supportedAmount(Field.Amount) ?: supportedAmount(Field.TxAmount))?.let { Amount.Decimals(it) }

    private fun supportedAmount(field: Field): BigDecimal? =
        value<BigDecimal>(field)?.takeIf { isSupportedAmount(it) }

    // `memo` is set only for zcash links (ZIP-321), already decoded from base64url
    val memo: String?
        get() = value(Field.Memo) ?: value(Field.TxDescription)

    val label: String?
        get() = value(Field.Label)

    val message: String?
        get() = value(Field.Message)

    // The `value` field carries base units (wei, satoshi, lamports) — the token must be known
    // before it can be rendered, so conversion is deferred to where decimals are available.
    @Serializable
    sealed class Amount {
        abstract fun humanReadable(decimals: Int): BigDecimal

        @Serializable
        data class Points(@Serializable(with = BigDecimalSerializer::class) val value: BigDecimal) : Amount() {
            override fun humanReadable(decimals: Int): BigDecimal = value.movePointLeft(decimals).stripTrailingZeros()
        }

        @Serializable
        data class Decimals(@Serializable(with = BigDecimalSerializer::class) val value: BigDecimal) : Amount() {
            override fun humanReadable(decimals: Int): BigDecimal = value
        }
    }

    enum class Field(val value: String) {
        Amount("amount"),
        Value("value"),
        TxAmount("tx_amount"),
        TxDescription("tx_description"),
        Memo("memo"),
        Label("label"),
        Message("message"),
        BlockchainUid("blockchain_uid"),
        TokenUid("token_uid");

        companion object {
            fun amountField(blockchainType: BlockchainType): Field {
                return when {
                    blockchainType == BlockchainType.Monero -> {
                        TxAmount
                    }
                    else -> {
                        Amount
                    }
                }
            }
        }
    }

    companion object {
        // uint256, the widest amount any supported chain has, is 78 digits long.
        private const val MAX_AMOUNT_DIGITS = 78

        fun isSupportedAmount(amount: BigDecimal): Boolean {
            val integerDigits = amount.precision().toLong() - amount.scale()
            return amount.signum() >= 0 &&
                amount.scale() <= MAX_AMOUNT_DIGITS &&
                integerDigits <= MAX_AMOUNT_DIGITS
        }
    }

    val allowedBlockchainTypes: List<BlockchainType>?
        get() {
            val concreteUid: String? = value(Field.BlockchainUid)
            concreteUid?.let {
                return listOf(BlockchainType.fromUid(concreteUid))
            }

            val type: BlockchainType? = BlockchainType.supported.firstOrNull { it.uriScheme == scheme }
            type?.let {
                return if (EvmBlockchainManager.blockchainTypes.contains(type)) {
                    EvmBlockchainManager.blockchainTypes
                } else {
                    listOf(type)
                }
            }

            return null
        }
}

