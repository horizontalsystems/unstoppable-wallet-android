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
import io.horizontalsystems.walletkit.modules.multiswap.SwapPopularTokens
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
import retrofit2.HttpException
import java.math.BigDecimal
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.core.chain.SpendPurpose
import io.horizontalsystems.walletkit.core.chain.spendBalance
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import kotlinx.coroutines.flow.StateFlow

/**
 * The CrossPay tab of the unified send screen: pay an EXACT amount of any provider-supported
 * token to an external address, funded from the wallet's token. The quote here is
 * display-only — the confirmation step commits its own order, so a stale figure can never
 * be funded.
 */
class CrossPayTabViewModel(
    val wallet: Wallet,
    /** The send screen's chain settings (coin control), shared with the other tabs. */
    private val chainSettingsFlow: StateFlow<SendChainSettings?>,
) : ViewModelUiState<CrossPayTabUiState>() {

    val tokenIn = wallet.token
    private val currency = App.currencyManager.baseCurrency
    private val fiatService = FiatService(App.marketKit)
    private val provider = MultiSwapProviderRegistry.uswap
    private val gson = Gson()

    private var providerReady = false
    private var tokenOut: Token? = null
    private var amountOut: BigDecimal? = null
    private var fiatAmountOut: BigDecimal? = null
    private var fiatAmountInputEnabled = false
    private var address: Address? = null
    private var addressOwner: AddressOwner? = null
    private var riskyAddress = false
    private var quote: CrossPayQuoteState? = null
    private var quoteJob: Job? = null
    private val chainPlugin = ChainRegistry[tokenIn.blockchainType]
    private var chainSettings: SendChainSettings? = chainSettingsFlow.value
    private var availableBalance: BigDecimal? = readBalance()

    init {
        fiatService.setCurrency(currency)

        // Picked synchronously, exactly like the swap screen's auto-pick: `uiState` is lazy,
        // so the selector is already filled on the first composed frame instead of flickering
        // in from a coroutine.
        defaultTokenOut()?.let { selectTokenOut(it) }

        viewModelScope.launch {
            fiatService.stateFlow.collect {
                val amountChanged = amountOut != it.amount
                amountOut = it.amount
                fiatAmountOut = it.fiatAmount
                fiatAmountInputEnabled = it.coinPrice != null && !it.coinPrice.expired
                emitState()
                if (amountChanged) {
                    scheduleQuote()
                }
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
            providerReady = true
            emitState()
            scheduleQuote()
        }

        // The source balance backs the insufficient-balance step; follow the adapter so it
        // stays current while the wallet syncs, and the settings so a narrowed selection of
        // outputs narrows it too.
        viewModelScope.launch {
            App.adapterManager.getAdapterForWallet<IBalanceAdapter>(wallet)
                ?.balanceUpdatedFlow
                ?.collectSafely {
                    availableBalance = readBalance()
                    emitState()
                }
        }
        viewModelScope.launch {
            chainSettingsFlow.collect {
                chainSettings = it
                availableBalance = readBalance()
                emitState()
            }
        }
    }

    // The chain narrows the balance to the outputs chosen in the settings, if any; otherwise
    // it is the balance the send form offers, which may need a step before it is spent.
    private fun readBalance() = chainPlugin?.sendAvailableBalance(tokenIn, chainSettings)
        ?: App.adapterManager.getAdapterForToken<IBalanceAdapter>(tokenIn)?.spendBalance(tokenIn)

    // Outputs narrowed by the settings are spent as chosen; no step applies to them.
    private fun spendStep(amount: BigDecimal): ISwapProviderAction? {
        if (chainPlugin?.sendAvailableBalance(tokenIn, chainSettings) != null) return null
        return chainPlugin?.spendStep(tokenIn, amount, SpendPurpose.Send)
    }

    // The swap screen's auto-pick, verbatim: the top entry of the context-aware Popular
    // Tokens list (native source → its chain's USDT, else USDT-ETH; token source → its
    // chain's native coin). Keeps CrossPay and swap presenting one behavior; a popular
    // token the provider cannot route just shows "not supported" on the quote row. The one
    // exception is a destination chain CrossPay never pays out on (a USDC-on-Stellar or
    // RLUSD-on-XRP wallet would otherwise open the tab on its own chain's native coin and an
    // error), so the pick skips those.
    private fun defaultTokenOut(): Token? =
        SwapPopularTokens.build(App.marketKit, tokenIn).firstOrNull { CrossPayManager.supportsDestination(it) }

    override fun createState() = CrossPayTabUiState(
        tokenIn = tokenIn,
        tokenOut = tokenOut,
        amountOut = amountOut,
        fiatAmountOut = fiatAmountOut,
        fiatAmountInputEnabled = fiatAmountInputEnabled,
        currency = currency,
        availableBalance = availableBalance,
        address = address,
        addressOwner = addressOwner,
        riskyAddress = riskyAddress,
        quote = quote,
        step = step(),
    )

    private fun step(): CrossPayStep {
        val amountOut = amountOut
        if (tokenOut == null) {
            return CrossPayStep.EnterAmount
        }

        // No amount can make an unsupported pair payable, so asking for one would mislead.
        (quote as? CrossPayQuoteState.Error)
            ?.takeIf { it.kind == CrossPayQuoteState.ErrorKind.NotSupported }
            ?.let { return CrossPayStep.QuoteError(it) }

        if (amountOut == null || amountOut <= BigDecimal.ZERO) {
            return CrossPayStep.EnterAmount
        }

        // The shortfall is against the DEPOSIT the quote asks for, not the entered amount —
        // those are different tokens.
        (quote as? CrossPayQuoteState.Success)?.let { quote ->
            spendStep(quote.sellAmount)?.let { return CrossPayStep.ActionRequired(it) }
            val balance = availableBalance
            if (balance != null && quote.sellAmount > balance) {
                return CrossPayStep.InsufficientBalance
            }
        }

        (quote as? CrossPayQuoteState.Error)?.let {
            return CrossPayStep.QuoteError(it)
        }

        if (address == null) {
            return CrossPayStep.EnterAddress
        }

        return if (quote is CrossPayQuoteState.Success) {
            CrossPayStep.Proceed
        } else {
            // Loading or not yet requested — everything else is filled, wait for the price.
            CrossPayStep.Quoting
        }
    }

    private fun selectTokenOut(token: Token) {
        tokenOut = token
        fiatService.setToken(token)
        // The entered amount means "of the previous token", and the address is validated
        // against the previous chain — neither may survive the switch.
        fiatService.setAmount(null)
        address = null
        addressOwner = null
        riskyAddress = false
        quote = null
    }

    fun onSelectTokenOut(token: Token) {
        if (tokenOut == token) return
        selectTokenOut(token)
        scheduleQuote()
    }

    fun onEnterAmount(amount: BigDecimal?) = fiatService.setAmount(amount)

    fun onEnterFiatAmount(amount: BigDecimal?) = fiatService.setFiatAmount(amount)

    fun onSelectAddress(address: Address, risky: Boolean, owner: AddressOwner?) {
        this.address = address
        this.riskyAddress = risky
        this.addressOwner = owner
        emitState()
    }

    /** The step offered by [CrossPayStep.ActionRequired] is done; its funds may have moved. */
    fun onActionCompleted() {
        availableBalance = readBalance()
        emitState()
    }

    private fun scheduleQuote() {
        quoteJob?.cancel()

        val tokenOut = tokenOut
        val amountOut = amountOut

        if (tokenOut == null) {
            quote = null
            emitState()
            return
        }

        pairError(tokenOut)?.let {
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

            ensureActive()
            quote = newQuote
            emitState()
        }
    }

    // Whether the pair is payable is known without an amount, so an unsupported one is
    // reported as soon as the token is picked rather than after the user types a figure.
    // Before the token catalog lands only the destination chain is judged: the sync
    // re-schedules on completion, and judging the pair earlier could flash a false refusal.
    private fun pairError(tokenOut: Token): CrossPayQuoteState.Error? {
        val supported = when {
            !CrossPayManager.supportsDestination(tokenOut) -> false
            !providerReady -> true
            else -> CrossPayManager.supportsPair(tokenIn, tokenOut, provider)
        }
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
        private val chainSettingsFlow: StateFlow<SendChainSettings?>,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CrossPayTabViewModel(wallet, chainSettingsFlow) as T
        }
    }

    companion object {
        private const val QUOTE_DEBOUNCE_MS = 500L
    }
}

data class CrossPayTabUiState(
    val tokenIn: Token,
    val tokenOut: Token?,
    val amountOut: BigDecimal?,
    val fiatAmountOut: BigDecimal?,
    val fiatAmountInputEnabled: Boolean,
    val currency: Currency,
    val availableBalance: BigDecimal?,
    val address: Address?,
    /** The contact or other wallet the recipient address belongs to, if any. */
    val addressOwner: AddressOwner?,
    val riskyAddress: Boolean,
    val quote: CrossPayQuoteState?,
    val step: CrossPayStep,
)

sealed class CrossPayStep {
    data object EnterAmount : CrossPayStep()
    data object EnterAddress : CrossPayStep()
    data object InsufficientBalance : CrossPayStep()
    data class QuoteError(val error: CrossPayQuoteState.Error) : CrossPayStep()
    data object Quoting : CrossPayStep()
    /** The deposit is covered only after a step such as shielding, started from the form. */
    data class ActionRequired(val action: ISwapProviderAction) : CrossPayStep()
    data object Proceed : CrossPayStep()
}

sealed interface CrossPayQuoteState {
    data object Loading : CrossPayQuoteState

    // What the sender pays in the wallet's token for the entered exact output.
    data class Success(val sellAmount: BigDecimal) : CrossPayQuoteState

    // The min/max figures are in the DESTINATION token — that is the amount field the user
    // can act on.
    data class Error(val kind: ErrorKind, val amount: BigDecimal? = null) : CrossPayQuoteState

    enum class ErrorKind { NotSupported, NoRoute, BelowMinimum, AboveMaximum, Network }
}
