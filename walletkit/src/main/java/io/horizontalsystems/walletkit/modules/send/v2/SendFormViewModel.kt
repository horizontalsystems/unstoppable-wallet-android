package io.horizontalsystems.walletkit.modules.send.v2

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.core.chain.SendExtraInput
import io.horizontalsystems.walletkit.core.chain.SendMemoSupport
import io.horizontalsystems.walletkit.core.collectSafely
import io.horizontalsystems.walletkit.core.managers.CurrencyManager
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.enteraddress.AddressOwner
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.multiswap.NetworkAvailabilityService
import io.horizontalsystems.walletkit.modules.multiswap.SwapError
import io.horizontalsystems.walletkit.modules.multiswap.TokenBalanceService
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import io.horizontalsystems.walletkit.core.chain.SpendPurpose
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.R

enum class SendInputType { Amount, Address, Extra }

/** Whether two amounts are the same number: 1 and 1.0 are, though they are not equal. */
internal fun sameAmount(a: BigDecimal?, b: BigDecimal?) =
    if (a == null || b == null) a == b else a.compareTo(b) == 0

/** Exact [percentage] of [balance], rounded down to [decimals] without binary float drift. */
internal fun percentageOfBalance(balance: BigDecimal, percentage: Int, decimals: Int): BigDecimal =
    balance
        .times(BigDecimal.valueOf(percentage.toLong(), 2))
        .setScale(decimals, RoundingMode.DOWN)
        .stripTrailingZeros()

sealed class SendStep {
    data class InputRequired(val inputType: SendInputType) : SendStep()
    data class Error(val error: Throwable) : SendStep()
    /** The amount is covered only after a step such as shielding, started from the form. */
    data class ActionRequired(val action: ISwapProviderAction) : SendStep()
    data object Proceed : SendStep()
}

data class SendFormUiState(
    val amount: BigDecimal?,
    val fiatAmount: BigDecimal?,
    val fiatAmountInputEnabled: Boolean,
    val currency: Currency,
    val availableBalance: BigDecimal?,
    val address: Address?,
    /** The contact or other wallet the recipient address belongs to, if any. */
    val addressOwner: AddressOwner?,
    val riskyAddress: Boolean,
    val memo: String?,
    val memoSupport: SendMemoSupport?,
    /** The chain's own field above the memo, if it has one. */
    val extraInput: SendExtraInput?,
    val extraInputValue: String?,
    val extraInputError: String?,
    val hideAddress: Boolean,
    /** Percent buttons offered greyed out. */
    val disabledPercents: Set<Int>,
    val step: SendStep,
)

/**
 * Input state of one send tab for any blockchain: amount, recipient and memo, plus the
 * available balance, the amount's fiat equivalent and whether the chain accepts a memo for
 * the chosen recipient. The Standard and Private tabs each own an instance. The amount is
 * common to the tabs and the recipient is handed between them, both through [sharedInput];
 * the memo and the chain's own field stay with the tab they were typed on. The chain's own settings (coin
 * control) are shared by every tab and arrive through [chainSettingsFlow]. The amount is
 * checked against the balance the same way swap does it, unless the chain narrows the
 * balance through its settings; fee-dependent checks belong to the confirmation step, which
 * owns the transaction itself.
 */
class SendFormViewModel(
    val wallet: Wallet,
    /** Which tab this form is: a private send skips the memo and the chain's own field. */
    private val mode: SendTab,
    private val chainSettingsFlow: StateFlow<SendChainSettings?>,
    private val sharedInput: SendSharedInput,
    private val currencyManager: CurrencyManager,
    private val adapterManager: IAdapterManager,
    private val fiatService: FiatService,
    private val balanceService: TokenBalanceService,
    private val networkAvailabilityService: NetworkAvailabilityService,
    purpose: SendV2Page.Purpose,
) : ViewModelUiState<SendFormUiState>() {

    private var currency = currencyManager.baseCurrency
    private var amount: BigDecimal? = null
    private var fiatAmount: BigDecimal? = null
    private var fiatAmountInputEnabled = false
    private var address: Address? = null
    private var addressOwner: AddressOwner? = null
    private var riskyAddress = false
    private var memo: String? = null
    // A donation's recipient is fixed by the app and not shown.
    private val hideAddress = purpose is SendV2Page.Purpose.Donation
    private val prefill = (purpose as? SendV2Page.Purpose.Transfer)?.prefill
    private var memoSupport: SendMemoSupport? = null
    private var memoSupportJob: Job? = null
    private var extraInput: SendExtraInput? = null
    private var extraInputValue: String? = null
    private var extraInputError: String? = null
    private var chainSettings: SendChainSettings? = chainSettingsFlow.value
    private var networkState = networkAvailabilityService.stateFlow.value
    // Balance narrowed by the chain settings (selected outputs), or null for the wallet's.
    private var chainBalance: BigDecimal? = null
    private var balanceState = balanceService.stateFlow.value
    private var balanceJob: Job? = null
    // Max was picked: the amount follows the balance until the user enters one.
    private var amountIsMax = false
    private val chainPlugin = ChainRegistry[wallet.token.blockchainType]

    init {
        // A hidden destination is the app's own choice and needs no confirmation.
        if (purpose is SendV2Page.Purpose.Donation) {
            address = Address(purpose.address)
            refreshMemoSupport()
        } else {
            viewModelScope.launch {
                sharedInput.recipient(mode).collect {
                    address = it?.address
                    riskyAddress = it?.risky ?: false
                    addressOwner = it?.owner
                    emitState()
                    refreshMemoSupport()
                }
            }
        }
        memo = prefill?.memo?.ifBlank { null }
        if (mode == SendTab.Standard) {
            publishAttachment()
            viewModelScope.launch {
                sharedInput.standardAttachment.collect { kept ->
                    if (!kept && hasAttachment()) {
                        memo = null
                        setExtraInputValue("")
                        emitState()
                    }
                }
            }
        }

        fiatService.setCurrency(currency)
        fiatService.setToken(wallet.token)
        fiatService.setAmount(sharedInput.amount.value)
        // The service converts in both directions, so the coin amount is taken from it too:
        // typing a fiat value updates the coin amount and vice versa.
        viewModelScope.launch {
            fiatService.stateFlow.collect {
                amount = it.amount
                fiatAmount = it.fiatAmount
                fiatAmountInputEnabled = it.coinPrice != null && !it.coinPrice.expired
                balanceService.setAmount(amount)
                sharedInput.amount.value = amount
                emitState()
            }
        }
        viewModelScope.launch {
            sharedInput.amount.collect {
                if (!sameAmount(it, amount)) {
                    // Entered on another tab, so it no longer follows this tab's balance.
                    amountIsMax = false
                    fiatService.setAmount(it)
                }
            }
        }
        balanceService.setToken(wallet.token)
        viewModelScope.launch {
            balanceService.stateFlow.collect {
                balanceState = it
                refreshChainBalance()
                followMax()
                emitState()
            }
        }
        viewModelScope.launch {
            currencyManager.baseCurrencyUpdatedFlow.collect {
                currency = currencyManager.baseCurrency
                fiatService.setCurrency(currency)
                emitState()
            }
        }
        observeBalanceUpdates()
        viewModelScope.launch {
            chainSettingsFlow.collect {
                chainSettings = it
                refreshChainBalance()
                followMax()
                emitState()
            }
        }

        // Every chain needs the network on confirmation; say so before opening it.
        viewModelScope.launch {
            networkAvailabilityService.stateFlow.collect {
                networkState = it
                emitState()
            }
        }
        networkAvailabilityService.start(viewModelScope)
        // Adapters are recreated on account or network changes; re-resolve the adapter then.
        viewModelScope.launch {
            adapterManager.adaptersReadyFlow.collectSafely {
                observeBalanceUpdates()
            }
        }
    }

    private fun observeBalanceUpdates() {
        balanceJob?.cancel()
        balanceJob = viewModelScope.launch {
            balanceService.followAdapter()
        }
    }

    private fun refreshChainBalance() {
        chainBalance = chainPlugin?.sendAvailableBalance(wallet.token, chainSettings)
    }

    private fun availableBalance(): BigDecimal? = chainBalance ?: balanceState.balance

    private fun amountOfBalance(percentage: Int): BigDecimal? = availableBalance()
        ?.let { percentageOfBalance(it, percentage, wallet.token.decimals) }

    // A balance change, such as the fee of a shielding started from this form, would otherwise
    // leave Max above the balance and turn it into an insufficient-balance error.
    private fun followMax() {
        if (!amountIsMax) return
        val max = amountOfBalance(100) ?: return
        if (amount?.compareTo(max) != 0) {
            fiatService.setAmount(max)
        }
    }

    // The balance service validates against the wallet's balance; when the chain narrows it,
    // the insufficient-balance check is redone here against the narrowed value. Sync-state
    // errors still come from the service.
    private fun balanceError(): Throwable? {
        val chainBalance = chainBalance ?: return balanceState.error
        val serviceError = balanceState.error
        if (serviceError != null && serviceError !is SwapError.InsufficientBalanceFrom) return serviceError
        val amount = amount ?: return null
        return if (amount > chainBalance) SwapError.InsufficientBalanceFrom else null
    }

    private fun refreshMemoSupport() {
        memoSupportJob?.cancel()
        memoSupportJob = viewModelScope.launch {
            memoSupport = chainPlugin?.sendMemoSupport(wallet.token, address?.hex)
            // A memo typed before the recipient turned out to have no memo field must not
            // linger in the state, or it would silently go nowhere.
            if (memoSupport == null) {
                memo = null
            }
            extraInput = chainPlugin?.sendExtraInput(wallet.token, address?.hex)
            // The field describes the recipient, so a new recipient starts it over: with the
            // value the address itself carries, or empty.
            setExtraInputValue(extraInput?.fixedValue.orEmpty())
            publishAttachment()
            emitState()
        }
    }

    // A value the address itself carries is part of the address, not something typed next
    // to it.
    private fun hasAttachment() =
        memo != null || (extraInputValue != null && extraInput?.fixedValue == null)

    private fun publishAttachment() {
        if (mode == SendTab.Standard) {
            sharedInput.standardAttachment.value = hasAttachment()
        }
    }

    private fun setExtraInputValue(value: String) {
        extraInputValue = value.trim().ifBlank { null }
        extraInputError = extraInputValue?.let { extraInput?.validate?.invoke(it) }
    }

    override fun createState() = SendFormUiState(
        amount = amount,
        fiatAmount = fiatAmount,
        fiatAmountInputEnabled = fiatAmountInputEnabled,
        currency = currency,
        availableBalance = availableBalance(),
        address = address,
        addressOwner = addressOwner,
        riskyAddress = riskyAddress,
        memo = memo,
        memoSupport = memoSupport,
        extraInput = extraInput,
        extraInputValue = extraInputValue,
        extraInputError = extraInputError,
        hideAddress = hideAddress,
        // A private send commits a provider order for the entered amount as is; nothing
        // later takes the fee out of it, so a coin that pays its own fee cannot send its
        // whole balance that way. A token whose fee is paid in the chain's coin can.
        disabledPercents = if (mode == SendTab.Private && feePaidFromAsset(wallet.token.type)) setOf(100) else emptySet(),
        step = step(),
    )

    private fun step(): SendStep {
        networkState.error?.let { return SendStep.Error(it) }
        balanceError()?.let { return SendStep.Error(it) }
        val amount = amount
        if (amount == null || amount <= BigDecimal.ZERO) {
            return SendStep.InputRequired(SendInputType.Amount)
        }
        // Asked before the address, so a wait or a shielding the amount needs shows as soon as
        // it is typed. Outputs narrowed by the chain settings are checked on their own above.
        if (chainBalance == null) {
            balanceState.spendStep?.let { return SendStep.ActionRequired(it) }
        }
        if (address == null) {
            return SendStep.InputRequired(SendInputType.Address)
        }
        // The memo cell stops typing at the limit, but a prefilled memo arrives past it. It
        // is shown as it came and blocks the send, rather than being cut to something else.
        val memoSupport = memoSupport?.takeIf { mode != SendTab.Private }
        val memo = memo
        if (memoSupport != null && memo != null && memo.toByteArray(Charsets.UTF_8).size > memoSupport.maxBytes) {
            return SendStep.Error(Throwable(Translator.getString(R.string.Send_Error_MemoTooLong)))
        }
        // The chain's own field matters only for a plain send; a private send goes to the
        // provider's deposit address, which the field is not about.
        val extraInput = extraInput?.takeIf { mode != SendTab.Private }
        if (extraInput != null) {
            extraInputError?.let { return SendStep.Error(Throwable(it)) }
            if (extraInput.required && extraInputValue == null) {
                return SendStep.InputRequired(SendInputType.Extra)
            }
        }
        return SendStep.Proceed
    }

    private fun feePaidFromAsset(type: TokenType) = when (type) {
        TokenType.Native,
        is TokenType.Derived,
        is TokenType.AddressTyped -> true
        else -> false
    }

    fun onEnterAmount(amount: BigDecimal?) {
        if (amount == null || this.amount?.compareTo(amount) != 0) {
            amountIsMax = false
        }
        fiatService.setAmount(amount)
    }

    fun onEnterFiatAmount(fiatAmount: BigDecimal?) {
        amountIsMax = false
        fiatService.setFiatAmount(fiatAmount)
    }

    fun onEnterAmountPercentage(percentage: Int) {
        val amount = amountOfBalance(percentage) ?: return
        amountIsMax = percentage == 100
        fiatService.setAmount(amount)
    }

    fun onSelectRecipient(recipient: SendRecipient) {
        sharedInput.recipient(mode).value = recipient
    }

    fun onEnterMemo(memo: String) {
        this.memo = memo.ifBlank { null }
        publishAttachment()
        emitState()
    }

    fun onEnterExtraInput(value: String) {
        setExtraInputValue(value)
        publishAttachment()
        emitState()
    }

    /** The step offered by [SendStep.ActionRequired] is done; its funds may have moved. */
    fun onActionCompleted() {
        balanceService.refresh()
    }

    override fun onCleared() {
        fiatService.clear()
    }

    class Factory(
        private val wallet: Wallet,
        private val mode: SendTab,
        private val purpose: SendV2Page.Purpose,
        private val chainSettingsFlow: StateFlow<SendChainSettings?>,
        private val sharedInput: SendSharedInput,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SendFormViewModel(
                wallet,
                mode,
                chainSettingsFlow,
                sharedInput,
                App.currencyManager,
                App.adapterManager,
                FiatService(App.marketKit),
                TokenBalanceService(App.adapterManager, SpendPurpose.Send),
                NetworkAvailabilityService(App.connectivityManager),
                purpose,
            ) as T
        }
    }
}
