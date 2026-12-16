package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.adapters.ThorchainBond
import io.horizontalsystems.walletkit.core.managers.BalanceHiddenManager
import io.horizontalsystems.walletkit.core.shorten
import io.horizontalsystems.walletkit.entities.Wallet
import kotlinx.coroutines.launch
import java.math.BigDecimal

class ThorchainBondsViewModel(
    val wallet: Wallet,
    private val adapter: ThorchainAdapter,
    private val balanceHiddenManager: BalanceHiddenManager,
) : ViewModelUiState<ThorchainBondsUiState>() {

    private var bonds = adapter.bonds
    private var balanceHidden = balanceHiddenManager.balanceHidden

    init {
        viewModelScope.launch {
            adapter.bondsFlow.collect {
                bonds = it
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

    override fun createState() = ThorchainBondsUiState(
        total = formatted(bonds.fold(BigDecimal.ZERO) { total, bond -> total + bond.amount }),
        bonds = bonds.map {
            ThorchainBondViewItem(
                nodeAddress = it.nodeAddress,
                title = it.nodeAddress.shorten(),
                status = it.status.name,
                amount = formatted(it.amount),
                hasBond = it.amount.signum() > 0,
            )
        },
        // a watch account can see its bonds, but has no key to sign with
        canAct = !wallet.account.isWatchAccount,
    )

    private fun formatted(amount: BigDecimal) = if (balanceHidden) {
        "*****"
    } else {
        App.numberFormatter.formatCoinFull(amount, wallet.coin.code, wallet.decimal)
    }
}

data class ThorchainBondsUiState(
    val total: String,
    val bonds: List<ThorchainBondViewItem>,
    val canAct: Boolean,
)

data class ThorchainBondViewItem(
    val nodeAddress: String,
    val title: String,
    val status: String,
    val amount: String,
    // false for a node that whitelisted this address but holds none of its RUNE yet
    val hasBond: Boolean,
)
