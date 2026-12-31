package io.horizontalsystems.walletkit.modules.opencryptopay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.horizontalsystems.bitcoincore.storage.UtxoFilters
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.WatchAccountException
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.storage.OcpPaymentDao
import io.horizontalsystems.walletkit.entities.OcpPaymentRecord
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataField
import io.horizontalsystems.walletkit.modules.send.SendDeliveryGuard
import io.horizontalsystems.walletkit.modules.send.SendModule
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionData
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionResult
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.ISignOnlySendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceFactory
import io.horizontalsystems.walletkit.modules.sendevmtransaction.SectionViewItem
import io.horizontalsystems.walletkit.modules.sendevmtransaction.ValueType
import io.horizontalsystems.walletkit.modules.sendevmtransaction.ViewItem
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.time.Instant

class OpenCryptoPayConfirmationViewModel(
    val wallet: Wallet,
    private val callbackUrl: String,
    private val quoteId: String,
    private val paymentId: String,
    private val method: String,
    private val asset: String,
    private val assetAmount: String,
    private val merchant: String?,
    private val expirationIso: String,
    private val minFee: Double?,
    private val ocpPaymentDao: OcpPaymentDao,
) : ViewModelUiState<OpenCryptoPayConfirmationUiState>() {

    val sendTransactionService = SendTransactionServiceFactory.create(wallet.token)

    // The wallet is captured when the payment opens and never re-read, so by now it can be one
    // that cannot sign, or one the user has switched away from. Either way this payment must
    // not go out: the provider is not asked for transaction details and Pay stays disabled.
    private val payingWalletUnusable: Boolean
        get() = wallet.account.isWatchAccount ||
                App.accountManager.activeAccount?.id != wallet.account.id

    private var initialLoading = true
    private var apiLoading = true
    private var fetchError: CautionViewItem? = null
    private var sendTransactionState = sendTransactionService.stateFlow.value
    private var secondsUntilExpiry: Int? = null
    private var countdownJob: Job? = null
    private var address: String = ""
    private var amount: BigDecimal = BigDecimal.ZERO
    private var proofUrl: String = ""
    private var sectionViewItems: List<SectionViewItem> = emptyList()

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
            if (payingWalletUnusable) {
                fetchError = CautionViewItem(
                    title = Translator.getString(R.string.Error),
                    text = Translator.getString(R.string.Hud_Text_ChangeWallet),
                    type = CautionViewItem.Type.Error,
                )
                apiLoading = false
                updateInitialLoading()
                emitState()
                return@launch
            }

            try {
                val (resolvedAddress, resolvedProofUrl) = fetchOcpTransactionDetails(callbackUrl, quoteId, paymentId, method, asset)
                address = resolvedAddress
                proofUrl = resolvedProofUrl
                amount = assetAmount.toBigDecimalOrNull() ?: BigDecimal.ZERO
                sectionViewItems = buildSectionViewItems()
                sendTransactionService.setSendTransactionData(buildSendData())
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
        sendTransactionService.clear()
        super.onCleared()
    }

    /**
     * Pays and records the payment. A payment that fails after it may have gone out ends in one
     * of two ways: it is found on the chain and recorded as sent, or a
     * `DepositMaybeSentException` is thrown and the screen keeps a caution under which nothing
     * is paid again.
     */
    suspend fun pay() {
        // This screen signs with the wallet it captured, so paying after the active account
        // moved on would spend from a wallet the user is no longer looking at.
        if (payingWalletUnusable) throw WatchAccountException()

        deliveryGuard.requireNothingMaybeSent()

        withContext(Dispatchers.IO) {
            if (wallet.token.blockchainType == BlockchainType.Bitcoin) {
                payThroughMerchant()
            } else {
                payFromWallet()
            }
        }
    }

    // The merchant broadcasts the signed transaction, so it has the proof already
    private suspend fun payThroughMerchant() {
        val txHash = deliveryGuard.hashOfPayment {
            val signed = (sendTransactionService as ISignOnlySendTransactionService).signTransaction()
            submitSignedOcpPayment(proofUrl, quoteId, method, signed.hex, signed.transactionHash)
            signed.transactionHash
        }
        record(txHash, proofSubmittedAt = System.currentTimeMillis())
    }

    private suspend fun payFromWallet() {
        val txHash = deliveryGuard.hashOfPayment { extractTxHash(sendTransactionService.sendTransaction()) }
        record(txHash, proofSubmittedAt = null)
    }

    // Not cut short when the screen is left: the payment is out, and without its record the
    // merchant is never told of it
    private suspend fun record(hash: String?, proofSubmittedAt: Long?) = withContext(NonCancellable) {
        val txHash = hash ?: throw Exception("Could not get transaction hash")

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
                proofSubmittedAt = proofSubmittedAt,
            )
        )
        if (proofSubmittedAt == null) OcpProofSubmissionWorker.enqueue(App.instance, txHash)
    }

    private fun extractTxHash(result: SendTransactionResult): String? = when (result) {
        is SendTransactionResult.Btc -> result.transactionRecord?.transactionHash
        is SendTransactionResult.Tron -> result.txHash
        is SendTransactionResult.Xrp -> result.txHash
        is SendTransactionResult.Near -> result.txHash
        is SendTransactionResult.Solana -> result.txHash
        is SendTransactionResult.Monero -> result.txHash
        is SendTransactionResult.Zano -> result.txHash
        is SendTransactionResult.Zcash -> result.transactionHash
        else -> null
    }

    private fun buildSendData(): SendTransactionData {
        return when (wallet.token.blockchainType) {
            BlockchainType.Bitcoin,
            BlockchainType.BitcoinCash,
            BlockchainType.ECash,
            BlockchainType.Litecoin,
            BlockchainType.Dash ->
                SendTransactionData.Btc(
                    address = address,
                    memo = null,
                    amount = amount,
                    recommendedGasRate = minFee?.let { kotlin.math.ceil(it).toInt() },
                    minimumSendAmount = null,
                    changeToFirstInput = false,
                    utxoFilters = UtxoFilters(),
                )

            BlockchainType.Solana -> SendTransactionData.Solana.Simple(address, amount)
            BlockchainType.Tron -> SendTransactionData.Tron.Simple(address, amount)
            BlockchainType.Xrp -> SendTransactionData.Xrp(address, amount, null)
            BlockchainType.Monero -> SendTransactionData.Monero(address, amount, null)
            BlockchainType.Zano -> SendTransactionData.Zano(address, amount, null)
            else -> throw IllegalStateException("Unsupported chain: ${wallet.token.blockchainType}")
        }
    }

    private fun buildSectionViewItems(): List<SectionViewItem> {
        val coin = wallet.token.coin
        val coinAmount = App.numberFormatter.formatCoinFull(amount, coin.code, wallet.token.decimals)
        val rate = App.marketKit.coinPrice(coin.uid, App.currencyManager.baseCurrency.code)
        val fiatAmount = rate?.let {
            App.numberFormatter.formatFiatFull(it.value * amount, App.currencyManager.baseCurrency.symbol)
        }
        return listOf(
            SectionViewItem(
                viewItems = listOf(
                    ViewItem.Amount(
                        fiatAmount = fiatAmount,
                        coinAmount = coinAmount,
                        type = ValueType.Outgoing,
                        token = wallet.token,
                    ),
                    ViewItem.Address(
                        title = Translator.getString(R.string.Send_Confirmation_To),
                        address = address,
                    )
                )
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
        private val merchant: String?,
        private val expirationIso: String,
        private val minFee: Double?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return OpenCryptoPayConfirmationViewModel(
                wallet, callbackUrl, quoteId, paymentId, method, asset, assetAmount, merchant, expirationIso, minFee, App.appDatabase.ocpPaymentDao()
            ) as T
        }
    }
}

data class OpenCryptoPayConfirmationUiState(
    val networkFee: SendModule.AmountData?,
    val cautions: List<CautionViewItem>,
    val payEnabled: Boolean,
    val transactionFields: List<DataField>,
    val sectionViewItems: List<SectionViewItem>,
    val initialLoading: Boolean,
    val merchant: String?,
    val url: String,
    val secondsUntilExpiry: Int?,
)
