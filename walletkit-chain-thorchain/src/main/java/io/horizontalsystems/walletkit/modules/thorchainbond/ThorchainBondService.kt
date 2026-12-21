package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.walletkit.core.ServiceState
import io.horizontalsystems.walletkit.core.adapters.IThorchainBondAdapter
import io.horizontalsystems.walletkit.core.adapters.ThorchainNode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigDecimal

/**
 * Input and rules of a bond or an unbond.
 *
 * THORChain enforces these rules on-chain, and a transaction that breaks one still costs the
 * network fee. They are checked here first, against the node's current state, so the user is told
 * why instead of paying to find out.
 */
class ThorchainBondService(
    private val adapter: IThorchainBondAdapter,
    private val action: BondAction,
    nodeAddress: String?,
    private val decimals: Int,
) : ServiceState<ThorchainBondService.State>() {

    private enum class NodeState { None, Loading, Loaded, NotANode, Failed }

    private var coroutineScope: CoroutineScope? = null
    private var nodeJob: Job? = null

    @Volatile
    private var nodeAddress: String? = nodeAddress

    @Volatile
    private var node: ThorchainNode? = null

    @Volatile
    private var nodeState = NodeState.None

    @Volatile
    private var amount: BigDecimal? = null

    fun start(coroutineScope: CoroutineScope) {
        this.coroutineScope = coroutineScope
        loadNode()

        // What can be bonded, and whether the fee is covered, follow the wallet's balance.
        // RUNE arriving while the form is open must lift a balance error without the user
        // having to retype the amount.
        coroutineScope.launch {
            adapter.balanceUpdatedFlow.collect { emitState() }
        }
    }

    fun setNodeAddress(nodeAddress: String) {
        if (nodeAddress == this.nodeAddress && nodeState != NodeState.Failed) return

        this.nodeAddress = nodeAddress
        loadNode()
    }

    fun setAmount(amount: BigDecimal?) {
        if (amount == this.amount) return

        this.amount = amount
        emitState()
    }

    suspend fun send(): String {
        val nodeAddress = checkNotNull(nodeAddress)
        val amount = checkNotNull(amount)

        return when (action) {
            BondAction.Bond -> adapter.bond(nodeAddress, amount)

            // Zero asks for the whole bond. The node adds rewards to the bond over time, so the
            // amount known here can already be short of it; asking for "all" leaves no remainder.
            BondAction.Unbond -> {
                val bonded = availableBalance()
                adapter.unbond(nodeAddress, if (bonded != null && amount >= bonded) BigDecimal.ZERO else amount)
            }
        }
    }

    private fun loadNode() {
        val nodeAddress = nodeAddress ?: return

        nodeJob?.cancel()
        node = null
        nodeState = NodeState.Loading
        emitState()

        nodeJob = coroutineScope?.launch(Dispatchers.IO) {
            try {
                val loaded = adapter.nodeInfo(nodeAddress)
                node = loaded
                nodeState = if (loaded == null) NodeState.NotANode else NodeState.Loaded
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                nodeState = NodeState.Failed
            }
            emitState()
        }
    }

    // what the amount is taken from: spendable RUNE less the fee, or the bond on the node
    private fun availableBalance(): BigDecimal? = when (action) {
        BondAction.Bond -> (adapter.availableBalance - adapter.fee).coerceAtLeast(BigDecimal.ZERO)
        BondAction.Unbond -> node?.bonded
            ?: adapter.bonds.firstOrNull { it.nodeAddress == nodeAddress }?.amount
    }

    private fun error(): BondError? {
        val node = node
        val nodeError = when {
            nodeState == NodeState.NotANode -> BondError.NotANode
            nodeState == NodeState.Failed -> BondError.NodeUnavailable
            node == null -> null
            action == BondAction.Bond -> bondRefusal(node)
            else -> unbondRefusal(node)
        }

        return nodeError ?: amountError()
    }

    private fun amountError(): BondError? {
        val amount = amount
        val availableBalance = availableBalance()

        return when {
            // cut to fit, an unbond of less than one base unit would ask for the whole bond
            ThorchainBondAmounts.isTooPrecise(amount, decimals) -> BondError.TooPrecise
            // an unbond moves no coins, but still pays the fee from spendable RUNE
            adapter.availableBalance < adapter.fee -> BondError.InsufficientFee
            amount != null && availableBalance != null && amount > availableBalance -> BondError.InsufficientBalance
            else -> null
        }
    }

    override fun createState(): State {
        val error = error()
        val amount = amount

        return State(
            nodeAddress = nodeAddress,
            node = node,
            nodeLoading = nodeState == NodeState.Loading,
            availableBalance = availableBalance(),
            amount = amount,
            fee = adapter.fee,
            error = error,
            canProceed = node != null && error == null && amount != null && amount.signum() > 0,
        )
    }

    data class State(
        val nodeAddress: String?,
        val node: ThorchainNode?,
        val nodeLoading: Boolean,
        val availableBalance: BigDecimal?,
        val amount: BigDecimal?,
        val fee: BigDecimal,
        val error: BondError?,
        val canProceed: Boolean,
    )
}

// only the operator and the providers it whitelisted may bond, and not while the node is ready
private fun bondRefusal(node: ThorchainNode): BondError? = when {
    !node.canBond -> BondError.NotWhitelisted
    !node.status.canBond -> BondError.NodeReady
    else -> null
}

// a bond is locked while the node secures the vaults
private fun unbondRefusal(node: ThorchainNode): BondError? =
    if (node.status.canUnbond) null else BondError.NodeActive

enum class BondError {
    NotANode,
    NodeUnavailable,
    NotWhitelisted,
    NodeReady,
    NodeActive,
    InsufficientFee,
    InsufficientBalance,
    TooPrecise,
}
