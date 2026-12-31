package io.horizontalsystems.walletkit.modules.opencryptopay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.managers.EvmKitManagerRegistry
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ISendEthereumAdapter
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.ethereum.EvmCoinServiceFactory
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.storage.OcpPaymentDao
import io.horizontalsystems.walletkit.entities.OcpPaymentRecord
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionData
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceEvm
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataField
import io.horizontalsystems.walletkit.modules.send.SendDeliveryGuard
import io.horizontalsystems.walletkit.modules.send.SendModule
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover
import io.horizontalsystems.walletkit.modules.sendevmtransaction.SectionViewItem
import io.horizontalsystems.walletkit.modules.sendevmtransaction.SendEvmTransactionViewItemFactory
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.toEvmTransactionData

class OpenCryptoPayEvmConfirmationViewModel(
    private val sendEvmTransactionViewItemFactory: SendEvmTransactionViewItemFactory,
    val sendTransactionService: SendTransactionServiceEvm,
    private val ocpPaymentDao: OcpPaymentDao,
    private val wallet: Wallet,
    private val callbackUrl: String,
    private val quoteId: String,
    private val paymentId: String,
    private val method: String,
    private val asset: String,
    private val assetAmount: String,
    val blockchainType: BlockchainType,
    private val merchant: String?,
    private val expirationIso: String,
) : ViewModelUiState<OpenCryptoPayConfirmationUiState>() {

    private var initialLoading = true
    private var apiLoading = true
    private var fetchError: CautionViewItem? = null
    private var sendTransactionState = sendTransactionService.stateFlow.value
    private var secondsUntilExpiry: Int? = null
    private var countdownJob: Job? = null
    private var sectionViewItems: List<SectionViewItem> = emptyList()
    private var proofUrl: String = ""

    // Holds the caution of a payment that may be out. While it is set nothing is paid again: a
    // new press would sign another transaction, and both could be paid.
    private val deliveryGuard = SendDeliveryGuard(
        SendNodeFailover.forToken(wallet.token, ::ocpSubmissionError)
    ) { emitState() }

    init {
        viewModelScope.launch {
            sendTransactionService.stateFlow.collect { state ->
                sendTransactionState = state
                updateInitialLoading()
                emitState()
            }
        }
        sendTransactionService.start(viewModelScope)
        viewModelScope.launch {
            try {
                val (address, resolvedProofUrl) = fetchOcpTransactionDetails(callbackUrl, quoteId, paymentId, method, asset)
                proofUrl = resolvedProofUrl
                val amount = assetAmount.toBigDecimalOrNull() ?: BigDecimal.ZERO
                val adapter = App.adapterManager.getAdapterForWallet(wallet) as? ISendEthereumAdapter
                    ?: throw Exception("Ethereum adapter not found for ${wallet.token.coin.code}")
                val transactionData = adapter.getTransactionData(amount, Address(address))
                val decoration = sendTransactionService.decorate(transactionData)
                sectionViewItems = sendEvmTransactionViewItemFactory.getItems(transactionData, decoration)
                sendTransactionService.setSendTransactionData(SendTransactionData.Evm(transactionData.toEvmTransactionData(), null))
            } catch (e: Exception) {
                fetchError = CautionViewItem(
                    title = Translator.getString(R.string.Error),
                    text = e.message ?: Translator.getString(R.string.OpenCryptoPay_Error_LoadFailed),
                    type = CautionViewItem.Type.Error,
                )
            } finally {
                apiLoading = false
                updateInitialLoading()
                emitState()
            }
        }
        startCountdown()
    }

    private fun updateInitialLoading() {
        if (!apiLoading && !sendTransactionState.loading) {
            initialLoading = false
        }
    }

    override fun createState() = OpenCryptoPayConfirmationUiState(
        networkFee = sendTransactionState.networkFee,
        cautions = listOfNotNull(deliveryGuard.caution) +
                (fetchError?.let { listOf(it) } ?: sendTransactionState.cautions),
        payEnabled = fetchError == null && sendTransactionState.sendable && deliveryGuard.caution == null,
        transactionFields = sendTransactionState.fields,
        sectionViewItems = sectionViewItems,
        initialLoading = initialLoading,
        merchant = merchant,
        url = callbackUrl,
        secondsUntilExpiry = secondsUntilExpiry,
    )

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            while (true) {
                val now = Instant.now().epochSecond
                val expiry = try {
                    Instant.parse(expirationIso).epochSecond
                } catch (_: Exception) {
                    break
                }
                secondsUntilExpiry = maxOf(0, (expiry - now).toInt())
                emitState()
                if (secondsUntilExpiry == 0) break
                delay(1000)
            }
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        super.onCleared()
    }

    /**
     * Pays and records the payment. A payment that fails after it may have gone out ends in one
     * of two ways: it is found on the chain and recorded as sent, or a
     * `DepositMaybeSentException` is thrown and the screen keeps a caution under which nothing
     * is paid again.
     */
    suspend fun pay() {
        deliveryGuard.requireNothingMaybeSent()

        withContext(Dispatchers.IO) {
            // The merchant broadcasts the signed transaction, so it has the proof already
            val txHash = deliveryGuard.hashOfPayment {
                val signed = sendTransactionService.signTransaction()
                submitSignedOcpPayment(proofUrl, quoteId, method, signed.hex, signed.txHash)
                signed.txHash
            }
            // Not cut short when the screen is left: the payment is out
            withContext(NonCancellable) { record(checkNotNull(txHash)) }
        }
    }

    private suspend fun record(txHash: String) {
        ocpPaymentDao.insert(
            OcpPaymentRecord(
                txHash = txHash,
                paymentId = paymentId,
                quoteId = quoteId,
                proofUrl = proofUrl,
                method = method,
                merchant = merchant,
                expirationIso = expirationIso,
                createdAt = System.currentTimeMillis(),
                proofSubmittedAt = System.currentTimeMillis(),
            )
        )
    }

    class Factory(
        private val wallet: Wallet,
        private val callbackUrl: String,
        private val quoteId: String,
        private val paymentId: String,
        private val method: String,
        private val asset: String,
        private val assetAmount: String,
        private val blockchainType: BlockchainType,
        private val merchant: String?,
        private val expirationIso: String,
        private val minFee: Double?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val minGasPrice: GasPrice? = minFee?.let { fee ->
                val feeLong = kotlin.math.ceil(fee).toLong()
                if (EvmKitManagerRegistry.getChain(blockchainType).isEIP1559Supported) {
                    GasPrice.Eip1559(maxFeePerGas = feeLong, maxPriorityFeePerGas = 0)
                } else {
                    GasPrice.Legacy(feeLong)
                }
            }
            val sendTransactionService = SendTransactionServiceEvm(blockchainType, minGasPrice = minGasPrice)
            val feeToken = App.evmBlockchainManager.getBaseToken(blockchainType)!!
            val coinServiceFactory = EvmCoinServiceFactory(
                feeToken, App.marketKit, App.currencyManager, App.coinManager
            )
            val sendEvmTransactionViewItemFactory = SendEvmTransactionViewItemFactory(
                App.evmLabelManager, coinServiceFactory, App.contactsRepository, blockchainType
            )
            return OpenCryptoPayEvmConfirmationViewModel(
                sendEvmTransactionViewItemFactory,
                sendTransactionService,
                App.appDatabase.ocpPaymentDao(),
                wallet,
                callbackUrl,
                quoteId,
                paymentId,
                method,
                asset,
                assetAmount,
                blockchainType,
                merchant,
                expirationIso,
            ) as T
        }
    }
}

