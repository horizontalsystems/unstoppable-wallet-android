package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.ext.convertZecToZatoshi
import cash.z.ecc.android.sdk.exception.TransactionEncoderException
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TransactionPool
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.LocalizedException
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.coinCodeWithNetwork
import io.horizontalsystems.walletkit.core.InsufficientBalance
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.entities.CoinValue
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import java.math.BigDecimal

class SendTransactionServiceZcash(
    private val adapter: ZcashAdapter,
    // Runs once the transaction is on its way: a swap, CrossPay or Private Send deposit ends
    // the operation whose refund address the chain plugin kept, so the next one names a new one.
    private val onSent: () -> Unit = {},
) : AbstractSendTransactionService(false, false) {
    override val sendTransactionSettingsFlow = MutableStateFlow(SendTransactionSettings.Zcash())

    private val feeToken = App.coinManager.getToken(TokenQuery(BlockchainType.Zcash, TokenType.Native))
        ?: throw IllegalArgumentException()

    private var proposal: Proposal? = null
    private var error: Throwable? = null
    private var fee: BigDecimal? = null
    private var maxSendable: BigDecimal? = null
    private var spendsPostQuantum = false
    private var postQuantumSpendTextRes = R.string.Send_Zcash_PostQuantumSpend_Warning

    // Only until a proposal succeeds: the fee of the full amount includes a change output that
    // the lowered amount does not need, so its own fee then gives the exact maximum.
    override fun maxSendableAmount(): BigDecimal? = maxSendable.takeIf { proposal == null }

    override fun start(coroutineScope: CoroutineScope) = Unit

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Zcash)

        val amount = when (data) {
            is SendTransactionData.Zcash.Regular -> data.amount
            is SendTransactionData.Zcash.ShieldedMemo -> data.amount
        }
        val outputs = when (data) {
            is SendTransactionData.Zcash.Regular -> {
                listOf(
                    ZcashAdapter.TransferOutput(
                        amount = data.amount,
                        address = data.address,
                        memo = data.memo
                    )
                )
            }

            is SendTransactionData.Zcash.ShieldedMemo -> {
                listOf(
                    ZcashAdapter.TransferOutput(
                        amount = data.amount,
                        address = data.address,
                        memo = ""
                    ),
                    ZcashAdapter.TransferOutput(
                        amount = BigDecimal.ZERO,
                        address = data.memoShieldedAddress,
                        memo = data.memo
                    )
                )
            }
        }

        val postQuantumSpendAllowed = (data as? SendTransactionData.Zcash.Regular)?.postQuantumSpendAllowed == true

        error = null
        proposal = null
        fee = null
        spendsPostQuantum = false
        try {
            val created = adapter.createProposal(outputs)
            // A transfer of a seed account draws from the transparent pool only when it takes
            // coins of the wallet's post-quantum address.
            val publicDraw = created.amountDrawnFrom(TransactionPool.TRANSPARENT).value
            when (postQuantumSpend(publicDraw, postQuantumSpendAllowed)) {
                PostQuantumSpend.Refused -> error = InsufficientBalance(feeToken.coinCodeWithNetwork)
                PostQuantumSpend.Warned, PostQuantumSpend.None -> {
                    proposal = created
                    fee = created.totalFeeRequired().convertZatoshiToZec(ZEC_DECIMALS)
                    spendsPostQuantum = publicDraw > 0
                    postQuantumSpendTextRes = postQuantumSpendTextRes(shieldedDraw(created))
                }
            }
        } catch (e: Throwable) {
            val message = messageChain(e)
            maxSendable = maxSendableZec(message, amount.convertZecToZatoshi().value)
            error = if (message.contains("Insufficient balance", ignoreCase = true)) {
                InsufficientBalance(feeToken.coinCodeWithNetwork)
            } else {
                proposalError(e)
            }
        }

        emitState()
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        val transactionHash = adapter.sendProposal(proposal!!)
        onSent()
        return SendTransactionResult.Zcash(transactionHash)
    }

    override fun createState() = SendTransactionServiceState(
        uuid = uuid,
        networkFee = fee?.let {
            getAmountData(CoinValue(feeToken, it))
        },
        cautions = listOfNotNull(
            error?.let { CautionViewItem.fromThrowable(it) },
            postQuantumSpendCaution().takeIf { spendsPostQuantum && error == null },
        ),
        sendable = proposal != null && error == null,
        loading = proposal == null && error == null,
        fields = listOf(),
    )


    private fun postQuantumSpendCaution() = CautionViewItem(
        title = Translator.getString(R.string.Send_Zcash_PostQuantumSpend_Title),
        text = Translator.getString(postQuantumSpendTextRes),
        type = CautionViewItem.Type.Warning,
    )

    private fun shieldedDraw(proposal: Proposal): Long =
        listOf(TransactionPool.SAPLING, TransactionPool.ORCHARD, TransactionPool.IRONWOOD)
            .sumOf { proposal.amountDrawnFrom(it).value }

    /** What a proposal that takes post-quantum coins means for the operation it is for. */
    enum class PostQuantumSpend { None, Warned, Refused }

    companion object {
        // The first form is the SDK's text up to 8.3.0, the second the one from 9.0.0.
        private val insufficientFunds = Regex(
            """Insufficient balance \((?:have|available) (\d+), (?:need|required) (\d+)(?: including fee)?\)"""
        )

        private const val CAUSE_DEPTH = 10

        // One zatoshi is the eighth decimal of a ZEC. The SDK's conversion rounds to six unless
        // told otherwise, which is for display only.
        private const val ZEC_DECIMALS = 8

        /**
         * A payment that takes post-quantum coins makes its amount and the wallet's
         * post-quantum address public. A send may, with a warning on its confirmation; a swap
         * or another deposit to a provider has no place for the warning and is refused.
         */
        /**
         * The warning's message: a send that also takes shielded funds spends post-quantum
         * coins for a part of it only, and says so.
         */
        fun postQuantumSpendTextRes(shieldedDrawZatoshi: Long): Int =
            if (shieldedDrawZatoshi > 0) {
                R.string.Send_Zcash_PostQuantumSpend_PartWarning
            } else {
                R.string.Send_Zcash_PostQuantumSpend_Warning
            }

        fun postQuantumSpend(publicDrawZatoshi: Long, allowed: Boolean): PostQuantumSpend = when {
            publicDrawZatoshi <= 0 -> PostQuantumSpend.None
            allowed -> PostQuantumSpend.Warned
            else -> PostQuantumSpend.Refused
        }

        /**
         * The messages of [error] and its causes. From 9.0.0 the SDK wraps the Rust core's
         * refusal in a typed exception, so the text the wallet reads is no longer the first one.
         */
        fun messageChain(error: Throwable): String =
            generateSequence(error) { it.cause }
                .take(CAUSE_DEPTH)
                .mapNotNull { it.message }
                .joinToString(": ")

        /**
         * [error] of a proposal as the form shows it. The refusals that have a text of ours
         * get it; a proposal too large for one transaction keeps the SDK's own message, which
         * says so in English.
         */
        fun proposalError(error: Throwable): Throwable = when (error) {
            is TransactionEncoderException.ProposalUnsupportedRecipientException ->
                LocalizedException(R.string.Send_Address_Error_InvalidAddress)

            is TransactionEncoderException.ProposalInvalidAmountException ->
                LocalizedException(R.string.Send_Error_MinimumAmount_Title)

            else -> error
        }

        /**
         * What a transfer of [amount] zatoshi the wallet cannot fund could be lowered to, or null.
         * The SDK prices only a transfer it can fund, so sending the whole balance leaves no fee
         * to take out of it; its error names what the wallet has and what the transfer needs,
         * fee included.
         */
        fun maxSendableZatoshi(message: String?, amount: Long): Long? {
            val match = insufficientFunds.find(message ?: return null) ?: return null
            val have = match.groupValues[1].toLongOrNull() ?: return null
            val need = match.groupValues[2].toLongOrNull() ?: return null
            val fee = need - amount
            if (fee <= 0) return null
            return (have - fee).takeIf { it > 0 }
        }

        /**
         * [maxSendableZatoshi] in ZEC, to the zatoshi. An amount rounded up is more than the
         * wallet has, and one rounded down leaves a change too small for the SDK to create, so
         * either way the lowered amount would be refused as well.
         */
        fun maxSendableZec(message: String?, amount: Long): BigDecimal? =
            maxSendableZatoshi(message, amount)?.let { Zatoshi(it).convertZatoshiToZec(ZEC_DECIMALS) }
    }
}
