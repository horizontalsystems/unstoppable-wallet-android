package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.adapters.ThorchainNode
import io.horizontalsystems.walletkit.core.providers.RunebondNode
import io.horizontalsystems.walletkit.core.providers.RunebondProvider
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.providers.WhitelistRequest
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigDecimal

/**
 * One RUNEBond node: the operator's terms, the node's state on THORChain, and what this wallet can
 * do with it now.
 */
class ThorchainBondNodeViewModel(
    val wallet: Wallet,
    val nodeAddress: String,
    private val adapter: ThorchainAdapter,
    private val runebond: RunebondProvider,
) : ViewModelUiState<ThorchainBondNodeUiState>() {

    private val canAct = !wallet.account.isWatchAccount

    private var viewState: ViewState = ViewState.Loading
    private var listing: RunebondNode? = null
    private var node: ThorchainNode? = null
    private var request: WhitelistRequest? = null
    private var loadJob: Job? = null
    private var shownBefore = false
    private var reloadWhenLoaded = false

    init {
        load(refresh = false)

        viewModelScope.launch {
            runebond.requestsChangedFlow.collect { load(refresh = false) }
        }
    }

    override fun createState(): ThorchainBondNodeUiState {
        val listing = listing
        val node = node

        return ThorchainBondNodeUiState(
            viewState = viewState,
            name = listing?.name,
            description = listing?.description,
            logoUrl = listing?.logoUrl,
            profileUrl = listing?.profileUrl,
            // What the chain takes, not what the listing advertises: this is the page the user
            // decides on, and the two need not agree.
            feePercent = node?.operatorFeePercent?.stripTrailingZeros()?.toPlainString(),
            minBond = listing?.minBond?.let(::formatted),
            targetTotalBond = listing?.targetTotalBond?.let(::formatted),
            totalBond = node?.totalBond?.let(::formatted),
            status = node?.status?.let { Translator.getString(it.title) },
            action = action(node),
            intendedBond = request?.takeIf { it.status == WhitelistRequest.Status.Approved }?.intendedBond,
        )
    }

    fun onRetry() {
        load(refresh = true)
    }

    /**
     * The page is in front again. Whether the wallet may bond is decided by the operator, in
     * their own time, often while the app is away: the node is read again so an approval turns
     * "Request Pending" into "Bond" without the page having to be reopened. Nothing is asked
     * while the page is not in front.
     */
    fun onShown() {
        // the page has only just opened: the load started with it is this one
        if (!shownBefore) {
            shownBefore = true
            return
        }
        // A load under way may have read the node before the app went away. It is let
        // finish, and the node is read once more after it.
        if (loadJob?.isActive == true) {
            reloadWhenLoaded = true
            return
        }

        load(refresh = false, freshRequests = true)
    }

    // The node decides whether the address may bond; a request matters only until it does.
    private fun action(node: ThorchainNode?): NodeAction = when {
        !canAct || node == null -> NodeAction.None
        node.canBond -> NodeAction.Bond
        request?.status == WhitelistRequest.Status.Pending -> NodeAction.RequestPending
        else -> NodeAction.RequestWhitelist
    }

    // [freshRequests]: the request's status is asked for again instead of taken from the answer
    // kept for a minute; the list of nodes, which changes rarely, is not.
    private fun load(refresh: Boolean, freshRequests: Boolean = refresh) {
        loadJob?.cancel()
        if (listing == null) {
            viewState = ViewState.Loading
            emitState()
        }

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val listed = runebond.listedNodes(refresh).firstOrNull { it.nodeAddress == nodeAddress }
                // Both must be known before a request can be offered: sending one to a node that
                // already whitelisted the address, or that has one waiting, costs RUNE for nothing.
                val loadedNode = listed?.let { adapter.nodeInfo(nodeAddress) }
                if (listed == null || loadedNode == null) throw NodeNotListed()
                val loadedRequest = if (canAct) {
                    ThorchainWhitelistRequestRules.latest(
                        runebond.whitelistRequests(adapter.receiveAddress, adapter.sentWhitelistRequests, freshRequests),
                        nodeAddress
                    )
                } else {
                    null
                }

                listing = listed
                node = loadedNode
                request = loadedRequest
                viewState = ViewState.Success
            } catch (error: CancellationException) {
                throw error
            } catch (expected: Throwable) {
                // A failed re-read leaves the page as it was. The request form reads the node
                // again itself and does not open on what it cannot confirm.
                if (listing == null) viewState = ViewState.Error(expected)
            }
            emitState()

            if (reloadWhenLoaded) {
                reloadWhenLoaded = false
                load(refresh = false, freshRequests = true)
            }
        }
    }

    private fun formatted(amount: BigDecimal) =
        App.numberFormatter.formatCoinFull(amount, wallet.coin.code, wallet.decimal)

    /** The node is not on RUNEBond's list any more, or is no longer a THORChain node. */
    class NodeNotListed : Exception()
}

data class ThorchainBondNodeUiState(
    val viewState: ViewState,
    // null for a node its operator did not name; it then goes by its address
    val name: String?,
    val description: String?,
    val logoUrl: String?,
    val profileUrl: String?,
    val feePercent: String?,
    val minBond: String?,
    val targetTotalBond: String?,
    val totalBond: String?,
    val status: String?,
    val action: NodeAction,
    // the bond an approved request was made for; the bond form opens with it
    val intendedBond: BigDecimal?,
)

enum class NodeAction {
    /** A watch account, or the node's state is not known. */
    None,
    RequestWhitelist,
    RequestPending,
    Bond,
}
