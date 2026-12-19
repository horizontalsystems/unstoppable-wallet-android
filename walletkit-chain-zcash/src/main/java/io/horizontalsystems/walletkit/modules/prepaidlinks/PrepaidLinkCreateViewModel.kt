package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.Proposal
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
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
    private val store: PrepaidLinkStore,
) : ViewModelUiState<PrepaidLinkCreateUiState>() {

    private var amountText = ""
    private var message = ""
    private var messageFull = false
    private var step: PrepaidLinkCreateStep = PrepaidLinkCreateStep.Form
        set(value) {
            field = value
            emitState()
        }
    private var job: Job? = null
    private val busy get() = job?.isActive == true

    override fun createState(): PrepaidLinkCreateUiState {
        val amount = PrepaidLinkAmounts.parse(amountText)
        val available = adapter?.availableBalance
        return PrepaidLinkCreateUiState(
            amountText = amountText,
            amount = amount,
            available = available,
            amountError = amountErrorOf(amountText, amount, available),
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

    /** Fills in the largest link this wallet's ZEC pays for, after the redeem and network fees. */
    fun onClickMax() {
        val adapter = adapter
        if (adapter == null || busy || step != PrepaidLinkCreateStep.Form) return
        job = viewModelScope.launch {
            val max = attempt { withContext(Dispatchers.IO) { maxLinkAmount(adapter) } }.getOrNull()
            if (max != null && max >= PrepaidLinkAmounts.MIN_AMOUNT) {
                amountText = max.toPlainString()
                emitState()
            }
        }
    }

    fun onClickContinue() {
        val adapter = adapter
        val amount = PrepaidLinkAmounts.parse(amountText)
        if (adapter == null || amount == null || busy) return
        if (amountErrorOf(amountText, amount, adapter.availableBalance) != null) return
        job = viewModelScope.launch {
            step = PrepaidLinkCreateStep.Preparing
            val message = message.trim().ifEmpty { null }
            step = attempt { withContext(Dispatchers.IO) { confirmStep(adapter, amount, message) } }
                .getOrElse { PrepaidLinkCreateStep.Failed(createErrorOf(it)) }
        }
    }

    fun onClickEdit() {
        if (!busy && (step is PrepaidLinkCreateStep.Confirm || step is PrepaidLinkCreateStep.Failed)) {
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

// Nothing is saved yet: the record is written when the user pays, so backing out leaves no trace.
private suspend fun confirmStep(adapter: ZcashAdapter, amount: BigDecimal, message: String?): PrepaidLinkCreateStep.Confirm {
    val record = newLink(adapter, amount, message)
    val proposal = adapter.proposeTransfer(PrepaidLinkAmounts.fundingAmount(amount), record.address, "")
    val fee = proposal.totalFeeRequired().convertZatoshiToZec(PrepaidLinkAmounts.ZEC_DECIMALS)
    return PrepaidLinkCreateStep.Confirm(record, amount, PrepaidLinkAmounts.REDEEM_FEE_RESERVE, fee, proposal)
}

private suspend fun newLink(adapter: ZcashAdapter, amount: BigDecimal, message: String?): PrepaidLinkRecord {
    // The birthday is the tip before funding, so the recipient's scan starts below the payment.
    val birthday = adapter.networkHeight ?: throw PrepaidLinkCreateException.NotSynced
    val secret = PrepaidLinkSecret.generate()
    try {
        val link = PrepaidLinkBuilder.build(secret.bytes, birthday, amount, message)
        val address = PrepaidLinkWallet.fundingAddressOf(link, secret.bytes, PREPAID_LINK_NETWORK)
            ?: throw PrepaidLinkCreateException.LinkMismatch
        return PrepaidLinkRecord(
            id = UUID.randomUUID().toString(),
            link = link,
            address = address,
            amount = amount.toPlainString(),
            description = message,
            createdAt = System.currentTimeMillis(),
            state = PrepaidLinkState.Sending,
        )
    } finally {
        secret.wipe()
    }
}

// A wallet's fee grows with the notes a transfer spends, so the fee is re-proposed until the
// largest link and its fee agree. A proposal the balance cannot cover raises the fee by one action.
private suspend fun maxLinkAmount(adapter: ZcashAdapter): BigDecimal? {
    val available = adapter.availableBalance
    var fee = MIN_TRANSFER_FEE
    var max: BigDecimal? = null
    var rounds = 0
    while (max == null && rounds < MAX_FEE_ROUNDS) {
        val amount = (available - PrepaidLinkAmounts.REDEEM_FEE_RESERVE - fee)
            .setScale(PrepaidLinkAmounts.ZEC_DECIMALS, RoundingMode.DOWN)
        if (amount < PrepaidLinkAmounts.MIN_AMOUNT) break
        val proposedFee = attempt { adapter.fee(PrepaidLinkAmounts.fundingAmount(amount), adapter.receiveAddress, "") }
            .onFailure { Timber.w("Prepaid link max fee proposal failed: %s", it::class.java.simpleName) }
            .getOrNull()
        when {
            proposedFee == null -> fee += ACTION_FEE
            proposedFee <= fee -> max = amount
            else -> fee = proposedFee
        }
        rounds++
    }
    return max
}

// ZIP 317: 5,000 zats per logical action, and never fewer than two actions.
private val ACTION_FEE = BigDecimal("0.00005")
private val MIN_TRANSFER_FEE = BigDecimal("0.0001")
private const val MAX_FEE_ROUNDS = 6

private fun amountErrorOf(text: String, amount: BigDecimal?, available: BigDecimal?): PrepaidLinkAmountError? =
    when {
        text.isBlank() -> null
        amount == null -> PrepaidLinkAmountError.Invalid
        available != null && PrepaidLinkAmounts.fundingAmount(amount) > available -> PrepaidLinkAmountError.InsufficientBalance
        else -> null
    }

// The new link's key is in scope wherever this runs: only the error type is logged.
internal fun createErrorOf(e: Throwable): PrepaidLinkCreateError {
    Timber.w("Prepaid link creation failed: %s", e::class.java.simpleName)
    return when (e) {
        PrepaidLinkCreateException.NotSynced -> PrepaidLinkCreateError.NotSynced
        PrepaidLinkCreateException.LinkMismatch -> PrepaidLinkCreateError.LinkMismatch
        PrepaidLinkCreateException.NotSaved -> PrepaidLinkCreateError.NotSent
        else -> PrepaidLinkCreateError.Unknown
    }
}

internal sealed class PrepaidLinkCreateException : Exception() {
    data object NotSynced : PrepaidLinkCreateException()
    data object LinkMismatch : PrepaidLinkCreateException()
    data object NotSaved : PrepaidLinkCreateException()
}

data class PrepaidLinkCreateUiState(
    val amountText: String,
    val amount: BigDecimal?,
    val available: BigDecimal?,
    val amountError: PrepaidLinkAmountError?,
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
    data class Funded(val linkId: String) : PrepaidLinkCreateStep
    data class Failed(val error: PrepaidLinkCreateError) : PrepaidLinkCreateStep
}

enum class PrepaidLinkAmountError { Invalid, InsufficientBalance }

enum class PrepaidLinkCreateError { NotSynced, LinkMismatch, NotSent, Unknown }
