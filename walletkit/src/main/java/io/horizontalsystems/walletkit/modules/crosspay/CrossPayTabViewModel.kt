package io.horizontalsystems.walletkit.modules.crosspay

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.google.gson.Gson
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SpendPurpose
import io.horizontalsystems.walletkit.core.chain.spendBalance
import io.horizontalsystems.walletkit.core.collectSafely
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.enteraddress.AddressOwner
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.multiswap.SwapPopularTokens
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import io.horizontalsystems.walletkit.modules.multiswap.providers.IMultiSwapProvider
import io.horizontalsystems.walletkit.modules.multiswap.providers.MultiSwapProviderRegistry
import io.horizontalsystems.walletkit.modules.multiswap.providers.UnstoppableAPI
import io.horizontalsystems.walletkit.modules.send.v2.SendRecipient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.math.BigDecimal

/**
 * The CrossPay tab of the swap screen: the recipient gets an EXACT amount of the token chosen
 * for them, and the user pays for it with another token of their choice. The quote here is
 * display-only — the confirmation step commits its own order, so a stale figure can never be
 * funded.
 */
class CrossPayTabViewModel(
    /** The token the recipient receives, when the screen was opened for one. */
    initialTokenOut: Token?,
    /** The token to pay with, when the screen was opened for one. */
    initialTokenIn: Token?,
) : ViewModelUiState<CrossPayTabUiState>() {

    private var tokenOut: Token? = initialTokenOut
    private val currency = App.currencyManager.baseCurrency
    private val fiatService = FiatService(App.marketKit)
    private val provider = MultiSwapProviderRegistry.uswap
    private val gson = Gson()

    private var providerReady = false
    // The token that pays, and the wallet holding it. A token picked from outside the user's
    // wallets has none and cannot fund anything.
    private var tokenIn: Token? = initialTokenIn?.takeIf { it != initialTokenOut }
    private var payWallet: Wallet? = walletOf(tokenIn)
    private var amountOut: BigDecimal? = null
    private var fiatAmountOut: BigDecimal? = null
    private var fiatAmountInputEnabled = false
    private var recipient: SendRecipient? = null
    private var quote: CrossPayQuoteState? = null
    private var quoteJob: Job? = null
    private var availableBalance: BigDecimal? = null
    private var balanceJob: Job? = null

    init {
        fiatService.setCurrency(currency)
        fiatService.setToken(tokenOut)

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

        if (tokenOut == null) {
            viewModelScope.launch(Dispatchers.IO) {
                val token = defaultTokenOut()
                withContext(Dispatchers.Main) {
                    // The user may have picked a token while the default was looked up.
                    if (tokenOut == null && token != tokenIn) {
                        applyTokenOut(token)
                    }
                }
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
    // may need a step before it is spent.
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
            tokenOutSelected = tokenOut != null,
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

    // The first of the swap screen's Popular Tokens, as the Standard tab starts with, in the
    // user's own derivation when they hold the coin.
    private fun defaultTokenOut(): Token? {
        val marketKit = App.marketKit
        return SwapPopularTokens.build(marketKit, null).firstOrNull()
            ?.let { heldVariant(it, App.walletManager.activeWallets.map { wallet -> wallet.token }) }
            ?: marketKit.token(TokenQuery(BlockchainType.Bitcoin, TokenType.Derived(TokenType.Derivation.Bip84)))
    }

    private fun applyTokenOut(token: Token?) {
        if (!keepsRecipient(tokenOut, token)) {
            recipient = null
        }
        tokenOut = token
        // Paying with the token the recipient gets is a plain send.
        if (tokenIn == token) {
            tokenIn = null
            payWallet = null
            observeBalance()
        }
        quote = null
        fiatService.setToken(token)
        emitState()
        scheduleQuote()
    }

    fun onSelectTokenOut(token: Token) {
        if (tokenOut == token) return
        applyTokenOut(token)
    }

    fun onSelectTokenIn(picked: Token) {
        // The picker's Popular Tokens are canonical variants; the user pays from the one they hold.
        val token = heldVariant(picked, App.walletManager.activeWallets.map { it.token })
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
        this.recipient = recipient
        emitState()
    }

    /** The payment was sent: the form is ready for another one to the same recipient. */
    fun onPaymentSent() {
        fiatService.setAmount(null)
    }

    /** The step offered by [CrossPayStep.ActionRequired] is done; its funds may have moved. */
    fun onActionCompleted() {
        availableBalance = readBalance()
        emitState()
    }

    private fun scheduleQuote() {
        quoteJob?.cancel()

        val tokenIn = tokenIn
        val tokenOut = tokenOut
        val amountOut = amountOut

        if (tokenOut == null) {
            quote = null
            emitState()
            return
        }

        pairError(tokenIn, tokenOut)?.let {
            quote = it
            emitState()
            return
        }

        if (tokenIn == null || amountOut == null || amountOut <= BigDecimal.ZERO) {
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
    // reported as soon as the token is picked rather than after the user types a figure: a
    // token CrossPay cannot pay out at all before a token to pay with is even picked.
    // Before the token catalog lands no pair is judged: the sync re-schedules on completion,
    // and judging the pair earlier could flash a false refusal.
    private fun pairError(tokenIn: Token?, tokenOut: Token): CrossPayQuoteState.Error? {
        val supported = when {
            !CrossPayManager.supportsDestination(tokenOut) -> false
            tokenIn == null || !providerReady -> true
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
        private val tokenOut: Token?,
        private val tokenIn: Token?,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CrossPayTabViewModel(tokenOut, tokenIn) as T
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
    /** The token the recipient receives; null until the default is resolved. */
    val tokenOut: Token?,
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
    /** The token the recipient receives is not chosen yet. */
    data object SelectTokenOut : CrossPayStep()
    data object EnterAmount : CrossPayStep()
    /** The token to pay with is not chosen yet. */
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
 * What the form waits for next, in the order the user is asked for it: the token the
 * recipient gets, its amount, the recipient's address, the token to pay with, then whatever
 * the quote says about paying [amountOut] with that token. [availableBalance] and [spendStep]
 * are the paying token's.
 */
/**
 * The variant of [token] among [held]: the token itself, else another of the same coin on
 * the same blockchain (another derivation, say), else [token] as it is.
 */
internal fun heldVariant(token: Token, held: List<Token>): Token =
    held.firstOrNull { it == token }
        ?: held.firstOrNull { it.coin.uid == token.coin.uid && it.blockchainType == token.blockchainType }
        ?: token

/**
 * Whether the recipient chosen for [from] stays when the token to buy becomes [to]. An
 * address is entered and checked for one token, so it stays only while that token does.
 */
internal fun keepsRecipient(from: Token?, to: Token?): Boolean = from == to

internal fun crossPayStep(
    tokenOutSelected: Boolean,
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
        !tokenOutSelected -> CrossPayStep.SelectTokenOut
        error?.kind == CrossPayQuoteState.ErrorKind.NotSupported -> CrossPayStep.QuoteError(error)
        amountOut == null || amountOut <= BigDecimal.ZERO -> CrossPayStep.EnterAmount
        !hasAddress -> CrossPayStep.EnterAddress
        !tokenSelected -> CrossPayStep.SelectToken
        success != null -> fundingStep(success.sellAmount, hasPayWallet, availableBalance, spendStep)
            ?: CrossPayStep.Proceed

        error != null -> CrossPayStep.QuoteError(error)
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
