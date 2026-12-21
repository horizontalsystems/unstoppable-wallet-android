package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.providers.RunebondNode
import io.horizontalsystems.walletkit.core.providers.RunebondProvider
import io.horizontalsystems.walletkit.core.shorten
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** The nodes listed on RUNEBond: those whose operators look for bond providers. */
class ThorchainBondNodesViewModel(
    val wallet: Wallet,
    private val runebond: RunebondProvider,
) : ViewModelUiState<ThorchainBondNodesUiState>() {

    private var viewState: ViewState = ViewState.Loading
    private var nodes: List<RunebondNode> = emptyList()
    private var loadJob: Job? = null

    init {
        load(refresh = false)
    }

    override fun createState() = ThorchainBondNodesUiState(
        viewState = viewState,
        // RUNEBond's own order is kept: it is the order operators and RUNEBond agreed on
        nodes = nodes.map {
            ThorchainBondNodeViewItem(
                nodeAddress = it.nodeAddress,
                // a full address would wrap and push the row out of line with the named ones
                name = it.name ?: it.nodeAddress.shorten(),
                logoUrl = it.logoUrl,
                feePercent = it.feePercent.stripTrailingZeros().toPlainString(),
                minBond = App.numberFormatter.formatCoinFull(it.minBond, wallet.coin.code, wallet.decimal),
            )
        },
    )

    fun onRetry() {
        load(refresh = true)
    }

    private fun load(refresh: Boolean) {
        loadJob?.cancel()
        viewState = ViewState.Loading
        emitState()

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                nodes = runebond.listedNodes(refresh)
                viewState = ViewState.Success
            } catch (error: CancellationException) {
                throw error
            } catch (expected: Throwable) {
                viewState = ViewState.Error(expected)
            }
            emitState()
        }
    }
}

data class ThorchainBondNodesUiState(
    val viewState: ViewState,
    val nodes: List<ThorchainBondNodeViewItem>,
)

data class ThorchainBondNodeViewItem(
    val nodeAddress: String,
    val name: String,
    val logoUrl: String?,
    val feePercent: String,
    val minBond: String,
)
