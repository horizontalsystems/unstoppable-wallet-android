package io.horizontalsystems.walletkit.modules.crosspay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.collectSafely
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.enteraddress.AddressOwner
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.multiswap.providers.IMultiSwapProvider
import io.horizontalsystems.walletkit.modules.multiswap.providers.MultiSwapProviderRegistry
import io.horizontalsystems.walletkit.modules.multiswap.providers.UnstoppableAPI
import io.horizontalsystems.marketkit.models.Token
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.math.BigDecimal
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SpendPurpose
import io.horizontalsystems.walletkit.core.chain.spendBalance
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import io.horizontalsystems.walletkit.modules.send.v2.SendRecipient
import io.horizontalsystems.walletkit.modules.send.v2.SendSharedInput
import io.horizontalsystems.walletkit.modules.send.v2.sameAmount

/**
 * The CrossPay tab of the send screen: the recipient gets an EXACT amount of the token the
 * send was started for, and the user pays for it with another token of their choice. The
 * recipient and the amount are the send screen's own, shared with its other tabs. The quote
 * here is display-only — the confirmation step commits its own order, so a stale figure can
 * never be funded.
 */
class CrossPayTabViewModel(
    /** The wallet the send was started from; its token is what the recipient receives. */
    val wallet: Wallet,
    private val sharedInput: SendSharedInput,
) : ViewModelUiState<CrossPayTabUiState>() {

    val tokenOut = wallet.token
    private val currency = App.currencyManager.baseCurrency
    private val fiatService = FiatService(App.marketKit)
    private val provider = MultiSwapProviderRegistry.uswap
    private val gson = Gson()

    private var providerReady = false
    // The token that pays, and the wallet holding it. A token picked from outside the user's
    // wallets has none and cannot fund anything.
    private var tokenIn: Token? = null
    private var payWallet: Wallet? = null
    private var amountOut: BigDecimal? = null
    private var fiatAmountOut: BigDecimal? = null
    private var fiatAmountInputEnabled = false
    private var recipient: SendRecipient? = sharedInput.recipient.value
    private var quote: CrossPayQuoteState? = null
    private var quoteJob: Job? = null
    private var availableBalance: BigDecimal? = null
    private var balanceJob: Job? = null

    init {
        fiatService.setCurrency(currency)
        fiatService.setToken(tokenOut)
        fiatService.setAmount(sharedInput.amount.value)

        viewModelScope.launch {
            fiatService.stateFlow.collect {
                val amountChanged = amountOut != it.amount
                amountOut = it.amount
                fiatAmountOut = it.fiatAmount
                fiatAmountInputEnabled = it.coinPrice != null && !it.coinPrice.expired
                sharedInput.amount.value = amountOut
                emitState()
                if (amountChanged) {
                    scheduleQuote()
                }
            }
        }
        viewModelScope.launch {
            sharedInput.amount.collect {
                if (!sameAmount(it, amountOut)) {
                    fiatService.setAmount(it)
                }
            }
        }
        viewModelScope.launch {
            sharedInput.recipient.collect {
                recipient = it
                emitState()
            }
        }

        // Adapters are rebuilt when the active wallets change (the paying token's wallet may
        // be enabled while the form is open) and on account or network changes; the wallet
        // is looked up again and its balance followed on whichever adapter is current.
        viewModelScope.launch {
            App.adapterManager.adaptersReadyFlow.collectSafely {
                payWallet = walletOf(tokenIn)
                observeBalance()
                emitState()
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Loads the token catalog and the provider list (server-side sync, cached);
                // until they land any pending quote request waits via the re-schedule below.
                provider.start()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // Quoting reports the failure per attempt; the tab itself stays usable.
            }
            // The form's state changes on the main thread only, so a quote is never
            // scheduled here while a token is being picked there.
            withContext(Dispatchers.Main) {
                providerReady = true
                emitState()
                scheduleQuote()
            }
        }
    }

    // The paying token's balance backs the insufficient-balance step; follow the adapter so
    // it stays current while the wallet syncs.
    private fun observeBalance() {
        balanceJob?.cancel()
        availableBalance = readBalance()
        val payWallet = payWallet ?: return
        balanceJob = viewModelScope.launch {
            App.adapterManager.getAdapterForWallet<IBalanceAdapter>(payWallet)
                ?.balanceUpdatedFlow
                ?.collectSafely {
                    availableBalance = readBalance()
                    emitState()
                }
        }
    }

    // The balance the send form offers for the token: the chain's own limit where it has one
    // (XRP, Stellar and Solana keep back the fee or the reserve), else the adapter's, which
    // may need a step before it is spent. The send screen's settings (coin control) are
    // about the token being sent, not the one that pays, so none are passed.
    private fun readBalance(): BigDecimal? {
        val payWallet = payWallet ?: return null
        val token = payWallet.token
        return ChainRegistry[token.blockchainType]?.sendAvailableBalance(token, null)
            ?: App.adapterManager.getAdapterForWallet<IBalanceAdapter>(payWallet)?.spendBalance(token)
    }

    private fun spendStep(amount: BigDecimal): ISwapProviderAction? {
        val tokenIn = tokenIn ?: return null
        return ChainRegistry[tokenIn.blockchainType]?.spendStep(tokenIn, amount, SpendPurpose.Send)
    }

    override fun createState() = CrossPayTabUiState(
        tokenIn = tokenIn,
        payWallet = payWallet,
        tokenOut = tokenOut,
        amountOut = amountOut,
        fiatAmountOut = fiatAmountOut,
        fiatAmountInputEnabled = fiatAmountInputEnabled,
        currency = currency,
        address = recipient?.address,
        addressOwner = recipient?.owner,
        riskyAddress = recipient?.risky ?: false,
        quote = quote,
        step = crossPayStep(
            amountOut = amountOut,
            tokenSelected = tokenIn != null,
            quote = quote,
            hasPayWallet = payWallet != null,
            availableBalance = availableBalance,
            spendStep = ::spendStep,
            hasAddress = recipient != null,
        ),
    )

    private fun walletOf(token: Token?) =
        token?.let { App.walletManager.activeWallets.firstOrNull { wallet -> wallet.token == it } }

    fun onSelectTokenIn(token: Token) {
        if (tokenIn == token) return
        tokenIn = token
        payWallet = walletOf(token)
        quote = null
        observeBalance()
        scheduleQuote()
    }

    fun onEnterAmount(amount: BigDecimal?) = fiatService.setAmount(amount)

    fun onEnterFiatAmount(amount: BigDecimal?) = fiatService.setFiatAmount(amount)

    fun onSelectRecipient(recipient: SendRecipient) {
        sharedInput.recipient.value = recipient
    }

    /** The step offered by [CrossPayStep.ActionRequired] is done; its funds may have moved. */
    fun onActionCompleted() {
        availableBalance = readBalance()
        emitState()
    }

    private fun scheduleQuote() {
        quoteJob?.cancel()

        val tokenIn = tokenIn
        val amountOut = amountOut

        if (tokenIn == null) {
            quote = null
            emitState()
            return
        }

        pairError(tokenIn)?.let {
            quote = it
            emitState()
            return
        }

        if (amountOut == null || amountOut <= BigDecimal.ZERO) {
            quote = null
            emitState()
            return
        }

        quote = CrossPayQuoteState.Loading
        emitState()

        quoteJob = viewModelScope.launch(Dispatchers.IO) {
            delay(QUOTE_DEBOUNCE_MS)

            // The provider sync re-schedules on completion; staying in Loading until then
            // beats flashing an error the user cannot act on.
            if (!providerReady) return@launch

            val newQuote = try {
                when {
                    !CrossPayManager.supportsPair(tokenIn, tokenOut, provider) ->
                        CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.NotSupported)

                    else -> {
                        val rate = provider.exactOutputRate(
                            tokenIn = tokenIn,
                            tokenOut = tokenOut,
                            amountOut = amountOut,
                            slippage = IMultiSwapProvider.DEFAULT_SLIPPAGE,
                        )
                        val sellAmount = CrossPayManager.bestTransferRoute(rate, App.swapProviderInfoManager)?.sellAmount
                        if (sellAmount != null) {
                            CrossPayQuoteState.Success(sellAmount)
                        } else {
                            errorState(rate.providerErrors.orEmpty())
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                refusalOrNetworkError(e)
            }

            // Published on the thread that picks the paying token, so a quote for the
            // previous token cannot land after the pick has cancelled this job.
            withContext(Dispatchers.Main) {
                ensureActive()
                quote = newQuote
                emitState()
            }
        }
    }

    // Whether the pair is payable is known without an amount, so an unsupported one is
    // reported as soon as the token is picked rather than after the user types a figure.
    // Before the token catalog lands nothing is judged: the sync re-schedules on completion,
    // and judging the pair earlier could flash a false refusal.
    private fun pairError(tokenIn: Token): CrossPayQuoteState.Error? {
        val supported = !providerReady || CrossPayManager.supportsPair(tokenIn, tokenOut, provider)
        return if (supported) null else CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.NotSupported)
    }

    // A refused rate is not always a 200: the dev server answers the same
    // { providerErrors } envelope with a 404, which Retrofit surfaces as HttpException
    // before the body is ever parsed. Read the refusal out of the error body so a named
    // reason never degrades into "check connection"; anything unparseable stays Network.
    private fun refusalOrNetworkError(e: Throwable): CrossPayQuoteState.Error {
        if (e is HttpException) {
            val parsed = try {
                gson.fromJson(
                    e.response()?.errorBody()?.string(),
                    UnstoppableAPI.Response.Rate::class.java,
                )
            } catch (parseError: Throwable) {
                null
            }
            val providerErrors = parsed?.providerErrors.orEmpty()
            if (providerErrors.isNotEmpty()) {
                return errorState(providerErrors)
            }
        }
        return CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.Network)
    }

    private fun errorState(providerErrors: List<UnstoppableAPI.Response.ProviderError>): CrossPayQuoteState.Error {
        val outOfRange = providerErrors.filter { it.errorCode == "amountOutOfRange" }

        outOfRange.mapNotNull { it.minimumAmount }.minOrNull()?.let {
            return CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.BelowMinimum, it)
        }

        outOfRange.mapNotNull { it.maximumAmount }.maxOrNull()?.let {
            return CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.AboveMaximum, it)
        }

        return CrossPayQuoteState.Error(CrossPayQuoteState.ErrorKind.NoRoute)
    }

    override fun onCleared() {
        fiatService.clear()
    }

    class Factory(
        private val wallet: Wallet,
        private val sharedInput: SendSharedInput,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CrossPayTabViewModel(wallet, sharedInput) as T
        }
    }

    companion object {
        private const val QUOTE_DEBOUNCE_MS = 500L
    }
}

data class CrossPayTabUiState(
    /** The token the user pays with, once picked. */
    val tokenIn: Token?,
    /** The wallet that holds [tokenIn]; null for a token the user has no wallet for. */
    val payWallet: Wallet?,
    val tokenOut: Token,
    val amountOut: BigDecimal?,
    val fiatAmountOut: BigDecimal?,
    val fiatAmountInputEnabled: Boolean,
    val currency: Currency,
    val address: Address?,
    /** The contact or other wallet the recipient address belongs to, if any. */
    val addressOwner: AddressOwner?,
    val riskyAddress: Boolean,
    val quote: CrossPayQuoteState?,
    val step: CrossPayStep,
)

sealed class CrossPayStep {
    data object EnterAmount : CrossPayStep()
    data object SelectToken : CrossPayStep()
    data object EnterAddress : CrossPayStep()
    data object InsufficientBalance : CrossPayStep()
    data class QuoteError(val error: CrossPayQuoteState.Error) : CrossPayStep()
    data object Quoting : CrossPayStep()
    /** The deposit is covered only after a step such as shielding, started from the form. */
    data class ActionRequired(val action: ISwapProviderAction) : CrossPayStep()
    data object Proceed : CrossPayStep()
}

/**
 * What the form waits for next, in the order the user is asked for it: the amount, the token
 * to pay with, then whatever the quote says about paying [amountOut] with that token.
 * [availableBalance] and [spendStep] are the paying token's.
 */
internal fun crossPayStep(
    amountOut: BigDecimal?,
    tokenSelected: Boolean,
    quote: CrossPayQuoteState?,
    hasPayWallet: Boolean,
    availableBalance: BigDecimal?,
    spendStep: (BigDecimal) -> ISwapProviderAction?,
    hasAddress: Boolean,
): CrossPayStep {
    val error = quote as? CrossPayQuoteState.Error
    val success = quote as? CrossPayQuoteState.Success
    return when {
        // No amount can make an unsupported pair payable, so asking for one would mislead.
        error?.kind == CrossPayQuoteState.ErrorKind.NotSupported -> CrossPayStep.QuoteError(error)
        amountOut == null || amountOut <= BigDecimal.ZERO -> CrossPayStep.EnterAmount
        !tokenSelected -> CrossPayStep.SelectToken
        success != null -> fundingStep(success.sellAmount, hasPayWallet, availableBalance, spendStep)
            ?: if (hasAddress) CrossPayStep.Proceed else CrossPayStep.EnterAddress

        error != null -> CrossPayStep.QuoteError(error)
        !hasAddress -> CrossPayStep.EnterAddress
        // Loading or not yet requested — everything else is filled, wait for the price.
        else -> CrossPayStep.Quoting
    }
}

// What stands between the paying token and the quoted deposit, if anything. The shortfall is
// against the DEPOSIT the quote asks for, not the entered amount — those are different
// tokens. A token the user has no wallet for has nothing to pay with.
private fun fundingStep(
    sellAmount: BigDecimal,
    hasPayWallet: Boolean,
    availableBalance: BigDecimal?,
    spendStep: (BigDecimal) -> ISwapProviderAction?,
): CrossPayStep? {
    if (!hasPayWallet) return CrossPayStep.InsufficientBalance
    val action = spendStep(sellAmount)
    return when {
        action != null -> CrossPayStep.ActionRequired(action)
        availableBalance != null && sellAmount > availableBalance -> CrossPayStep.InsufficientBalance
        else -> null
    }
}

sealed interface CrossPayQuoteState {
    data object Loading : CrossPayQuoteState

    // What the sender pays in the token they picked for the entered exact output.
    data class Success(val sellAmount: BigDecimal) : CrossPayQuoteState

    // The min/max figures are in the DESTINATION token — that is the amount field the user
    // can act on.
    data class Error(val kind: ErrorKind, val amount: BigDecimal? = null) : CrossPayQuoteState

    enum class ErrorKind { NotSupported, NoRoute, BelowMinimum, AboveMaximum, Network }
}
