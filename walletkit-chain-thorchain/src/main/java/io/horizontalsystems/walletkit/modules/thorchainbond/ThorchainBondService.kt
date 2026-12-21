package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.R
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

    // an earlier bond or unbond of this wallet to the node is still without an outcome
    @Volatile
    private var unsettled = false

    fun start(coroutineScope: CoroutineScope) {
        this.coroutineScope = coroutineScope
        loadNode()

        // What can be bonded, and whether the fee is covered, follow the wallet's balance.
        // RUNE arriving while the form is open must lift a balance error without the user
        // having to retype the amount.
        coroutineScope.launch {
            adapter.balanceUpdatedFlow.collect { emitState() }
        }
        // an earlier transaction to the node that has got its outcome no longer stands in the way
        coroutineScope.launch(Dispatchers.IO) {
            adapter.transactionsUpdatedFlow.collect {
                readUnsettled()
                emitState()
            }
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

    /**
     * @throws BondRefusedException when the node, read again, no longer allows what the form
     * allowed. The rules were checked when the form opened; a churn since can have made the node
     * active or ready, or the operator can have taken the address off its list. THORNode keeps
     * the fee of a transaction it refuses, so nothing is signed on the old answer.
     */
    suspend fun send(): String {
        val nodeAddress = checkNotNull(nodeAddress)
        val amount = checkNotNull(amount)

        // Whether the user asked for the whole bond is settled against the bond the form
        // showed, before the node is read again. Rewards are added to the bond over time:
        // measured against the fresh figure, "all of it" would turn into a part and leave the
        // difference bonded, to be fetched by a second unbond with a second fee.
        val wholeBond = action == BondAction.Unbond && availableBalance()?.let { amount >= it } == true

        val current = adapter.nodeInfo(nodeAddress)
        node = current
        nodeState = if (current == null) NodeState.NotANode else NodeState.Loaded
        readUnsettled()
        emitState()
        error()?.let { throw BondRefusedException(it) }

        return when (action) {
            BondAction.Bond -> adapter.bond(nodeAddress, amount)

            // zero asks THORChain for the whole bond, whatever it has grown to
            BondAction.Unbond -> adapter.unbond(nodeAddress, if (wholeBond) BigDecimal.ZERO else amount)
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
                readUnsettled()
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

    private fun readUnsettled() {
        unsettled = nodeAddress?.let(adapter::hasUnsettledBond) ?: false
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
            unsettled -> BondError.Unsettled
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

/** The transaction was not signed: the chain would refuse it. */
class BondRefusedException(val error: BondError) : Exception(error.name)

// the sentence for an error, where it needs one in the form: the balance errors are told there
// by the button and the amount field
fun BondError.message(decimals: Int): TranslatableString? = when (this) {
    BondError.NotANode -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_NotANode)
    BondError.NodeUnavailable -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_NodeUnavailable)
    BondError.NotWhitelisted -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_NotWhitelisted)
    BondError.NodeReady -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_NodeReady)
    BondError.NodeActive -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_NodeActive)
    BondError.InsufficientFee -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_Fee)
    BondError.TooPrecise -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_Precision, decimals)
    BondError.Unsettled -> TranslatableString.ResString(R.string.Thorchain_Bond_Error_Unsettled)
    BondError.InsufficientBalance -> null
}

enum class BondError {
    NotANode,
    NodeUnavailable,
    NotWhitelisted,
    NodeReady,
    NodeActive,
    Unsettled,
    InsufficientFee,
    InsufficientBalance,
    TooPrecise,
}
