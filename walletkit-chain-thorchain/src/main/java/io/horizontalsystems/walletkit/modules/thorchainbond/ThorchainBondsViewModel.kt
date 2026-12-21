package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.managers.BalanceHiddenManager
import io.horizontalsystems.walletkit.core.providers.RunebondProvider
import io.horizontalsystems.walletkit.core.providers.RunebondRewards
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.providers.WhitelistRequest
import io.horizontalsystems.walletkit.core.shorten
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.helpers.DateHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.math.BigDecimal
import java.util.Date
import java.util.concurrent.TimeUnit

class ThorchainBondsViewModel(
    val wallet: Wallet,
    private val adapter: ThorchainAdapter,
    private val runebond: RunebondProvider,
    private val balanceHiddenManager: BalanceHiddenManager,
    private val localStorage: ILocalStorage,
) : ViewModelUiState<ThorchainBondsUiState>() {

    // a watch account can see its bonds, but has no key to sign with
    private val canAct = !wallet.account.isWatchAccount

    private var bonds = adapter.bonds
    private var bondsKnown = adapter.bondsKnown
    private var balanceHidden = balanceHiddenManager.balanceHidden

    // nodes with no bond that the user took off the page; kept per account
    private var hiddenNodes = localStorage.thorchainHiddenNodes(wallet.account.id)

    // from RUNEBond; each stays as last loaded when a later load fails
    private var nodeNames: Map<String, String> = emptyMap()
    private var requests: List<WhitelistRequest> = emptyList()
    private var rewards: RunebondRewards? = null
    private var runebondFailed = false
    private val runebondMutex = Mutex()

    // from THORChain itself: what each node owes this wallet at the next churn, and when the
    // last churn was. Null until loaded; kept as last loaded when a later load fails
    private var pendingRewards: Map<String, BigDecimal>? = null
    private var lastChurn: Long? = null

    // When the rewards above were read, in seconds. A rate is a reward over the time it took
    // to build up: measured to the moment it was read, not to now, or a reward that could not
    // be refreshed would be spread over an ever longer time and the rate would sink by itself.
    private var rewardsReadAt: Long? = null
    private val yieldMutex = Mutex()

    // runs only while the page is in front, see onShown()
    private var refreshJob: Job? = null

    init {
        viewModelScope.launch {
            adapter.bondsFlow.collect {
                bonds = it
                setHiddenNodes(ThorchainHiddenNodes.withoutBonded(hiddenNodes, it))
                emitState()
            }
        }
        viewModelScope.launch {
            adapter.bondsKnownFlow.collect {
                bondsKnown = it
                emitState()
            }
        }
        viewModelScope.launch {
            balanceHiddenManager.balanceHiddenFlow.collect {
                balanceHidden = it
                emitState()
            }
        }

        // the node's status decides whether a bond can be returned; show the current one
        adapter.refresh()
    }

    /**
     * Reads RUNEBond and the pending rewards now, and again at intervals, until [onHidden].
     *
     * The view model outlives the screen: it stays while a page opened from this one is in
     * front, and while the app is in the background. Asking RUNEBond tells it the wallet's
     * address, so that is done only while the user is looking at the result. The page calls
     * this when it comes to the front and [onHidden] when it leaves it.
     */
    fun onShown() {
        if (!adapter.bondingSupported || refreshJob?.isActive == true) return

        refreshJob = viewModelScope.launch(Dispatchers.IO) {
            // the award grows block by block
            launch {
                while (isActive) {
                    loadYield()
                    delay(YIELD_REFRESH)
                }
            }
            // An operator answers a request in its own time. The first read may be a minute
            // old: coming back from sending a request should not ask again for what is known.
            launch {
                loadRunebond(refresh = false)
                while (isActive) {
                    delay(RUNEBOND_REFRESH)
                    loadRunebond(refresh = true)
                }
            }
        }
    }

    fun onHidden() {
        refreshJob?.cancel()
        refreshJob = null
    }

    override fun createState(): ThorchainBondsUiState {
        val requestItems = ThorchainBondRequests.shown(requests, now = System.currentTimeMillis())
        val approved = requestItems.filter { it.status == WhitelistRequest.Status.Approved }.map { it.nodeAddress }.toSet()

        val pendingRewards = pendingRewards
        val secondsSinceChurn = ThorchainBondYield.period(lastChurn, rewardsReadAt)
        val totalBonded = bonds.fold(BigDecimal.ZERO) { total, bond -> total + bond.amount }
        val nextReward = pendingRewards?.values?.fold(BigDecimal.ZERO, BigDecimal::add)

        fun apr(reward: BigDecimal?, bond: BigDecimal): String? {
            if (reward == null || secondsSinceChurn == null) return null

            return ThorchainBondYield.apr(reward, bond, secondsSinceChurn)?.let { "${it.toPlainString()}%" }
        }

        return ThorchainBondsUiState(
            total = ThorchainBondAmounts.total(bonds, bondsKnown)?.let(::formatted) ?: UNKNOWN,
            earned = rewards?.total?.let(::formatted) ?: UNKNOWN,
            nextReward = nextReward?.let(::formatted) ?: UNKNOWN,
            // over everything bonded: RUNE on a node that is not active earns nothing and counts
            netApr = apr(nextReward, totalBonded) ?: UNKNOWN,
            bonds = bonds
                // a node that approved a request holds no bond yet; the request row stands for it
                .filterNot { it.amount.signum() == 0 && it.nodeAddress in approved }
                .filterNot { ThorchainHiddenNodes.isHidden(it, hiddenNodes) }
                .map {
                    ThorchainBondViewItem(
                        nodeAddress = it.nodeAddress,
                        title = title(it.nodeAddress),
                        status = Translator.getString(it.status.title),
                        amount = formatted(it.amount),
                        earned = rewards?.byNode?.get(it.nodeAddress)?.takeIf { earned -> earned.signum() > 0 }?.let(::formatted),
                        nextReward = pendingRewards?.get(it.nodeAddress)?.takeIf { reward -> reward.signum() > 0 }?.let(::formatted),
                        netApr = apr(pendingRewards?.get(it.nodeAddress), it.amount),
                        hasBond = it.amount.signum() > 0,
                    )
                },
            hiddenCount = bonds.count { ThorchainHiddenNodes.isHidden(it, hiddenNodes) },
            requests = requestItems.map {
                ThorchainBondRequestViewItem(
                    nodeAddress = it.nodeAddress,
                    title = title(it.nodeAddress),
                    status = it.status,
                    subtitle = subtitle(it),
                    amount = App.numberFormatter.formatCoinFull(it.intendedBond, wallet.coin.code, wallet.decimal),
                    intendedBond = it.intendedBond,
                )
            },
            runebondUnavailable = runebondFailed,
            bondsKnown = bondsKnown || bonds.isNotEmpty(),
            canAct = canAct,
        )
    }

    /** Takes a node that holds none of the wallet's RUNE off the page. */
    fun onHide(nodeAddress: String) {
        if (bonds.none { it.nodeAddress == nodeAddress && ThorchainHiddenNodes.canHide(it) }) return

        setHiddenNodes(hiddenNodes + nodeAddress)
        emitState()
    }

    fun onShowHidden() {
        setHiddenNodes(emptySet())
        emitState()
    }

    private fun setHiddenNodes(nodes: Set<String>) {
        if (nodes == hiddenNodes) return

        hiddenNodes = nodes
        localStorage.setThorchainHiddenNodes(wallet.account.id, nodes)
    }

    private suspend fun loadRunebond(refresh: Boolean) = runebondMutex.withLock {
        var failed = false

        // names only: a failure here leaves short addresses, which is how the page worked before
        attempt { nodeNames = runebond.listedNodes().mapNotNull { node -> node.name?.let { node.nodeAddress to it } }.toMap() }

        val address = adapter.receiveAddress
        if (canAct) {
            failed = !attempt { requests = runebond.whitelistRequests(address, adapter.sentWhitelistRequests, refresh) } || failed
        }
        failed = !attempt { rewards = runebond.rewards(address, refresh) } || failed

        runebondFailed = failed
        emitState()
    }

    private suspend fun loadYield() = yieldMutex.withLock {
        attempt {
            val bonded = adapter.bonds.filter { it.amount.signum() > 0 }
            // Null is THORNode's answer that the address is no longer a node, and such a node
            // owes nothing: zero is its reward, not a stand-in for "unknown". A read that fails
            // throws, the attempt is dropped and the last values stay (checklist NET-4).
            val loaded = bonded.associate { it.nodeAddress to (adapter.nodeInfo(it.nodeAddress)?.pendingReward ?: BigDecimal.ZERO) }
            // only a period to stretch to a year makes a rate; no bonds, no need to ask
            if (bonded.isNotEmpty()) lastChurn = adapter.lastChurnTimestamp()
            pendingRewards = loaded
            rewardsReadAt = System.currentTimeMillis() / 1000
        }
        emitState()
    }

    private fun title(nodeAddress: String) = nodeNames[nodeAddress] ?: nodeAddress.shorten()

    private fun formatted(amount: BigDecimal) = if (balanceHidden) {
        "*****"
    } else {
        App.numberFormatter.formatCoinFull(amount, wallet.coin.code, wallet.decimal)
    }

    companion object {
        private val RUNEBOND_REFRESH = TimeUnit.MINUTES.toMillis(3)
        private val YIELD_REFRESH = TimeUnit.MINUTES.toMillis(1)
        private const val UNKNOWN = "---"
    }
}

// True when [block] ran through. A failure leaves what was loaded before in place.
private suspend fun attempt(block: suspend () -> Unit): Boolean = try {
    block()
    true
} catch (error: CancellationException) {
    throw error
} catch (_: Throwable) {
    false
}

// what the user is waiting for, or can do, about a request
private fun subtitle(request: WhitelistRequest): String = when (request.status) {
    WhitelistRequest.Status.Approved -> Translator.getString(R.string.Thorchain_Bond_Request_Approved)
    WhitelistRequest.Status.Rejected -> Translator.getString(R.string.Thorchain_Bond_Request_Rejected)
    else -> request.expiresAt
        // a request lasts days, never a year: the year would only make the line wrap
        ?.let { Translator.getString(R.string.Thorchain_Bond_Request_PendingUntil, DateHelper.formatDate(Date(it), "MMM d")) }
        ?: Translator.getString(R.string.Thorchain_Bond_Request_Pending)
}

/** Which whitelist requests the Bonding page shows. */
object ThorchainBondRequests {

    // a refusal is news for a while, then history
    private val REJECTED_SHOWN = TimeUnit.DAYS.toMillis(30)

    /**
     * The latest request to each node, when it still asks something of the user: one that waits
     * for the operator, one that was approved and waits for the bond, and a recent one that was
     * refused. A bonded request is not shown: its node is in the list of bonds.
     */
    fun shown(requests: List<WhitelistRequest>, now: Long): List<WhitelistRequest> = requests
        .sortedByDescending { it.requestedAt ?: 0 }
        .distinctBy { it.nodeAddress }
        .filter {
            when (it.status) {
                WhitelistRequest.Status.Pending,
                WhitelistRequest.Status.Approved -> true
                WhitelistRequest.Status.Rejected -> now - (it.requestedAt ?: 0) < REJECTED_SHOWN
                WhitelistRequest.Status.Bonded,
                WhitelistRequest.Status.Unknown -> false
            }
        }
}

data class ThorchainBondsUiState(
    val total: String,
    // rewards the wallet's bonds have earned since it first bonded; a dash while not known
    val earned: String,
    // what the nodes owe the wallet at the next churn, and the yearly rate that pace gives; a dash
    // while not known
    val nextReward: String,
    val netApr: String,
    val bonds: List<ThorchainBondViewItem>,
    // false while the wallet's nodes have never been read: "no bonds" is then not known
    val bondsKnown: Boolean,
    // nodes the user hid; they can be brought back together
    val hiddenCount: Int,
    val requests: List<ThorchainBondRequestViewItem>,
    // RUNEBond did not answer: requests and earnings on the page may be missing or old
    val runebondUnavailable: Boolean,
    val canAct: Boolean,
)

data class ThorchainBondViewItem(
    val nodeAddress: String,
    val title: String,
    val status: String,
    val amount: String,
    val earned: String?,
    val nextReward: String?,
    val netApr: String?,
    // false for a node that whitelisted this address but holds none of its RUNE yet
    val hasBond: Boolean,
)

data class ThorchainBondRequestViewItem(
    val nodeAddress: String,
    val title: String,
    val status: WhitelistRequest.Status,
    val subtitle: String,
    val amount: String,
    val intendedBond: BigDecimal,
)
