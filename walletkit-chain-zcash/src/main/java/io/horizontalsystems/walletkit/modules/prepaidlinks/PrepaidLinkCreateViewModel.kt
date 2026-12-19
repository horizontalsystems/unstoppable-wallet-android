package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.Proposal
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.crosspay.CrossPayConfirmationPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.math.BigDecimal
import java.math.RoundingMode
import java.util.UUID

class PrepaidLinkCreateViewModel(
    private val adapter: ZcashAdapter?,
    private val zecWallet: Wallet?,
    private val store: PrepaidLinkStore,
) : ViewModelUiState<PrepaidLinkCreateUiState>() {

    val zecToken: Token? get() = zecWallet?.token
    val coinPaymentInput: CrossPayConfirmationPage.Input?
        get() = (step as? PrepaidLinkCreateStep.PayWithCoin)?.input

    // The wallet that pays through CrossPay; null pays with this wallet's own ZEC.
    private var payWallet: Wallet? = if (adapter?.availableBalance?.signum() == 1) null else mostValuableOtherWallet(zecWallet)
    private var amountText = ""
    private var orderCheckFailed = false

    // The text a unit switch put in the field and the exact ZEC it stands for, so switching back
    // and forth never drifts through the rounding of a displayed fiat or coin amount.
    private var switched: Pair<String, BigDecimal>? = null
    private var amountUnit = PrepaidLinkAmountUnit.Zec
    private var message = ""
    private var messageFull = false
    private var step: PrepaidLinkCreateStep = PrepaidLinkCreateStep.Form
        set(value) {
            field = value
            emitState()
        }
    private var job: Job? = null
    private val busy get() = job?.isActive == true

    // Max works out what this wallet's own ZEC pays for, so it is offered only while paying with ZEC.
    private val canFillMax get() = payWallet == null && !busy && step == PrepaidLinkCreateStep.Form

    // Another coin's balance is checked by the CrossPay screen, against its own quote.
    private val zecAvailable get() = if (payWallet == null) adapter?.availableBalance else null
    private val prices get() = pricesOf(zecWallet?.token, payWallet?.token)
    private val typedZec: BigDecimal?
        get() = typedZecOf(amountText, switched, amountUnit, prices)

    override fun createState(): PrepaidLinkCreateUiState {
        val prices = prices
        val amount = typedZec
        val units = PrepaidLinkAmounts.units(prices)
        return PrepaidLinkCreateUiState(
            amountText = amountText,
            amountUnit = amountUnit,
            unitCodes = unitCodesOf(payWallet?.token),
            canSwitchUnit = units.size > 1,
            otherUnits = amount?.let { zec ->
                units.filter { it != amountUnit }.mapNotNull { unit -> PrepaidLinkAmounts.fromZec(zec, unit, prices)?.let { it to unit } }
            }.orEmpty(),
            amount = amount,
            available = zecAvailable,
            amountError = amountErrorOf(amountText, amount, zecAvailable),
            payCoin = payWallet?.token?.coin?.code,
            orderCheckFailed = orderCheckFailed,
            message = message,
            messageFull = messageFull,
            step = step,
        )
    }

    fun onAmountChange(text: String) {
        amountText = text
        emitState()
    }

    /** Takes [text] as the message only while it fits in a code; a longer edit is not applied. */
    fun onMessageChange(text: String) {
        messageFull = !PrepaidLinkText.fits(text)
        if (!messageFull) message = text
        emitState()
    }

    /** Moves to the next unit the prices allow, keeping the link's ZEC amount. */
    fun onSwitchUnit() {
        val prices = prices
        val units = PrepaidLinkAmounts.units(prices)
        val next = units[(units.indexOf(amountUnit) + 1) % units.size]
        val zec = typedZec
        val text = zec?.let { PrepaidLinkAmounts.fromZec(it, next, prices)?.toPlainString() }
        if (zec != null && text != null) {
            amountText = text
            switched = text to zec
        }
        amountUnit = next
        emitState()
    }

    /** Pays with [token] through CrossPay, or with this wallet's ZEC when [token] is ZEC. */
    fun onSelectPayToken(token: Token) {
        payWallet = App.walletManager.activeWallets.firstOrNull { it.token == token }?.takeIf { it.token != zecWallet?.token }
        if (amountUnit == PrepaidLinkAmountUnit.PayCoin) {
            amountUnit = PrepaidLinkAmountUnit.Zec
            amountText = ""
        }
        emitState()
    }

    /** Fills in the largest link this wallet's ZEC pays for, after the redeem and network fees. */
    fun onClickMax() {
        val adapter = adapter
        if (adapter == null || !canFillMax) return
        job = viewModelScope.launch {
            val max = attempt {
                withContext(Dispatchers.IO) {
                    maxLinkAmount(adapter.availableBalance) { amount ->
                        attempt { adapter.fee(PrepaidLinkAmounts.fundingAmount(amount), adapter.receiveAddress, "") }
                            .onFailure { Timber.w("Prepaid link max fee proposal failed: %s", it::class.java.simpleName) }
                            .getOrNull()
                    }
                }
            }.getOrNull()
            if (max != null && max >= PrepaidLinkAmounts.MIN_AMOUNT) {
                amountUnit = PrepaidLinkAmountUnit.Zec
                amountText = max.toPlainString()
                emitState()
            }
        }
    }

    fun onClickContinue() {
        val adapter = adapter
        val amount = typedZec
        if (adapter == null || amount == null || busy) return
        if (amountErrorOf(amountText, amount, zecAvailable) != null) return
        val payWallet = payWallet
        val zecWallet = zecWallet
        job = viewModelScope.launch {
            step = PrepaidLinkCreateStep.Preparing
            val message = message.trim().ifEmpty { null }
            step = attempt {
                withContext(Dispatchers.IO) {
                    if (payWallet != null && zecWallet != null) {
                        coinPaymentStep(adapter, store, LinkDraft(amount, message, zecWallet.account.id), payWallet, zecWallet)
                    } else {
                        confirmStep(adapter, LinkDraft(amount, message, zecWallet?.account?.id))
                    }
                }
            }.getOrElse { PrepaidLinkCreateStep.Failed(createErrorOf(it)) }
        }
    }

    /**
     * Whether the link's CrossPay screen may open again. Once an order exists for the link, a second
     * one would pay it twice, so the link moves on to paying instead.
     */
    suspend fun mayReopenCoinPayment(): Boolean {
        val pay = step as? PrepaidLinkCreateStep.PayWithCoin ?: return false
        // An unreadable swap history is no proof that no order exists, so the screen stays closed.
        val ordered = withContext(Dispatchers.IO) { attempt { PrepaidLinkCoinPayment.hasOrder(pay.input.recipient) }.getOrNull() }
        if (ordered == true) {
            withContext(Dispatchers.IO) {
                attempt { store.update(pay.linkId) { if (it.state == PrepaidLinkState.Created) it.copy(state = PrepaidLinkState.Paying) else it } }
            }
            step = PrepaidLinkCreateStep.Funded(pay.linkId)
        }
        orderCheckFailed = ordered == null
        emitState()
        return ordered == false
    }

    /** The CrossPay screen's outcome for the link it was opened for. */
    fun onCoinPaymentResult(success: Boolean) {
        val pay = step as? PrepaidLinkCreateStep.PayWithCoin ?: return
        if (!success) return
        val coin = payWallet?.token?.coin?.code
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                // Only a link still waiting for its order moves; one its order already settled keeps that state.
                attempt {
                    store.update(pay.linkId) {
                        if (it.state == PrepaidLinkState.Created) it.copy(state = PrepaidLinkState.Paying, payCoinCode = it.payCoinCode ?: coin) else it
                    }
                }
            }
            step = PrepaidLinkCreateStep.Funded(pay.linkId)
        }
    }

    fun onClickEdit() {
        val editable = step is PrepaidLinkCreateStep.Confirm || step is PrepaidLinkCreateStep.Failed
        if (!busy && editable) {
            step = PrepaidLinkCreateStep.Form
        }
    }

    fun onClickPay() {
        val adapter = adapter
        val confirm = step as? PrepaidLinkCreateStep.Confirm
        if (adapter == null || confirm == null || busy) return
        job = viewModelScope.launch {
            step = PrepaidLinkCreateStep.Funding
            // Once the record is saved the send must run to its end, even if the screen goes away.
            step = withContext(Dispatchers.IO + NonCancellable) { fund(adapter, store, confirm) }
        }
    }
}

private class LinkDraft(val amount: BigDecimal, val message: String?, val accountId: String?)

/**
 * Saves the link before its CrossPay screen opens, since an order placed there pays this address
 * even if the app is closed before the screen reports back.
 */
private suspend fun coinPaymentStep(
    adapter: ZcashAdapter,
    store: PrepaidLinkStore,
    draft: LinkDraft,
    payWallet: Wallet,
    zecWallet: Wallet,
): PrepaidLinkCreateStep.PayWithCoin {
    val funding = PrepaidLinkAmounts.fundingAmount(draft.amount)
    routeError(PrepaidLinkCoinPayment.route(payWallet.token, zecWallet.token, funding))?.let { throw it }
    val record = newLink(adapter, draft, PrepaidLinkState.Created)
        .copy(payCoinCode = payWallet.token.coin.code)
    attempt { store.save(record) }.getOrElse { throw PrepaidLinkCreateException.NotSaved }
    return PrepaidLinkCreateStep.PayWithCoin(record.id, CrossPayConfirmationPage.Input(payWallet, zecWallet.token, record.address, funding))
}

private fun routeError(route: PrepaidLinkCoinPayment.Route): PrepaidLinkCreateException? = when (route) {
    PrepaidLinkCoinPayment.Route.TransparentOnly -> PrepaidLinkCreateException.TransparentRoute
    PrepaidLinkCoinPayment.Route.Unsupported -> PrepaidLinkCreateException.CoinUnsupported
    PrepaidLinkCoinPayment.Route.Refused -> PrepaidLinkCreateException.RouteRefused
    // CrossPay picks its own route and doesn't check it against the link's address, so an
    // unchecked route is never paid.
    PrepaidLinkCoinPayment.Route.Unknown -> PrepaidLinkCreateException.RouteUnknown
    PrepaidLinkCoinPayment.Route.Shielded -> null
}

// Nothing is saved yet: the record is written when the user pays, so backing out leaves no trace.
private suspend fun confirmStep(adapter: ZcashAdapter, draft: LinkDraft): PrepaidLinkCreateStep.Confirm {
    val amount = draft.amount
    val record = newLink(adapter, draft, PrepaidLinkState.Sending)
    val proposal = adapter.proposeTransfer(PrepaidLinkAmounts.fundingAmount(amount), record.address, "")
    val fee = proposal.totalFeeRequired().convertZatoshiToZec(PrepaidLinkAmounts.ZEC_DECIMALS)
    return PrepaidLinkCreateStep.Confirm(record, amount, PrepaidLinkAmounts.REDEEM_FEE_RESERVE, fee, proposal)
}

private suspend fun newLink(adapter: ZcashAdapter, draft: LinkDraft, state: PrepaidLinkState): PrepaidLinkRecord {
    // The birthday is the tip before funding, so the recipient's scan starts below the payment.
    val birthday = adapter.networkHeight ?: throw PrepaidLinkCreateException.NotSynced
    val secret = PrepaidLinkSecret.generate()
    try {
        val link = PrepaidLinkBuilder.build(secret.bytes, birthday, draft.amount, draft.message)
        val address = PrepaidLinkWallet.fundingAddressOf(link, secret.bytes, PREPAID_LINK_NETWORK)
            ?: throw PrepaidLinkCreateException.LinkMismatch
        return PrepaidLinkRecord(
            id = UUID.randomUUID().toString(),
            link = link,
            address = address,
            amount = draft.amount.toPlainString(),
            description = draft.message,
            createdAt = System.currentTimeMillis(),
            state = state,
            accountId = draft.accountId,
        )
    } finally {
        secret.wipe()
    }
}

/**
 * The ZEC amount [text] stands for. Right after a unit switch the field shows a rounded figure, so
 * the exact amount the switch kept is used while the text is unchanged.
 */
internal fun typedZecOf(
    text: String,
    switched: Pair<String, BigDecimal>?,
    unit: PrepaidLinkAmountUnit,
    prices: PrepaidLinkPrices,
): BigDecimal? = switched?.takeIf { it.first == text }?.second ?: PrepaidLinkAmounts.toZec(text, unit, prices)

// A wallet's fee grows with the notes a transfer spends, so the fee is re-proposed until the
// largest link and its fee agree. A proposal the balance cannot cover raises the fee by one action.
internal suspend fun maxLinkAmount(available: BigDecimal, feeFor: suspend (BigDecimal) -> BigDecimal?): BigDecimal? {
    var fee = PrepaidLinkAmounts.MIN_TRANSFER_FEE
    var max: BigDecimal? = null
    var rounds = 0
    while (max == null && rounds < MAX_FEE_ROUNDS) {
        val amount = (available - PrepaidLinkAmounts.REDEEM_FEE_RESERVE - fee)
            .setScale(PrepaidLinkAmounts.ZEC_DECIMALS, RoundingMode.DOWN)
        if (amount < PrepaidLinkAmounts.MIN_AMOUNT) break
        val proposedFee = feeFor(amount)
        when {
            proposedFee == null -> fee += PrepaidLinkAmounts.ACTION_FEE
            proposedFee <= fee -> max = amount
            else -> fee = proposedFee
        }
        rounds++
    }
    return max
}

private fun pricesOf(zecToken: Token?, payToken: Token?): PrepaidLinkPrices {
    val currency = App.currencyManager.baseCurrency.code
    fun price(token: Token?) = token?.let { App.marketKit.coinPrice(it.coin.uid, currency)?.value }
    return PrepaidLinkPrices(zec = price(zecToken), payCoin = price(payToken))
}

private fun unitCodesOf(payToken: Token?) = mapOf(
    PrepaidLinkAmountUnit.Zec to "ZEC",
    PrepaidLinkAmountUnit.Fiat to App.currencyManager.baseCurrency.code,
    PrepaidLinkAmountUnit.PayCoin to payToken?.coin?.code.orEmpty(),
)

// With no ZEC to pay from, the form starts on the coin worth the most in this wallet.
private fun mostValuableOtherWallet(zecWallet: Wallet?): Wallet? {
    val currency = App.currencyManager.baseCurrency.code
    return App.walletManager.activeWallets
        .filter { it.token != zecWallet?.token }
        .map { wallet ->
            val available = App.adapterManager.getBalanceAdapterForWallet(wallet)?.balanceData?.available
            val price = App.marketKit.coinPrice(wallet.token.coin.uid, currency)?.value
            wallet to (available ?: BigDecimal.ZERO) * (price ?: BigDecimal.ZERO)
        }
        .filter { it.second.signum() == 1 }
        .maxByOrNull { it.second }
        ?.first
}

private const val MAX_FEE_ROUNDS = 6

internal fun amountErrorOf(text: String, amount: BigDecimal?, available: BigDecimal?): PrepaidLinkAmountError? =
    when {
        text.isBlank() -> null
        amount == null -> PrepaidLinkAmountError.Invalid
        // The funding transaction's own fee is at least the ZIP 317 minimum; confirm shows the real one.
        available != null && PrepaidLinkAmounts.fundingAmount(amount) + PrepaidLinkAmounts.MIN_TRANSFER_FEE > available -> PrepaidLinkAmountError.InsufficientBalance
        else -> null
    }

// The new link's key is in scope wherever this runs: only the error type is logged.
internal fun createErrorOf(e: Throwable): PrepaidLinkCreateError {
    Timber.w("Prepaid link creation failed: %s", e::class.java.simpleName)
    return when (e) {
        PrepaidLinkCreateException.NotSynced -> PrepaidLinkCreateError.NotSynced
        PrepaidLinkCreateException.LinkMismatch -> PrepaidLinkCreateError.LinkMismatch
        PrepaidLinkCreateException.NotSaved -> PrepaidLinkCreateError.NotSent
        PrepaidLinkCreateException.TransparentRoute -> PrepaidLinkCreateError.TransparentRoute
        PrepaidLinkCreateException.CoinUnsupported -> PrepaidLinkCreateError.CoinUnsupported
        PrepaidLinkCreateException.RouteUnknown -> PrepaidLinkCreateError.RouteUnknown
        PrepaidLinkCreateException.RouteRefused -> PrepaidLinkCreateError.RouteRefused
        else -> PrepaidLinkCreateError.Unknown
    }
}

internal sealed class PrepaidLinkCreateException : Exception() {
    data object NotSynced : PrepaidLinkCreateException()
    data object LinkMismatch : PrepaidLinkCreateException()
    data object NotSaved : PrepaidLinkCreateException()
    data object TransparentRoute : PrepaidLinkCreateException()
    data object CoinUnsupported : PrepaidLinkCreateException()
    data object RouteUnknown : PrepaidLinkCreateException()
    data object RouteRefused : PrepaidLinkCreateException()
}

data class PrepaidLinkCreateUiState(
    val amountText: String,
    val amountUnit: PrepaidLinkAmountUnit,
    val unitCodes: Map<PrepaidLinkAmountUnit, String>,
    val canSwitchUnit: Boolean,
    // The link amount in the units not being typed, for display.
    val otherUnits: List<Pair<BigDecimal, PrepaidLinkAmountUnit>>,
    // The link's ZEC amount, whatever unit it is typed in.
    val amount: BigDecimal?,
    // This wallet's spendable ZEC; null while another coin pays.
    val available: BigDecimal?,
    val amountError: PrepaidLinkAmountError?,
    // The coin CrossPay pays with; null pays with ZEC.
    val payCoin: String?,
    // The swap history could not be read, so the CrossPay screen stayed closed.
    val orderCheckFailed: Boolean,
    val message: String,
    // The typed text was longer than a code can carry, so the message stops short of it.
    val messageFull: Boolean,
    val step: PrepaidLinkCreateStep,
)

sealed interface PrepaidLinkCreateStep {
    data object Form : PrepaidLinkCreateStep
    data object Preparing : PrepaidLinkCreateStep
    data class Confirm(
        // Held in memory only until the user pays; it carries the link's key.
        val record: PrepaidLinkRecord,
        val amount: BigDecimal,
        val reserve: BigDecimal,
        val fee: BigDecimal,
        val proposal: Proposal,
    ) : PrepaidLinkCreateStep
    data object Funding : PrepaidLinkCreateStep

    // Saved and waiting on its CrossPay screen; the user can open it again from here.
    data class PayWithCoin(val linkId: String, val input: CrossPayConfirmationPage.Input) : PrepaidLinkCreateStep
    data class Funded(val linkId: String) : PrepaidLinkCreateStep
    data class Failed(val error: PrepaidLinkCreateError) : PrepaidLinkCreateStep
}

enum class PrepaidLinkAmountError { Invalid, InsufficientBalance }

enum class PrepaidLinkCreateError { NotSynced, LinkMismatch, NotSent, TransparentRoute, CoinUnsupported, RouteUnknown, RouteRefused, Unknown }
