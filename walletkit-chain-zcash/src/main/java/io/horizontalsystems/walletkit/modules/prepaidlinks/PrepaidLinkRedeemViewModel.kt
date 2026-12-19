package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import androidx.lifecycle.viewModelScope
import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.exception.GiftCardException
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.GiftCard
import cash.z.ecc.android.sdk.model.RecipientAddress
import cash.z.ecc.android.sdk.model.Zatoshi
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import io.horizontalsystems.walletkit.chain.zcash.ZnsName
import io.horizontalsystems.walletkit.chain.zcash.ZnsResolver
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.entities.Account
import java.math.BigDecimal
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

class PrepaidLinkRedeemViewModel(
    private val context: Context,
    private val link: String?,
    private val hasZcashWallet: suspend () -> Boolean,
    private val findAdapter: () -> ZcashAdapter?,
    private val endpoint: LightWalletEndpoint,
    private val isTorEnabled: Boolean,
    private val znsResolver: ZnsResolver,
    private val redeemingAccount: () -> Account?,
    private val saveReceipt: (PrepaidLinkReceipt) -> Unit = PrepaidLinkStore.instance::saveReceipt,
) : ViewModelUiState<PrepaidLinkRedeemUiState>() {

    private var adapter: ZcashAdapter? = null

    // Taken with the adapter, so a receipt names the account whose wallet the funds went to.
    private var account: Account? = null
    private var card: GiftCard? = null
    private var redeemer: GiftCardRedeemer? = null
    private var job: Job? = null

    private var step: RedeemStep = RedeemStep.Checking
    private var description: String? = null

    // What the sender says the link gives, an upper bound on what a confirming link shows.
    private var statedAmount: BigDecimal? = null
    private var ready: RedeemStep.Ready? = null
    private var nameText = ""
    private var holdsWalletLock = false

    // A re-check of a confirming link keeps the Pending step on screen, so it is shown by itself.
    private var rechecking = false

    override fun createState() = PrepaidLinkRedeemUiState(
        step = step,
        description = description,
        nameText = nameText,
        rechecking = rechecking,
    )

    init {
        job = viewModelScope.launch { open() }
    }

    fun onClickCheckAgain() {
        if (job?.isActive == true && step !is RedeemStep.Pending && step != RedeemStep.BeingRedeemed) return
        val previous = job
        previous?.cancel()
        job = viewModelScope.launch {
            // A cancelled check keeps blocking on IO until the SDK returns, even if this one is cancelled.
            withContext(NonCancellable) { previous?.join() }
            val redeemer = redeemer
            if (redeemer == null) open() else check(redeemer)
        }
    }

    fun onClickRedeem() {
        val redeemer = redeemer
        val adapter = adapter
        if (redeemer == null || adapter == null || job?.isActive == true) return
        job = viewModelScope.launch { redeemTo(redeemer, adapter.receiveAddress, adapter.redeemDestination, null) }
    }

    /** Sending to a Zcash name: enter it, look it up, show the address, then send on confirm. */
    fun onForward(action: ForwardAction) {
        val ready = ready ?: return
        if (job?.isActive == true) return
        when (action) {
            ForwardAction.Start, ForwardAction.Edit -> update(RedeemStep.ForwardEntry(ready, null))
            ForwardAction.Cancel -> update(ready)
            is ForwardAction.NameChange -> {
                nameText = action.text
                if (step is RedeemStep.ForwardEntry) update(RedeemStep.ForwardEntry(ready, null))
            }
            ForwardAction.LookUp -> job = viewModelScope.launch { lookUp(ready) }
            ForwardAction.Confirm -> {
                val redeemer = redeemer
                // Sends to the address on screen, which the user has checked.
                val target = (step as? RedeemStep.ForwardConfirm)?.target
                if (redeemer != null && target != null) {
                    job = viewModelScope.launch { redeemTo(redeemer, target.address, null, target.name) }
                }
            }
        }
    }

    private suspend fun lookUp(ready: RedeemStep.Ready) {
        val name = ZnsName.normalize(nameText)
        if (name == null) {
            update(RedeemStep.ForwardEntry(ready, ForwardError.InvalidName))
            return
        }
        update(RedeemStep.Resolving(ready))
        attempt {
            withContext(Dispatchers.IO) {
                znsResolver.resolve(name)?.also { RecipientAddress.new(it, PREPAID_LINK_NETWORK) }
            }
        }.onSuccess { address ->
            update(forwardStepOf(ready, nameText.trim().lowercase(), address))
        }.onFailure {
            Timber.w("Prepaid link name lookup failed: %s", it::class.java.simpleName)
            update(RedeemStep.ForwardEntry(ready, ForwardError.LookupFailed))
        }
    }

    // A main-wallet destination lets the main wallet record the incoming transaction at once.
    private suspend fun redeemTo(
        redeemer: GiftCardRedeemer,
        address: String,
        destination: Synchronizer?,
        toName: String?,
    ) {
        update(RedeemStep.Redeeming)
        // A sent redemption keeps its receipt even if the screen goes away meanwhile.
        withContext(Dispatchers.IO + NonCancellable) {
            attempt { redeemer.redeem(RecipientAddress.new(address, PREPAID_LINK_NETWORK), destination = destination) }
                .onSuccess { if (it.wasSent) keepReceipt(saveReceipt, it, description, toName, account) }
        }.onSuccess { redemption ->
            update(
                if (redemption.wasSent) {
                    RedeemStep.Redeemed(redemption.amount?.toZec(), toName)
                } else {
                    RedeemStep.Failed(RedeemError.NotSubmitted)
                }
            )
        }.onFailure { update(RedeemStep.Failed(errorOf(it))) }
    }

    private suspend fun open() {
        update(RedeemStep.Checking)
        val link = link
        if (link != null) {
            adapter = awaitAdapter(hasZcashWallet, findAdapter)
            account = redeemingAccount()
        }
        when {
            // The link is handed over in memory once, so a restored page has none.
            link == null -> update(RedeemStep.Failed(RedeemError.Expired))
            PrepaidLinkDetector.isZillionsLink(link) -> update(RedeemStep.Zillions(link, adapter?.receiveAddress))
            adapter == null -> update(RedeemStep.Failed(RedeemError.NoZcashWallet))
            else -> attempt { withContext(Dispatchers.IO) { GiftCard.parse(link) } }
                .onSuccess { openCard(it) }
                .onFailure { update(RedeemStep.Failed(errorOf(it))) }
        }
    }

    private suspend fun openCard(card: GiftCard) {
        this.card?.wipe()
        this.card = card
        if (card.network != PREPAID_LINK_NETWORK) {
            update(RedeemStep.Failed(RedeemError.WrongNetwork))
            return
        }
        description = card.description?.let(PrepaidLinkText::forDisplay)
        statedAmount = card.statedAmount?.toZec()
        if (!holdsWalletLock) {
            // A background check holds the lock for seconds; anything longer is another screen.
            if (withTimeoutOrNull(LOCK_WAIT_MS) { PrepaidLinkWallet.lock.lock() } == null) {
                update(RedeemStep.Failed(RedeemError.InUse))
                return
            }
            holdsWalletLock = true
        }
        attempt { PrepaidLinkWallet.openRedeemer(context, card, endpoint, isTorEnabled) }
            .onSuccess {
                redeemer = it
                check(it)
            }
            .onFailure { update(RedeemStep.Failed(errorOf(it))) }
    }

    // While the funds confirm, re-checks every block and keeps the count on screen meanwhile.
    private suspend fun check(redeemer: GiftCardRedeemer) {
        do {
            if (step !is RedeemStep.Pending) update(RedeemStep.Checking)
            rechecking = true
            emitState()
            val result = attempt { withContext(Dispatchers.IO) { redeemer.check() } }
            // Spendable funds an unmined transaction already spends can't be redeemed a second time.
            val beingRedeemed = result.getOrNull() is GiftCardRedeemer.Status.Ready && withContext(Dispatchers.IO) {
                PrepaidLinkMempool.redeemingNow(context, redeemer.alias, PREPAID_LINK_NETWORK, endpoint, isTorEnabled)
            }
            val depth = if (result.getOrNull() is GiftCardRedeemer.Status.Pending) {
                withContext(Dispatchers.IO) {
                    PrepaidLinkConfirmations.read(context, redeemer.alias, PREPAID_LINK_NETWORK) to
                        PrepaidLinkConfirmations.blockSeconds(context, redeemer.alias, PREPAID_LINK_NETWORK)
                }
            } else {
                null
            }
            rechecking = false
            result
                .onSuccess { status ->
                    val next = checkedStep(status, beingRedeemed, depth?.first, depth?.second, statedAmount)
                    if (next is RedeemStep.Ready) ready = next
                    update(next)
                }
                .onFailure { update(RedeemStep.Failed(errorOf(it))) }
            val confirming = step is RedeemStep.Pending || step == RedeemStep.BeingRedeemed
            if (confirming) delay(PrepaidLinkConfirmations.RECHECK_MS)
        } while (confirming)
    }

    private fun update(step: RedeemStep) {
        this.step = step
        emitState()
    }

    override fun onCleared() {
        val job = job
        val redeemer = redeemer
        val card = card
        // viewModelScope is already cancelled here, and close() must still delete the link's
        // temporary wallet, but only once a check or redemption still running on IO returns.
        CoroutineScope(Dispatchers.IO + NonCancellable).launch {
            try {
                job?.join()
                runCatching { redeemer?.close() }
                    .onFailure { Timber.w("Prepaid link wallet close failed: %s", it::class.java.simpleName) }
                card?.wipe()
            } finally {
                if (holdsWalletLock) PrepaidLinkWallet.lock.unlock()
            }
        }
    }

}

private const val LOCK_WAIT_MS = 30_000L
// A link opened from a camera can cold-start the app: the adapter is built just after the wallets load.
private const val ADAPTER_WAIT_MS = 15_000L
private const val ADAPTER_POLL_MS = 500L

// A receipt that fails to save must not turn a sent redemption into an error.
/** The step a check of the link's wallet leads to. Spendable funds an unmined redemption already spends are not offered. */
internal fun checkedStep(
    status: GiftCardRedeemer.Status,
    beingRedeemed: Boolean,
    confirmations: Int?,
    blockSeconds: Int?,
    statedAmount: BigDecimal?,
): RedeemStep = when {
    beingRedeemed -> RedeemStep.BeingRedeemed
    status is GiftCardRedeemer.Status.Ready -> RedeemStep.Ready(status.redeemable.toZec(), status.fee.toZec())
    status is GiftCardRedeemer.Status.Pending ->
        RedeemStep.Pending(pendingAmount(status.balance.total.toZec(), statedAmount), confirmations, blockSeconds)
    else -> RedeemStep.Empty
}

// The SDK reports a redemption with no transactions as submitted, but nothing was sent.
internal val GiftCardRedeemer.Redemption.wasSent get() = isSubmitted && results.isNotEmpty()

private suspend fun keepReceipt(
    save: (PrepaidLinkReceipt) -> Unit,
    redemption: GiftCardRedeemer.Redemption,
    description: String?,
    toName: String?,
    account: Account?,
) {
    val receipt = PrepaidLinkReceipt(
        id = UUID.randomUUID().toString(),
        amount = redemption.amount?.toZec()?.toPlainString(),
        description = description,
        redeemedAt = System.currentTimeMillis(),
        toName = toName,
        txIds = redemption.results.map { it.txIdString() },
        accountId = account?.id,
        accountName = account?.name,
    )
    withContext(Dispatchers.IO) { runCatching { save(receipt) } }
        .onFailure { Timber.w("Prepaid link receipt not saved: %s", it::class.java.simpleName) }
}

/** Null at once without a Zcash wallet; otherwise the adapter once [find] has it, or null after [timeoutMs]. */
internal suspend fun <T : Any> awaitAdapter(
    hasWallet: suspend () -> Boolean,
    find: () -> T?,
    timeoutMs: Long = ADAPTER_WAIT_MS,
    pollMs: Long = ADAPTER_POLL_MS,
): T? {
    if (!hasWallet()) return null
    return withTimeoutOrNull(timeoutMs) {
        var found = find()
        while (found == null) {
            delay(pollMs)
            found = find()
        }
        found
    }
}

// By prefix only: mainnet unified and Sapling addresses. A transparent one would make the redemption
// public; a unified address holding only a transparent receiver is rare and not caught here.
internal fun isShielded(address: String) = address.startsWith("u1") || address.startsWith("zs1")

/** The step after looking up [name]: confirming its [address], or why it can't be used. */
internal fun forwardStepOf(ready: RedeemStep.Ready, name: String, address: String?): RedeemStep = when {
    address == null -> RedeemStep.ForwardEntry(ready, ForwardError.NotFound)
    !isShielded(address) -> RedeemStep.ForwardEntry(ready, ForwardError.NotShielded)
    else -> RedeemStep.ForwardConfirm(ready, ForwardTarget(name, address))
}

private fun Zatoshi.toZec(): BigDecimal = convertZatoshiToZec(PrepaidLinkAmounts.ZEC_DECIMALS)

// The link and the card hold its key: only the error type is logged.
private fun errorOf(e: Throwable): RedeemError {
    Timber.w("Prepaid link redeem failed: %s", e::class.java.simpleName)
    return when (e) {
        is GiftCardException.InvalidLink -> RedeemError.InvalidLink
        is GiftCardException.NetworkMismatch -> RedeemError.WrongNetwork
        is GiftCardException.NothingToRedeem -> RedeemError.NothingToRedeem
        is GiftCardException.InUse -> RedeemError.InUse
        is GiftCardException.SyncFailed -> RedeemError.SyncFailed
        is GiftCardException.RedemptionIncomplete -> RedeemError.NotSubmitted
        else -> RedeemError.Unknown
    }
}

data class PrepaidLinkRedeemUiState(
    val step: RedeemStep,
    val description: String?,
    val nameText: String,
    val rechecking: Boolean,
)

data class ForwardTarget(val name: String, val address: String)

sealed interface ForwardAction {
    data object Start : ForwardAction
    data class NameChange(val text: String) : ForwardAction
    data object LookUp : ForwardAction
    data object Edit : ForwardAction
    data object Confirm : ForwardAction
    data object Cancel : ForwardAction
}

enum class ForwardError { InvalidName, NotFound, NotShielded, LookupFailed }

sealed interface RedeemStep {
    data object Checking : RedeemStep
    data object BeingRedeemed : RedeemStep
    data class Ready(val redeemable: BigDecimal, val fee: BigDecimal) : RedeemStep
    data class ForwardEntry(val ready: Ready, val error: ForwardError?) : RedeemStep
    data class Resolving(val ready: Ready) : RedeemStep
    data class ForwardConfirm(val ready: Ready, val target: ForwardTarget) : RedeemStep
    data class Pending(val amount: BigDecimal, val confirmations: Int?, val blockSeconds: Int? = null) : RedeemStep
    data object Empty : RedeemStep
    data object Redeeming : RedeemStep
    data class Redeemed(val amount: BigDecimal?, val toName: String?) : RedeemStep
    data class Failed(val error: RedeemError) : RedeemStep

    /**
     * A Zillions link, which only Zillions can redeem: the user opens it there and claims it to
     * [ownAddress]. Not a data class, so the link, which holds its key, stays out of toString.
     */
    class Zillions(val link: String, val ownAddress: String?) : RedeemStep {
        override fun toString() = "Zillions"
    }
}

enum class RedeemError {
    InvalidLink, Expired, WrongNetwork, NoZcashWallet, NothingToRedeem, InUse, SyncFailed, NotSubmitted, Unknown
}

/**
 * What a confirming link will give: its funds less the redeem fee, and no more than the sender
 * stated. The exact fee is known only once the funds are spendable.
 */
internal fun pendingAmount(total: BigDecimal, stated: BigDecimal?): BigDecimal {
    val afterFee = (total - PrepaidLinkAmounts.REDEEM_FEE_RESERVE).max(BigDecimal.ZERO)
    return if (stated != null && stated.signum() > 0) stated.min(afterFee) else afterFee
}
