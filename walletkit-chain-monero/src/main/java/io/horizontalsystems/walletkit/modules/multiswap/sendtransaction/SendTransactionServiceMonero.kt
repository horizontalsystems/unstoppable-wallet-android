package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.LocalizedException
import io.horizontalsystems.walletkit.core.MoneroSendAll
import io.horizontalsystems.walletkit.core.adapters.MoneroAdapter
import io.horizontalsystems.walletkit.core.adapters.MoneroNotSentException
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.CoinValue
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.monerokit.SendResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import java.math.BigDecimal

class SendTransactionServiceMonero(
    private val adapter: MoneroAdapter
) : AbstractSendTransactionService(false, false) {
    override val sendTransactionSettingsFlow = MutableStateFlow(SendTransactionSettings.Monero())

    private val feeToken = App.coinManager.getToken(TokenQuery(BlockchainType.Monero, TokenType.Native))
        ?: throw IllegalArgumentException()

    private var sendData: SendTransactionData.Monero? = null
    private var fee: BigDecimal? = null
    private var cautions: List<CautionViewItem> = emptyList()

    // The whole balance as the wallet built and signed it. wallet2 prices a fee estimate as a
    // one-input transfer, so "balance minus estimated fee" does not fit once the balance is
    // spread over several outputs; the sweep is built instead, and the bytes whose amount and
    // fee the user saw are the ones broadcast.
    private var sendAll: MoneroSendAll? = null

    // What sendAll was built for. The sweep pays that address from those outputs, so it stands
    // only for a transfer with the same ones: a swap quote that names a new deposit address
    // with the same amount must not reach the old address.
    private var sendAllRequest: SweepRequest? = null

    // Set while the transfer is the one sendAll describes: it goes out as a sweep
    private var sweep = false

    // Set when a sweep was built again after the wallet dropped the one shown, for another
    // amount, until the confirmation submits that amount. Until then the transfer is not the
    // one shown and nothing is sent: an ordinary transfer would pay a fee other than the one
    // shown.
    private var renewedSweepPending = false

    // Sending everything, the confirmation lowers the amount to this and submits it again
    override fun maxSendableAmount(): BigDecimal? = sendAll?.amount

    override fun start(coroutineScope: CoroutineScope) = Unit

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Monero)

        sendData = data
        fee = null
        sweep = false
        renewedSweepPending = false

        // With coin control only the chosen outputs can fund the transaction.
        val available = data.selectedOutputs?.sumOf { it.amount } ?: adapter.balanceData.available
        val selectedKeyImages = data.selectedOutputs?.map { it.keyImage }
        val request = SweepRequest(data.address, data.memo, selectedKeyImages)
        val previousSendAll = sendAll?.takeIf { sendAllRequest == request }

        when {
            data.amount.compareTo(available) == 0 -> {
                val estimate = adapter.estimateSendAll(data.address, data.memo, selectedKeyImages)
                sendAll = estimate
                sendAllRequest = request
                fee = estimate.fee
            }

            previousSendAll != null && data.amount.compareTo(previousSendAll.amount) == 0 -> {
                sweep = true
                fee = previousSendAll.fee
            }

            else -> {
                sendAll = null
                sendAllRequest = null
                fee = adapter.estimateFee(data.amount, data.address, data.memo)
            }
        }

        val feeValue = fee ?: BigDecimal.ZERO
        cautions = if (!sweep && data.amount + feeValue > available) {
            listOf(
                CautionViewItem(
                    title = Translator.getString(R.string.EthereumTransaction_Error_InsufficientBalance_Title),
                    text = Translator.getString(R.string.Swap_ErrorInsufficientBalance),
                    type = CautionViewItem.Type.Error
                )
            )
        } else {
            emptyList()
        }

        emitState()
    }

    override suspend fun sendTransaction(mevProtectionEnabled: Boolean): SendTransactionResult {
        checkBroadcastAllowed()
        val data = sendData!!
        val selectedKeyImages = data.selectedOutputs?.map { it.keyImage }
        // The confirmation has not caught up with a sweep built again: the user has not seen it
        if (renewedSweepPending) throw LocalizedException(R.string.Send_TransactionRebuilt_Description)
        val estimate = sendAll
        val txHash = if (sweep && estimate != null) {
            sendSweep(data, estimate, selectedKeyImages)
        } else {
            adapter.send(data.amount, data.address, data.memo, selectedKeyImages)
        }
        return SendTransactionResult.Monero(txHash = txHash)
    }

    // The wallet drops the sweep it kept once it builds another transfer, or is opened again.
    // Then nothing is sent: a new sweep is built and shown, and the user sends again after a
    // look at it, since its amount and fee may differ.
    private suspend fun sendSweep(
        data: SendTransactionData.Monero,
        estimate: MoneroSendAll,
        selectedKeyImages: List<String>?
    ): String = try {
        estimate.send(data.memo)
    } catch (e: MoneroNotSentException) {
        if (e.reason != SendResult.Reason.EstimateExpired) throw e

        val renewed = adapter.estimateSendAll(data.address, data.memo, selectedKeyImages)
        sendAll = renewed
        fee = renewed.fee
        // A different amount is submitted again by the confirmation, which sweeps it then
        sweep = data.amount.compareTo(renewed.amount) == 0
        renewedSweepPending = !sweep
        emitState()
        throw LocalizedException(R.string.Send_TransactionRebuilt_Description)
    }

    override fun createState() = SendTransactionServiceState(
        uuid = uuid,
        networkFee = fee?.let {
            getAmountData(CoinValue(feeToken, it))
        },
        cautions = cautions,
        sendable = sendData != null && fee != null && cautions.none { it.type == CautionViewItem.Type.Error } &&
            !renewedSweepPending,
        loading = sendData == null || fee == null,
        fields = listOf(),
    )

    private data class SweepRequest(
        val address: String,
        val memo: String?,
        val selectedKeyImages: List<String>?,
    )
}
