package io.horizontalsystems.walletkit.modules.crosspay

import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.WatchAccountException
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.badge
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.managers.CurrencyManager
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.SwapRecord
import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailedException
import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailure
import io.horizontalsystems.walletkit.modules.multiswap.TimerService
import io.horizontalsystems.walletkit.modules.multiswap.UnpricedDeposit
import io.horizontalsystems.walletkit.modules.multiswap.checkSignable
import io.horizontalsystems.walletkit.modules.multiswap.unseenWarnings
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapOperation
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapRecordManager
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapStatus
import io.horizontalsystems.walletkit.modules.multiswap.providers.UnstoppableAPI
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.AbstractSendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionData
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionResult
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.FeePriority
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceFactory
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataField
import io.horizontalsystems.walletkit.modules.send.SendDeliveryGuard
import io.horizontalsystems.walletkit.modules.send.SendModule
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover
import io.horizontalsystems.walletkit.modules.xrate.XRateService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import kotlin.coroutines.cancellation.CancellationException
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SendChainSettings

/**
 * The confirmation step of a CrossPay payment: previews the exact-output route, then builds and
 * estimates the deposit transfer against the preview's stand-in address through the source
 * chain's own send-transaction service. This ViewModel never builds a transaction itself.
 *
 * The preview has no side effects, so it is silently re-requested every [QUOTE_LIFETIME_SECONDS]
 * and after a failed send. The order is created only when the user presses Send: the commit
 * names the real deposit address and attachment, the transfer is rebuilt for them, signed and
 * broadcast, and its hash is reported to the backend. A spent preview is never committed twice.
 */
class CrossPayConfirmViewModel(
    private val request: CrossPayRequest,
    /** The send screen's chain settings (coin control) the deposit must honour. */
    private val chainSettings: SendChainSettings?,
    private val manager: CrossPayManager,
    val sendTransactionService: AbstractSendTransactionService,
    currencyManager: CurrencyManager,
    private val timerService: TimerService,
    private val swapRecordManager: SwapRecordManager,
) : ViewModelUiState<CrossPayConfirmUiState>() {

    private val tokenIn = request.tokenIn
    private val tokenOut = request.tokenOut
    private val currency = currencyManager.baseCurrency

    // Same sources the per-chain confirmations use for the shared top section.
    // rateOut prices what the recipient gets; rateIn prices the deposit rows.
    val rateOut = XRateService(App.marketKit, currency).getRate(tokenOut.coin.uid)
    val rateIn = XRateService(App.marketKit, currency).getRate(tokenIn.coin.uid)
    val contact = App.contactsRepository
        .getContactsFiltered(tokenOut.blockchainType, addressQuery = request.recipient)
        .firstOrNull()

    // The preview on screen: what Send commits.
    private var preview: CrossPayPreview? = null
    // The deposit estimate against the stand-in address, re-fed on fee-settings changes.
    private var depositData: SendTransactionData? = null
    // Stands in for the send service's cautions while the preview has nothing to estimate: the
    // only check possible before the order exists is the deposit against the balance.
    private var unpricedCaution: CautionViewItem? = null
    // Warnings of a committed deposit that the screen had not shown, see unseenWarnings. They
    // stay on the screen, so the next press is made with them in view.
    @Volatile
    private var depositWarnings: List<CautionViewItem> = emptyList()
    private var error: Throwable? = null
    private var initialLoading = true
    private var sendTransactionState = sendTransactionService.stateFlow.value
    private var timerState = timerService.stateFlow.value

    // From the moment Send is pressed until the send ends, nothing may replace the preview or the
    // data the send service holds: a refresh landing in between would commit another preview, or
    // put the stand-in deposit back under a transfer about to be signed. Also rejects a second
    // concurrent send (double-tap) so the same deposit is never sent twice.
    @Volatile
    private var isSending = false

    // Holds the caution of a deposit that may be out. While it is set nothing sends, previews or
    // estimates again: a new press would create a second order and pay that one too.
    private val deliveryGuard = SendDeliveryGuard(SendNodeFailover.forToken(tokenIn)) { emitState() }

    // The preview a commit has consumed. It stays on screen until its replacement lands, and
    // Send stays closed for it meanwhile.
    private val spentPreview = CrossPaySpentPreview()

    // The in-flight preview. A new preview cancels the previous one so two responses never
    // interleave their `preview`/`depositData` writes.
    private var previewJob: Job? = null

    // The chain service and its sub-services are plain objects; their collectors and every
    // deposit fed to them run on this one confined thread so their state stays consistent.
    // It is an IO thread: signing and broadcasting block on it.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serviceDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val serviceScope = CoroutineScope(viewModelScope.coroutineContext + serviceDispatcher)

    init {
        viewModelScope.launch {
            sendTransactionService.stateFlow.collect {
                sendTransactionState = it
                if (preview != null) {
                    initialLoading = initialLoading && it.loading
                }
                emitState()
            }
        }

        viewModelScope.launch {
            // A fee-settings change re-estimates the SAME deposit. Guarded in the body (a
            // downstream throw would kill viewModelScope and freeze the screen; Flow.catch
            // only sees upstream failures) so the collector survives for later changes.
            sendTransactionService.sendTransactionSettingsFlow.collect {
                if (isSending || deliveryGuard.caution != null) return@collect
                val data = depositData ?: return@collect
                try {
                    withContext(serviceDispatcher) {
                        sendTransactionService.setSendTransactionData(data)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    error = e
                    emitState()
                }
            }
        }

        viewModelScope.launch {
            timerService.stateFlow.collect {
                timerState = it
                // The preview has no side effects, so an expired one is silently re-requested:
                // the deposit amount under the Send button is always one the server honours.
                if (it.timeout && !isSending) {
                    requestPreview()
                }
                emitState()
            }
        }

        sendTransactionService.start(serviceScope)

        requestPreview()
    }

    override fun createState(): CrossPayConfirmUiState {
        val preview = preview
        // With no stand-in there is no estimate to show, and the send service's state describes
        // whatever it was last fed, not this preview.
        val unpriced = preview != null && preview.stubDepositAddress == null
        val estimateCautions = if (unpriced) listOfNotNull(unpricedCaution) else sendTransactionState.cautions

        return CrossPayConfirmUiState(
            initialLoading = initialLoading,
            loading = !unpriced && sendTransactionState.loading,
            tokenIn = tokenIn,
            tokenOut = tokenOut,
            recipient = request.recipient,
            amountOut = preview?.amountOut ?: request.amountOut,
            depositAmount = preview?.depositAmount,
            reservedAmount = preview?.refundableBuffer?.takeIf { it > BigDecimal.ZERO },
            bufferUnknown = preview != null && preview.minSellAmount == null,
            estimatedTime = preview?.estimatedTime,
            currency = currency,
            networkFee = if (unpriced) null else sendTransactionState.networkFee,
            cautions = estimateCautions + unseenWarnings(shown = estimateCautions, rebuilt = depositWarnings),
            transactionFields = if (unpriced) emptyList() else sendTransactionState.fields,
            canSend = preview != null && error == null &&
                    (if (unpriced) unpricedCaution == null else sendTransactionState.sendable) &&
                    deliveryGuard.caution == null && !spentPreview.isSpent(preview),
            hasSettings = sendTransactionService.hasSettings,
            hasNonceSettings = sendTransactionService.hasNonceSettings,
            error = error,
            maybeSentCaution = deliveryGuard.caution,
        )
    }

    /**
     * The error screen's action: previews again from the just-opened state. The old preview and
     * deposit data are dropped first, so a stale preview can never sit under a live Send button.
     */
    fun refresh() {
        if (isSending || deliveryGuard.caution != null) return

        preview = null
        depositData = null
        initialLoading = true
        emitState()

        // `initialLoading` only clears when the service's StateFlow emits after the new preview
        // is set, and StateFlow drops a value equal to the current one. A re-estimate of a
        // like-for-like deposit (same amount, fee and fields) lands on an identical state, so
        // without a fresh uuid nothing is emitted and the screen spins forever.
        sendTransactionService.refreshUuid()

        requestPreview()
    }

    private fun requestPreview() {
        if (isSending || deliveryGuard.caution != null) return

        previewJob?.cancel()
        previewJob = viewModelScope.launch(serviceDispatcher) {
            try {
                error = null

                val activeAccount = App.accountManager.activeAccount
                if (activeAccount == null ||
                    activeAccount.isWatchAccount ||
                    activeAccount.id != request.accountId
                ) {
                    throw WatchAccountException()
                }

                val preview = manager.preview(request)

                ensureActive()

                // Decided before the preview is published, so the button never reads the new
                // preview against the previous preview's caution.
                unpricedCaution = if (preview.stubDepositAddress == null) {
                    UnpricedDeposit.caution(tokenIn, preview.depositAmount, UnpricedDeposit.availableBalance(tokenIn, chainSettings))
                } else {
                    null
                }

                this@CrossPayConfirmViewModel.preview = preview
                emitState()

                // Estimated against the stand-in with no attachment: the deposit address and its
                // attachment only exist after the commit, and send() rebuilds against them.
                val stubDepositAddress = preview.stubDepositAddress
                if (stubDepositAddress != null) {
                    val data = depositData(preview, preview.depositAmount, stubDepositAddress, attachment = null)
                    depositData = data
                    sendTransactionService.setSendTransactionData(data)
                } else {
                    // Nothing to estimate before the order names its address: the screen settles
                    // without a fee, which the service's state collector would otherwise signal.
                    depositData = null
                    initialLoading = false
                    emitState()
                }

                // CountDownTimer binds to the current thread's Looper, so the expiry timer
                // must start on Main — this coroutine runs on the service thread.
                withContext(Dispatchers.Main) {
                    timerService.start(QUOTE_LIFETIME_SECONDS)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                initialLoading = false
                error = e
                emitState()
            }
        }
    }

    // The deposit of [amount] to [address], with the coin control the user chose on the send
    // screen applied.
    private fun depositData(
        preview: CrossPayPreview,
        amount: BigDecimal,
        address: String,
        attachment: UnstoppableAPI.Response.Attachment?,
    ): SendTransactionData {
        val built = preview.provider.depositTransactionData(tokenIn, amount, address, attachment)
        return ChainRegistry[tokenIn.blockchainType]?.depositTransactionData(tokenIn, built, chainSettings) ?: built
    }

    override fun onCleared() {
        timerService.stop()
        sendTransactionService.clear()
    }

    /**
     * Creates the order for the preview on screen, builds the deposit for its address, signs and
     * broadcasts it, records the payment and reports the hash. A [SwapCommitFailedException] means
     * the order could not be created or its deposit could not be built: a fresh preview is already
     * being loaded, and the screen only shows the reason briefly.
     *
     * A send that fails after a node may have taken the deposit ends in one of two ways. Either
     * the deposit is found on the chain and the payment is recorded as sent, as if the send had
     * succeeded; or a `DepositMaybeSentException` is thrown, and the screen keeps a caution
     * under which nothing is sent again.
     */
    suspend fun send(): Unit = withContext(serviceDispatcher) {
        val preview = preview ?: throw CrossPayError.CommitFailed()
        // What the user pressed Send under. Read before the deposit is built: the on-screen
        // service may take it, and its cautions with it.
        val shownCautions = uiState.cautions

        synchronized(this@CrossPayConfirmViewModel) {
            deliveryGuard.requireNothingMaybeSent()
            spentPreview.requireFresh(preview)
            if (isSending) throw CrossPayError.CommitFailed()
            isSending = true
        }

        try {
            previewJob?.cancel()
            timerService.stop()

            val activeAccount = App.accountManager.activeAccount
            if (activeAccount == null ||
                activeAccount.isWatchAccount ||
                activeAccount.id != request.accountId
            ) {
                throw WatchAccountException()
            }

            // The only step with side effects. The token is spent either way, so a fresh preview
            // replaces the one on screen; the reason is surfaced by the caller.
            val order = try {
                manager.commit(preview)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                requote()
                throw SwapCommitFailedException(commitFailure(e), e)
            }

            // The order exists from here on. A deposit that cannot be built or sent leaves it to
            // lapse unfunded, and the screen re-previews so a retry never reuses it.
            val service = try {
                sendServiceFor(
                    depositData(preview, order.depositAmount, order.depositAddress, order.attachment),
                    shownCautions,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                requote()
                throw SwapCommitFailedException(SwapCommitFailure.Failed, e)
            }

            // Pre-saved before broadcasting so the record survives the app dying between the
            // two: the committed order is already real server-side, and tracking resolves it by
            // uuid alone even before a tx hash lands. A send that fails here may still have
            // reached the node, and the kits do not say which side of the broadcast an error
            // came from, so the record is never marked failed and no fresh preview is offered;
            // the spent token already forces one on the next press, through a notice.
            val recordId = swapRecordManager.save(swapRecord(order))

            // There is a hash too when the send failed and the deposit turned out to be delivered
            // all the same: the guard then gives the hash it was found by.
            val depositHash = deliveryGuard.hashOfPayment {
                try {
                    transactionHash(service.sendTransaction())
                } finally {
                    if (service !== sendTransactionService) service.clear()
                }
            }

            depositHash?.let { txHash ->
                swapRecordManager.updateTransactionHash(recordId, txHash)
                // Best-effort and off the critical path: funds have moved, so the screen must
                // not wait on the report, and tracking resolves the payment without it.
                App.swapSyncService.reportInboundTxHash(preview.provider, order.providerSwapId, txHash)
            }

            // The recipient is a wallet-external address worth suggesting next time —
            // on the DESTINATION chain, where they receive.
            App.recentAddressManager.setRecentAddress(
                io.horizontalsystems.walletkit.entities.Address(request.recipient),
                tokenOut.blockchainType,
            )
        } finally {
            synchronized(this@CrossPayConfirmViewModel) { isSending = false }
        }
    }

    // The preview on screen is spent or stale: load a new one, keeping the screen's numbers until
    // the fresh ones land.
    private fun requote() {
        synchronized(this) {
            // In one step with the send ending, so a press that gets in from here on is refused
            spentPreview.mark(preview)
            isSending = false
        }
        // The button goes by the published state, and the request below publishes nothing
        // until the server has answered.
        emitState()
        requestPreview()
    }

    /**
     * The service that signs the committed deposit. The on-screen one when it reflects new data as
     * soon as it is set; otherwise a fresh instance, so no state built for the stand-in can be
     * signed. The fee choices carry over; the estimate is redone for the real destination.
     *
     * A deposit with a warning that is not among [shownCautions] is not signed: the warning is
     * put on the screen and the order is left to lapse, as for a deposit that cannot be built.
     * The next press is made with the warning in view.
     */
    private suspend fun sendServiceFor(
        data: SendTransactionData,
        shownCautions: List<CautionViewItem>,
    ): AbstractSendTransactionService {
        val service = sendTransactionService.fresh()?.also { it.start(serviceScope) } ?: sendTransactionService
        try {
            service.setSendTransactionData(data)
            checkSignable(service.awaitSettled(), shownCautions) {
                depositWarnings = depositWarnings + it
                // Published now: the fresh preview that follows publishes nothing until the
                // server has answered, and the next press must be made with the warning shown.
                emitState()
            }
            return service
        } catch (e: Throwable) {
            if (service !== sendTransactionService) service.clear()
            throw e
        }
    }

    // What the notice says when the order could not be created: the server's discriminator when
    // it names one, a generic line otherwise.
    private fun commitFailure(error: Throwable): SwapCommitFailure = when (error) {
        CrossPayError.RateChanged -> SwapCommitFailure.RateChanged
        CrossPayError.PreviewExpired -> SwapCommitFailure.RefreshRequired
        else -> SwapCommitFailure.Failed
    }

    private fun swapRecord(order: CrossPayOrder) = SwapRecord(
        accountId = App.accountManager.activeAccount?.id ?: "",
        timestamp = System.currentTimeMillis(),
        providerId = order.providerId,
        providerName = order.providerName,
        tokenInUid = tokenIn.tokenQuery.id,
        tokenInCoinCode = tokenIn.coin.code,
        tokenInCoinUid = tokenIn.coin.uid,
        tokenInBadge = tokenIn.badge,
        tokenInBlockchainTypeUid = tokenIn.blockchainType.uid,
        tokenOutUid = tokenOut.tokenQuery.id,
        tokenOutCoinCode = tokenOut.coin.code,
        tokenOutCoinUid = tokenOut.coin.uid,
        tokenOutBadge = tokenOut.badge,
        tokenOutBlockchainTypeUid = tokenOut.blockchainType.uid,
        amountIn = order.depositAmount.toPlainString(),
        amountOut = order.amountOut.toPlainString(),
        amountOutMin = order.amountOut.toPlainString(),
        recipientAddress = order.request.recipient,
        customRecipientAddress = true,
        // Doubles as the refund address — the buffer refund lands here.
        sourceAddress = order.refundAddress,
        transactionHash = null,
        providerSwapId = order.providerSwapId,
        fromAsset = null,
        toAsset = null,
        depositAddress = order.depositAddress,
        status = SwapStatus.Depositing.name,
        operation = SwapOperation.CrossPay.name,
        estimatedTime = order.estimatedTime,
    )

    private fun transactionHash(result: SendTransactionResult): String? = when (result) {
        is SendTransactionResult.Evm -> result.transactionHash
        is SendTransactionResult.Btc -> result.transactionRecord?.transactionHash
        is SendTransactionResult.Zcash -> result.transactionHash
        is SendTransactionResult.Solana -> result.txHash
        is SendTransactionResult.Tron -> result.txHash
        is SendTransactionResult.Thorchain -> result.txHash
        is SendTransactionResult.Stellar -> result.txHash
        is SendTransactionResult.Xrp -> result.txHash
        is SendTransactionResult.Near -> result.txHash
        is SendTransactionResult.Monero -> result.txHash
        is SendTransactionResult.Zano -> result.txHash
        SendTransactionResult.Ton -> null
    }

    companion object {
        // How long a preview is shown before it is silently re-requested. The preview has no
        // side effects, so a refresh costs nothing; the order is created only on Send.
        const val QUOTE_LIFETIME_SECONDS = 15L

        fun init(
            request: CrossPayRequest,
            chainSettings: SendChainSettings?,
        ): CreationExtras.() -> CrossPayConfirmViewModel = {
            CrossPayConfirmViewModel(
                request = request,
                chainSettings = chainSettings,
                manager = CrossPayManager(),
                sendTransactionService = SendTransactionServiceFactory.create(request.tokenIn, FeePriority.Priority),
                currencyManager = App.currencyManager,
                timerService = TimerService(),
                swapRecordManager = App.swapRecordManager,
            )
        }
    }
}

data class CrossPayConfirmUiState(
    val initialLoading: Boolean,
    val loading: Boolean,
    val tokenIn: io.horizontalsystems.marketkit.models.Token,
    val tokenOut: io.horizontalsystems.marketkit.models.Token,
    val recipient: String,
    val amountOut: BigDecimal,
    // What the sender transfers, in tokenIn. Null until the route is previewed.
    val depositAmount: BigDecimal?,
    // The refundable slippage buffer in tokenIn — shown as "Reserved amount".
    val reservedAmount: BigDecimal?,
    val bufferUnknown: Boolean,
    val estimatedTime: Long?,
    val currency: Currency,
    val networkFee: SendModule.AmountData?,
    val cautions: List<CautionViewItem>,
    val transactionFields: List<DataField>,
    val canSend: Boolean,
    val hasSettings: Boolean,
    val hasNonceSettings: Boolean,
    val error: Throwable?,
    // Set while a deposit may be out: shown above the other cautions, and Send stays closed.
    val maybeSentCaution: CautionViewItem?,
)
