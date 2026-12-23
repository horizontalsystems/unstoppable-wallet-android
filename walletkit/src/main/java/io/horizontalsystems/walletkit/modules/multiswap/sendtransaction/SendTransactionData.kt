package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import io.horizontalsystems.bitcoincore.storage.UnspentOutputInfo
import io.horizontalsystems.bitcoincore.core.IPluginData
import io.horizontalsystems.walletkit.core.MoneroUnspentOutput
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.walletkit.entities.TransactionDataSortMode
import org.json.JSONObject
import java.math.BigDecimal

sealed class SendTransactionData {
    data class Evm(
        val transactionData: EvmTransactionData,
        val gasLimit: Long?,
    ): SendTransactionData()

    data class Btc(
        val address: String,
        val memo: String?,
        val amount: BigDecimal,
        val recommendedGasRate: Int?,
        val minimumSendAmount: Int?,
        val changeToFirstInput: Boolean,
        val utxoFilters: UtxoFilters,
        // Caller-chosen coin control and transaction shaping (private send carries the send
        // screen's settings through these). Null/false leave the service's defaults.
        val unspentOutputs: List<UnspentOutputInfo>? = null,
        val transactionSorting: TransactionDataSortMode? = null,
        val rbfEnabled: Boolean = false,
        val pluginData: Map<Byte, IPluginData>? = null,
    ) : SendTransactionData()

    sealed class Tron : SendTransactionData() {
        /** TRC20 approve/revoke: rebuilt into a TriggerSmartContract by the Tron send service. Null amount = unlimited, zero = revoke. */
        data class Trc20Approve(val spenderAddress: String, val amount: BigDecimal?) : Tron()
        /** Raw server-built transaction JSON (TronGrid createtransaction shape), parsed by the Tron send service. */
        data class WithCreateTransaction(val rawTransaction: String) : Tron()
        data class Simple(val address: String, val amount: BigDecimal) : Tron()
    }

    sealed class Solana : SendTransactionData() {
        data class WithRawTransaction(val rawTransaction: ByteArray) : Solana() {
            override fun equals(other: Any?): Boolean {
                if (this === other) return true
                if (other !is WithRawTransaction) return false

                return rawTransaction.contentEquals(other.rawTransaction)
            }

            override fun hashCode() = rawTransaction.contentHashCode()
        }
        data class Simple(val address: String, val amount: BigDecimal) : Solana()
    }

    sealed class Stellar : SendTransactionData() {
        data class Regular(
            val address: String,
            val memo: String,
            val amount: BigDecimal
        ) : Stellar()

        data class WithTransactionEnvelope(val transactionEnvelope: String) : Stellar()
    }

    sealed class Ton : SendTransactionData() {
        data class Regular(
            val address: String,
            val amount: BigDecimal,
            val memo: String?
        ) : Ton()

        data class SendRequest(val requestJson: JSONObject) : Ton()
    }

    sealed class Zcash : SendTransactionData() {
        data class Regular(
            val address: String,
            val amount: BigDecimal,
            val memo: String,
            // Whether the transfer may spend funds of the wallet's post-quantum address, which
            // makes its amount and that address public. Only the send form allows it, where the
            // confirmation warns the user; a swap or another deposit to a provider is refused.
            val postQuantumSpendAllowed: Boolean = false,
        ) : Zcash()

        data class ShieldedMemo(
            val address: String,
            val amount: BigDecimal,
            val memo: String,
            val memoShieldedAddress: String,
        ) : Zcash()
    }

    sealed class Thorchain : SendTransactionData() {
        // MsgDeposit to the protocol (no inbound address), used by THORChain itself
        data class Deposit(
            val asset: String,
            val amount: BigDecimal,
            val memo: String,
        ) : Thorchain()

        // MsgSend to an inbound vault address, used by protocols with a THORChain inbound (e.g. Maya)
        data class Send(
            val address: String,
            val amount: BigDecimal,
            val memo: String,
        ) : Thorchain()
    }

    /**
     * An XRP Payment. The counterparty's crediting identifier rides in [destinationTag] — a
     * separate 32-bit unsigned field of the transaction — not in a memo, which is why this
     * shape carries a tag and no memo string.
     */
    data class Xrp(
        val address: String,
        val amount: BigDecimal,
        val destinationTag: Long?,
    ) : SendTransactionData()

    /**
     * A NEAR transfer: native NEAR, or a NEP-141 token when the token is not native. [memo] is
     * the NEP-141 `ft_transfer` memo; a native NEAR transfer has no memo field.
     */
    data class Near(
        val address: String,
        val amount: BigDecimal,
        val memo: String?,
    ) : SendTransactionData()

    data class Monero(
        val address: String,
        val amount: BigDecimal,
        val memo: String?,
        /** The outputs to spend, or null for the wallet's own selection. */
        val selectedOutputs: List<MoneroUnspentOutput>? = null,
    ) : SendTransactionData()

    data class Zano(
        val address: String,
        val amount: BigDecimal,
        val memo: String?,
    ) : SendTransactionData()

}

/** Kit-free projection of ethereum-kit's TransactionData. */
data class EvmTransactionData(
    val to: String,
    val value: java.math.BigInteger,
    val input: ByteArray,
)
