package io.horizontalsystems.walletkit.modules.multiswap

import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.ServiceState
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SpendPurpose
import io.horizontalsystems.walletkit.core.chain.spendBalance
import io.horizontalsystems.walletkit.core.collectSafely
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import io.horizontalsystems.marketkit.models.Token
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.consumeAsFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal

class TokenBalanceService(
    private val adapterManager: IAdapterManager,
    private val purpose: SpendPurpose,
) : ServiceState<TokenBalanceService.State>() {
    private var token: Token? = null
    private var amount: BigDecimal? = null
    private var adapter: IBalanceAdapter? = null
    private var balance: BigDecimal? = null
    private var error: Throwable? = null
    private var spendStep: ISwapProviderAction? = null

    override fun createState() = State(
        balance = balance,
        error = error,
        spendStep = spendStep,
    )

    fun setToken(token: Token?) {
        this.token = token

        refreshAvailableBalance()
        validate()

        emitState()
    }

    fun setAmount(amount: BigDecimal?) {
        this.amount = amount

        validate()

        emitState()
    }

    private fun validate() {
        error = null
        spendStep = null

        val amount = amount ?: return

        error = when (adapter?.balanceState) {
            null -> TokenNotEnabled()
            is AdapterState.SearchingTxs -> WalletSyncing()
            is AdapterState.Syncing -> WalletSyncing()
            is AdapterState.Downloading -> WalletSyncing()
            is AdapterState.Connecting -> WalletSyncing()
            is AdapterState.NotSynced -> WalletNotSynced()
            AdapterState.Synced -> {
                // The step covers everything between what is spendable now and the balance,
                // so the balance check below stays the same for every chain.
                spendStep = token?.let { ChainRegistry[it.blockchainType]?.spendStep(it, amount, purpose) }
                if (spendStep == null && amount > (balance ?: BigDecimal.ZERO)) {
                    SwapError.InsufficientBalanceFrom
                } else {
                    null
                }
            }
        }
    }

    fun refresh() {
        refreshAvailableBalance()
        validate()
        emitState()
    }

    /**
     * Keeps the state current with the token's adapter until cancelled. The state is otherwise
     * read from the adapter only on demand. The sync state has its own flow: a sync that ends
     * without a balance change is reported only there. A replaced adapter is not picked up;
     * the caller starts this again then.
     *
     * [onRefresh] runs after every read of the adapter, for a caller that shows more of the
     * adapter than the state holds.
     */
    suspend fun followAdapter(onRefresh: () -> Unit = {}): Unit = coroutineScope {
        // Resolves the adapter that is current now
        refresh()

        val adapter = adapter
        val updates = Channel<Unit>(Channel.CONFLATED)
        if (adapter != null) {
            // The adapter's flows replay nothing, so both are subscribed before the read
            // below: a change between a read and the subscription would otherwise be lost.
            // Undispatched, each collector has subscribed by the time launch returns.
            launch(start = CoroutineStart.UNDISPATCHED) {
                adapter.balanceUpdatedFlow.collectSafely { updates.send(Unit) }
            }
            launch(start = CoroutineStart.UNDISPATCHED) {
                adapter.balanceStateUpdatedFlow.collectSafely { updates.send(Unit) }
            }
        }
        updates.send(Unit)

        updates.consumeAsFlow().collectSafely {
            refresh()
            onRefresh()
        }
    }

    private fun refreshAvailableBalance() {
        val token = token
        adapter = token?.let { adapterManager.getAdapterForToken<IBalanceAdapter>(it) }
        balance = token?.let { adapter?.spendBalance(it, purpose) }
    }

    /**
     * [balance] includes funds that need a step before they can be spent; an amount that
     * needs them comes with [spendStep] instead of an error.
     */
    data class State(
        val balance: BigDecimal?,
        val error: Throwable?,
        val spendStep: ISwapProviderAction? = null,
    )
}

class TokenNotEnabled : Exception()
class WalletSyncing : Exception()
class WalletNotSynced : Exception()
