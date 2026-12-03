package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.MoneroSendAll
import io.horizontalsystems.walletkit.core.adapters.MoneroAdapter
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.CoinValue
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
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

    // The whole balance as the wallet would send it. wallet2 prices a fee estimate as a
    // one-input transfer, so "balance minus estimated fee" does not fit once the balance
    // is spread over several outputs; the transfer of everything is built instead, and sent
    // as a sweep, which works out its own fee.
    private var sendAll: MoneroSendAll? = null

    // Set while the transfer is the one sendAll describes: it goes out as a sweep
    private var sweep = false

    // Sending everything, the confirmation lowers the amount to this and submits it again
    override fun maxSendableAmount(): BigDecimal? = sendAll?.amount

    override fun start(coroutineScope: CoroutineScope) = Unit

    override suspend fun setSendTransactionData(data: SendTransactionData) {
        check(data is SendTransactionData.Monero)

        sendData = data
        fee = null
        sweep = false

        // With coin control only the chosen outputs can fund the transaction.
        val available = data.selectedOutputs?.sumOf { it.amount } ?: adapter.balanceData.available
        val selectedKeyImages = data.selectedOutputs?.map { it.keyImage }
        val previousSendAll = sendAll

        when {
            data.amount.compareTo(available) == 0 -> {
                val estimate = adapter.estimateSendAll(data.address, data.memo, selectedKeyImages)
                sendAll = estimate
                fee = estimate.fee
            }

            previousSendAll != null && data.amount.compareTo(previousSendAll.amount) == 0 -> {
                sweep = true
                fee = previousSendAll.fee
            }

            else -> {
                sendAll = null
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
        val txHash = if (sweep) {
            adapter.sendAll(data.address, data.memo, selectedKeyImages)
        } else {
            adapter.send(data.amount, data.address, data.memo, selectedKeyImages)
        }
        return SendTransactionResult.Monero(txHash = txHash)
    }

    override fun createState() = SendTransactionServiceState(
        uuid = uuid,
        networkFee = fee?.let {
            getAmountData(CoinValue(feeToken, it))
        },
        cautions = cautions,
        sendable = sendData != null && fee != null && cautions.none { it.type == CautionViewItem.Type.Error },
        loading = sendData == null || fee == null,
        fields = listOf(),
    )
}
