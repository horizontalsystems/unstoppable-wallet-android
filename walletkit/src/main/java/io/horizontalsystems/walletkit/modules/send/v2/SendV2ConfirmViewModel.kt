package io.horizontalsystems.walletkit.modules.send.v2

import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.HSCaution
import io.horizontalsystems.walletkit.core.LocalizedException
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.managers.RecentAddressManager
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.contacts.ContactsRepository
import io.horizontalsystems.walletkit.modules.contacts.model.Contact
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.AbstractSendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionResult
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceFactory
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataField
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover
import io.horizontalsystems.walletkit.modules.send.SendResult
import io.horizontalsystems.walletkit.modules.xrate.XRateService
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.math.BigDecimal
import java.util.Collections
import java.net.UnknownHostException

data class SendV2ConfirmUiState(
    val wallet: Wallet,
    val amount: BigDecimal,
    val address: Address,
    val contact: Contact?,
    val memo: String?,
    val rate: CurrencyValue?,
    val fee: BigDecimal?,
    val feeCoin: Coin,
    val feeCoinDecimals: Int,
    val feeCoinRate: CurrencyValue?,
    val fields: List<DataField>,
    val cautions: List<CautionViewItem>,
    val sendable: Boolean,
    val loading: Boolean,
    val hasSettings: Boolean,
    val hasNonceSettings: Boolean,
    val networkFeeInfoRes: Int?,
    val error: Throwable?,
)

/**
 * Confirmation of a plain transfer for any blockchain type. The chain's send-transaction
 * service owns the fee, its settings, cautions and the send itself; this view model feeds
 * it the transfer and presents its state.
 *
 * It is also the one place that handles sending the whole balance of a coin that pays its
 * own fee: the requested amount is submitted first to learn the fee, then reduced so that
 * amount plus fee fits the balance, and resubmitted. Services report the fee for the
 * requested amount; only those whose maximum is not "amount minus fee" answer
 * [AbstractSendTransactionService.maxSendableAmount].
 */
class SendV2ConfirmViewModel(
    private val wallet: Wallet,
    private val amount: BigDecimal,
    private val address: Address,
    private val memo: String?,
    private val extraInput: String?,
    private val chainSettings: SendChainSettings?,
    sendTransactionService: AbstractSendTransactionService,
    // A new service for the same transfer, for when the chain's adapter was rebuilt on
    // another node and the current service is bound to the one that was stopped.
    private val createSendTransactionService: () -> AbstractSendTransactionService,
    private val nodeFailover: SendNodeFailover,
    private val xRateService: XRateService,
    private val contactsRepository: ContactsRepository,
    private val recentAddressManager: RecentAddressManager,
    adapterManager: IAdapterManager,
) : ViewModelUiState<SendV2ConfirmUiState>() {

    var sendResult by mutableStateOf<SendResult?>(null)
        private set

    @Volatile
    var sendTransactionService: AbstractSendTransactionService = sendTransactionService
        private set

    private val token = wallet.token
    private val chainPlugin = ChainRegistry[token.blockchainType]
    private var serviceState = sendTransactionService.stateFlow.value
    private var serviceStateJob: Job? = null
    // Set once the chain was moved to another node because the first one failed this transfer
    private var nodeSwitchedCaution: CautionViewItem? = null
    // A send whose outcome the node never confirmed: sending again from here could pay twice
    private var maybeSentCaution: CautionViewItem? = null

    // Sending everything: the fee has to come out of the amount, since the balance cannot
    // cover both. Detected from the amount alone, so a typed full balance counts as well.
    private val sendMax = feePaidFromAsset(token.type) && run {
        val available = chainPlugin?.sendAvailableBalance(token, chainSettings)
            ?: adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet)?.balanceData?.available
        available != null && amount.compareTo(available) == 0
    }
    private var submittedAmount: BigDecimal? = null
    private var adjustedAmount: BigDecimal? = null
    private var adjusting = sendMax
    // Targets already submitted in this session. A fee-settings edit yields a new target and
    // is followed; a fee that alternates between amounts revisits one and is stopped there.
    // Read where the service's state is collected and cleared where the service is replaced
    private val triedTargets: MutableSet<BigDecimal> = Collections.synchronizedSet(mutableSetOf())
    private var maxSendCaution: CautionViewItem? = null
    private var rate = xRateService.getRate(token.coin.uid)
    private var feeCoinRate: CurrencyValue? = null
    private var error: Throwable? = null

    // The chain service and its sub-services are plain objects that both their own
    // collectors and each submitted transfer mutate. One confined thread for all of that
    // keeps their state consistent, and the mutex keeps submissions from interleaving. It is
    // an IO thread: signing and broadcasting block on it.
    @OptIn(ExperimentalCoroutinesApi::class)
    private val serviceDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val serviceScope = CoroutineScope(viewModelScope.coroutineContext + serviceDispatcher)
    private val submitMutex = Mutex()

    private val contact = contactsRepository.getContactsFiltered(
        token.blockchainType,
        addressQuery = address.hex
    ).firstOrNull()

    init {
        viewModelScope.launch {
            xRateService.getRateFlow(token.coin.uid).collect {
                rate = it
                refreshFeeCoinRate()
                emitState()
            }
        }
        collectServiceState()

        refreshFeeCoinRate()
        sendTransactionService.start(serviceScope)

        viewModelScope.launch { submit(amount) }
    }

    private fun collectServiceState() {
        val service = sendTransactionService
        serviceStateJob = viewModelScope.launch {
            service.stateFlow.collect {
                serviceState = it
                refreshFeeCoinRate()
                if (sendMax) reconcileMaxSend()
                emitState()
            }
        }
    }

    // The chain's adapter was rebuilt on another node. The service in use holds the adapter
    // that was stopped, so a new one takes its place.
    private fun replaceSendTransactionService() {
        val replacement = createSendTransactionService()
        serviceStateJob?.cancel()
        sendTransactionService.clear()
        sendTransactionService = replacement
        // The fee on the new node may differ, so an amount that was tried on the old one is
        // not a repeat here
        triedTargets.clear()
        serviceState = replacement.stateFlow.value
        collectServiceState()
        replacement.start(serviceScope)
    }

    // Services may reach the network while taking the transfer (fee estimates, account
    // lookups), so this never runs on the main thread; see serviceDispatcher.
    private suspend fun submit(value: BigDecimal) = withContext(serviceDispatcher) {
        submitMutex.withLock {
            // A previous attempt may have failed (node error); this one starts clean.
            if (error != null) {
                error = null
                emitState()
            }
            // Nothing is estimated through a service that holds a stopped adapter
            var failure = when (val adoption = pendingNodeSwitch()) {
                is SendNodeFailover.Adoption.Failed -> adoption.error
                is SendNodeFailover.Adoption.Adopted -> estimate(amountForNewService(value))
                SendNodeFailover.Adoption.None -> estimate(value)
            }
            if (failure != null && switchNodeAfter(failure) is SendNodeFailover.Outcome.Switched) {
                // The node failed the estimate, so nothing was sent: estimate on the new one.
                failure = estimate(amountForNewService(value))
            }
            if (failure != null) {
                error = failure
                // Nothing will settle the adjustment now; let the screen show the failure.
                adjusting = false
                emitState()
            }
        }
    }

    // A service that took the place of another knows nothing of the rounds before it. Sending
    // the maximum starts over from the whole balance, so that the new service sees what it is:
    // Monero, for one, prices and sends the whole balance as a sweep, not as a lowered amount.
    private fun amountForNewService(value: BigDecimal): BigDecimal {
        if (!sendMax) return value
        adjusting = true
        return amount
    }

    /** Hands the transfer to the service. Returns what went wrong, or null. */
    private suspend fun estimate(value: BigDecimal): Throwable? = try {
        val data = chainPlugin?.sendTransactionData(token, value, address.hex, memo, extraInput, chainSettings)
            ?: throw UnsupportedOperationException(token.blockchainType.uid)
        submittedAmount = value
        // reconcileMaxSend only runs when the service's StateFlow emits, and StateFlow
        // drops a value equal to the current one. A reduced amount whose estimate
        // matches the previous one would leave the screen adjusting forever.
        sendTransactionService.refreshUuid()
        sendTransactionService.setSendTransactionData(data)
        null
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        e
    }

    /**
     * Lets the chain move to another node if [failure] was its node's. On a switch the send
     * service is replaced and the screen says so; the caller estimates again.
     */
    private suspend fun switchNodeAfter(failure: Throwable): SendNodeFailover.Outcome {
        val outcome = nodeFailover.handle(failure)
        if (outcome !is SendNodeFailover.Outcome.Switched) return outcome

        return if (serviceOnNewNode(outcome)) outcome else SendNodeFailover.Outcome.Unhandled
    }

    /**
     * Takes up a node change the send service has not followed yet: one that finished after
     * the screen stopped waiting for it, or one after which the service could not be replaced.
     * Until then the service holds the adapter that was stopped, and nothing can be estimated
     * or sent through it.
     */
    private fun pendingNodeSwitch(): SendNodeFailover.Adoption =
        nodeFailover.adoptPendingSwitch(::replaceSendTransactionService).also {
            if (it is SendNodeFailover.Adoption.Adopted) showNodeSwitched(it.nodeName)
        }

    // What a send ends with when the send service had a node change to follow: a look at the
    // transfer on the new node, or the failure to get a service there. Null when there was none.
    private suspend fun afterPendingNodeSwitch(): SendResult.Failed? = when (val adoption = pendingNodeSwitch()) {
        SendNodeFailover.Adoption.None -> null
        is SendNodeFailover.Adoption.Adopted -> reviewOnNewNode()
        is SendNodeFailover.Adoption.Failed -> SendResult.Failed(createCaution(adoption.error), expected = false)
    }

    // The chain's adapter was rebuilt on another node: a new send service takes the place of
    // the one that holds the old adapter, and the screen says so. If there is none to be had,
    // the change is kept and taken up again before the next estimate or send.
    private fun serviceOnNewNode(outcome: SendNodeFailover.Outcome.Switched): Boolean {
        val failure = nodeFailover.adopt(outcome, ::replaceSendTransactionService)
        if (failure == null) {
            showNodeSwitched(outcome.nodeName)
        } else {
            Log.w("SendV2ConfirmViewModel", "send service not replaced after a node switch", failure)
        }
        return failure == null
    }

    private fun showNodeSwitched(nodeName: String) {
        nodeSwitchedCaution = CautionViewItem(
            title = Translator.getString(R.string.Send_NodeSwitched_Title),
            text = Translator.getString(R.string.Send_NodeSwitched_Description, nodeName),
            type = CautionViewItem.Type.Warning,
        )
    }

    // Nothing was sent. The transfer is estimated on the new node, and the user sends again
    // after a look at it: the fee may differ.
    private suspend fun reviewOnNewNode(): SendResult.Failed {
        error = estimate(amountForNewService(submittedAmount ?: amount))
        if (error != null) adjusting = false
        emitState()
        return SendResult.Failed(
            HSCaution(TranslatableString.PlainString(nodeSwitchedCaution?.text.orEmpty())),
            expected = true,
            shownOnScreen = true,
        )
    }

    // Runs on every service update while sending the maximum. The service's own cautions
    // are hidden until the submitted amount matches the target: the first, full-amount round
    // legitimately reports a shortfall that the reduced amount then clears.
    private fun reconcileMaxSend() {
        if (serviceState.loading) return

        val fee = feeCoinValue()?.takeIf { it.coin.uid == token.coin.uid }?.value
        val target = sendTransactionService.maxSendableAmount() ?: fee?.let { amount - it }
        if (target == null) {
            // The service settled without a fee (estimate failed, or the full amount cannot
            // be built): nothing to adjust to, and its own cautions must show.
            adjusting = false
            return
        }

        if (target <= BigDecimal.ZERO) {
            maxSendCaution = CautionViewItem(
                title = Translator.getString(R.string.EthereumTransaction_Error_InsufficientBalance_Title),
                text = Translator.getString(R.string.EthereumTransaction_Error_InsufficientBalanceForFee, token.coin.code),
                type = CautionViewItem.Type.Error,
            )
            adjustedAmount = null
            adjusting = false
            return
        }
        maxSendCaution = null

        if (submittedAmount?.compareTo(target) == 0) {
            adjustedAmount = target
            adjusting = false
            return
        }

        val key = target.stripTrailingZeros()
        if (key in triedTargets || triedTargets.size >= MAX_ADJUSTMENT_ROUNDS) {
            // Chasing itself; the last submitted estimate stands.
            adjusting = false
            return
        }
        triedTargets.add(key)
        adjusting = true
        adjustedAmount = target
        viewModelScope.launch { submit(target) }
    }

    private fun feePaidFromAsset(type: TokenType) = when (type) {
        TokenType.Native,
        is TokenType.Derived,
        is TokenType.AddressTyped -> true
        else -> false
    }

    private fun feeCoinValue() = serviceState.networkFee?.primary?.coinValue
    private fun feeCoin(): Coin = feeCoinValue()?.coin ?: token.coin

    // The fee is not always paid in the sent token (ERC20 fees are in the chain's coin), so
    // its rate is looked up separately once the service reports the fee coin.
    private fun refreshFeeCoinRate() {
        val feeCoin = feeCoin()
        feeCoinRate = if (feeCoin.uid == token.coin.uid) rate else xRateService.getRate(feeCoin.uid)
    }

    override fun createState() = SendV2ConfirmUiState(
        wallet = wallet,
        amount = adjustedAmount ?: amount,
        address = address,
        contact = contact,
        memo = memo,
        rate = rate,
        fee = serviceState.networkFee?.primary?.coinValue?.value,
        feeCoin = feeCoin(),
        feeCoinDecimals = feeCoinValue()?.decimal ?: token.decimals,
        feeCoinRate = feeCoinRate,
        fields = serviceState.fields,
        cautions = listOfNotNull(maybeSentCaution, nodeSwitchedCaution) +
            if (adjusting) listOf() else listOfNotNull(maxSendCaution) + serviceState.cautions,
        sendable = serviceState.sendable && !adjusting && maxSendCaution == null && maybeSentCaution == null,
        loading = serviceState.loading || adjusting,
        hasSettings = sendTransactionService.hasSettings,
        hasNonceSettings = sendTransactionService.hasNonceSettings,
        networkFeeInfoRes = sendTransactionService.networkFeeInfoRes,
        error = error,
    )

    fun onClickSend() {
        viewModelScope.launch(Dispatchers.IO) {
            send()
        }
    }

    /** The failure has been shown; a later recomposition must not show it again. */
    fun onFailureShown() {
        if (sendResult is SendResult.Failed) {
            sendResult = null
        }
    }

    // Only a chain that is moved to another node has something to say while it checks
    private fun showChecking() {
        nodeFailover.checkingText?.let { showMaybeSent(Translator.getString(it)) }
    }

    private fun showMaybeSent(text: String) {
        maybeSentCaution = CautionViewItem(
            title = Translator.getString(R.string.Send_MaybeSent_Title),
            text = text,
            type = CautionViewItem.Type.Error,
        )
        emitState()
    }

    // The service's fields are read while broadcasting, so this takes the same confined
    // thread and lock as the submissions that write them.
    private suspend fun send() = withContext(serviceDispatcher) {
        submitMutex.withLock {
            if (maySend()) broadcast()
        }
    }

    // A press can be queued behind another one before the screen shows that it is sending.
    // By the time it gets its turn, the first may have sent the transfer, or left it open
    // whether it did: this one must not send it again. After a failure that sent nothing, a
    // press sends as before. Nor while a max send is still being lowered to what fits: the
    // screen shows it as not sendable then, and the transfer is not the one to be sent.
    private fun maySend(): Boolean =
        !adjusting && maybeSentCaution == null && sendResult !is SendResult.Sent

    private suspend fun broadcast() {
        sendResult = SendResult.Sending
        // The service has changed under a transfer the user reviewed on the old one, or could
        // not be changed and holds a stopped adapter: nothing is sent through either
        afterPendingNodeSwitch()?.let {
            sendResult = it
            return
        }
        val result = try {
            sendTransactionService.sendTransaction()
        } catch (e: Throwable) {
            sendResult = when (val outcome = switchNodeAfter(e)) {
                is SendNodeFailover.Outcome.Switched -> reviewOnNewNode()

                // The screen says what is being done while the chain is moved to another node
                // and the transfer is looked for there. A chain that is not moved is asked
                // directly, which takes seconds: nothing is shown unless the transfer is not
                // found. The button stays in its sending state either way.
                is SendNodeFailover.Outcome.MaybeSent -> {
                    showChecking()
                    val delivery = nodeFailover.confirmDelivery(outcome.transactionHash, outcome.partlySent)
                    when (delivery) {
                        is SendNodeFailover.Delivery.Found -> {
                            maybeSentCaution = null
                            SendResult.Sent(txHash = delivery.transactionHash)
                        }

                        is SendNodeFailover.Delivery.NotFound -> {
                            val text = delivery.nodeName
                                ?.let { Translator.getString(R.string.Send_MaybeSent_NotFound, it) }
                                ?: Translator.getString(R.string.Send_MaybeSent_Description)
                            showMaybeSent(text)
                            SendResult.Failed(
                                HSCaution(TranslatableString.PlainString(text)),
                                expected = true,
                                shownOnScreen = true,
                            )
                        }
                    }
                }

                SendNodeFailover.Outcome.Unhandled -> SendResult.Failed(
                    createCaution(e),
                    expected = e is UnknownHostException || e is LocalizedException,
                )
            }
            if (sendResult is SendResult.Sent) rememberRecipient()
            return
        }
        sendResult = SendResult.Sent(txHash = txHash(result))
        rememberRecipient()
    }

    // Bookkeeping after a broadcast transaction; its failure is not the send's.
    private fun rememberRecipient() {
        try {
            recentAddressManager.setRecentAddress(address, token.blockchainType)
        } catch (e: Throwable) {
            Log.w("SendV2ConfirmViewModel", "recent address not saved", e)
        }
    }

    private fun txHash(result: SendTransactionResult): String? = when (result) {
        is SendTransactionResult.Evm -> result.transactionHash
        is SendTransactionResult.Btc -> result.transactionRecord?.transactionHash
        is SendTransactionResult.Tron -> result.txHash
        is SendTransactionResult.Stellar -> result.txHash
        is SendTransactionResult.Xrp -> result.txHash
        is SendTransactionResult.Near -> result.txHash
        is SendTransactionResult.Solana -> result.txHash
        is SendTransactionResult.Zcash -> result.transactionHash
        is SendTransactionResult.Monero -> result.txHash
        is SendTransactionResult.Thorchain -> result.txHash
        is SendTransactionResult.Zano -> result.txHash
        SendTransactionResult.Ton -> null
    }

    private fun createCaution(error: Throwable) = when (error) {
        is UnknownHostException -> HSCaution(TranslatableString.ResString(R.string.Hud_Text_NoInternet))
        is LocalizedException -> HSCaution(TranslatableString.ResString(error.errorTextRes))
        else -> HSCaution(TranslatableString.PlainString(error.message ?: error.javaClass.simpleName))
    }

    private companion object {
        // Every entry is a real resubmission and estimate; fee edits are the only realistic
        // way to accumulate them, and this is far more than a user makes in one sitting.
        const val MAX_ADJUSTMENT_ROUNDS = 20
    }

    override fun onCleared() {
        sendTransactionService.clear()
    }

    class Factory(
        private val input: SendV2ConfirmPage.Input,
        private val chainSettings: SendChainSettings?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SendV2ConfirmViewModel(
                wallet = input.wallet,
                amount = input.amount,
                address = input.address,
                memo = input.memo,
                extraInput = input.extraInput,
                chainSettings = chainSettings,
                sendTransactionService = SendTransactionServiceFactory.create(input.wallet.token),
                createSendTransactionService = {
                    // The factory goes by the token, so by the active account. A replacement
                    // is only made while that account still owns the wallet on this screen:
                    // otherwise it would send from another account's wallet under this
                    // confirmation
                    check(App.accountManager.activeAccount?.id == input.wallet.account.id) {
                        "The wallet on the confirm screen is not the active account's any more"
                    }
                    SendTransactionServiceFactory.create(input.wallet.token)
                },
                nodeFailover = SendNodeFailover.forToken(input.wallet.token),
                xRateService = XRateService(App.marketKit, App.currencyManager.baseCurrency),
                contactsRepository = App.contactsRepository,
                recentAddressManager = App.recentAddressManager,
                adapterManager = App.adapterManager,
            ) as T
        }
    }
}
