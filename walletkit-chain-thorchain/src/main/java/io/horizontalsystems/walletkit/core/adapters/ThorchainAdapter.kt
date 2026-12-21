package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.walletkit.core.providers.RunebondRequests
import io.horizontalsystems.walletkit.core.providers.SentWhitelistRequest
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.core.ISendThorchainAdapter
import io.horizontalsystems.walletkit.core.UnsupportedAccountException
import io.horizontalsystems.walletkit.core.managers.ThorchainKitWrapper
import io.horizontalsystems.walletkit.core.managers.toAdapterState
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondAmounts
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainUnsettledBonds
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.thorchainkit.models.Address
import io.horizontalsystems.thorchainkit.models.Asset
import io.horizontalsystems.thorchainkit.models.NodeStatus
import io.horizontalsystems.thorchainkit.transaction.Signer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.math.BigDecimal

class ThorchainAdapter(
    thorchainKitWrapper: ThorchainKitWrapper,
    private val wallet: Wallet,
) : IAdapter, IBalanceAdapter, IReceiveAdapter, ISendThorchainAdapter, IThorchainBondAdapter {

    private val thorchainKit = thorchainKitWrapper.thorchainKit
    private val coroutineScope = CoroutineScope(Dispatchers.Default)

    private val denom = when (val tokenType = wallet.token.type) {
        is TokenType.Native -> thorchainKit.nativeDenom
        is TokenType.ThorchainAsset -> tokenType.denom
        else -> throw IllegalStateException("Unsupported token type: $tokenType")
    }

    private val signer: Signer by lazy {
        when (val accountType = wallet.account.type) {
            is AccountType.Mnemonic -> Signer.getInstance(accountType.seed, thorchainKit.network)
            else -> throw UnsupportedAccountException()
        }
    }

    // replay = 1, unlike the other adapters: the balance screen (re)subscribes to these
    // flows asynchronously, after the item list is built. The kit's state burst on
    // start can fire entirely inside that gap, and a lost event leaves the row frozen
    // on a stale snapshot forever — re-syncing an unchanged state emits nothing.
    // Replaying the last event makes every (re)subscription re-read the live state.
    private val _balanceUpdatedFlow = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST).apply { tryEmit(Unit) }
    private val _balanceStateUpdatedFlow = MutableSharedFlow<Unit>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST).apply { tryEmit(Unit) }

    override var balanceState: AdapterState = thorchainKit.syncState.toAdapterState()

    override val balanceData: BalanceData
        get() = BalanceData(availableBalance, bonded = bondedBalance)

    override val balanceUpdatedFlow: Flow<Unit>
        get() = _balanceUpdatedFlow

    override val balanceStateUpdatedFlow: Flow<Unit>
        get() = _balanceStateUpdatedFlow

    override val receiveAddress: String
        get() = thorchainKit.receiveAddress

    override val isMainNet = true

    override fun start() {
        coroutineScope.launch {
            try {
                thorchainKit.getDenomBalanceFlow(denom).collect {
                    _balanceUpdatedFlow.tryEmit(Unit)
                }
            } catch (_: Throwable) {
            }
        }
        if (bondingSupported) {
            coroutineScope.launch {
                try {
                    thorchainKit.bondsFlow.collect {
                        _balanceUpdatedFlow.tryEmit(Unit)
                    }
                } catch (_: Throwable) {
                }
            }
        }
        coroutineScope.launch {
            try {
                thorchainKit.syncStateFlow.collect {
                    balanceState = it.toAdapterState()
                    _balanceStateUpdatedFlow.tryEmit(Unit)
                }
            } catch (_: Throwable) {
            }
        }
        coroutineScope.launch {
            try {
                cachedFee = thorchainKit.estimateFee().toBigDecimal().movePointLeft(thorchainKit.decimals)
            } catch (_: Throwable) {
            }
        }
    }

    override fun stop() {
        coroutineScope.cancel()
    }

    override fun refresh() {
        thorchainKit.refresh()
    }

    override val debugInfo: String
        get() = ""

    // ISendThorchainAdapter

    override val availableBalance: BigDecimal
        get() = thorchainKit.getDenomBalance(denom).toBigDecimal().movePointLeft(thorchainKit.decimals)

    override val runeAvailableBalance: BigDecimal
        get() = thorchainKit.runeBalance.toBigDecimal().movePointLeft(thorchainKit.decimals)

    override val isNativeCoin = denom == thorchainKit.nativeDenom

    // network fee is fixed; the cached value is refreshed from the node on start()
    private var cachedFee: BigDecimal = BigDecimal("0.02")

    override val fee: BigDecimal
        get() = cachedFee

    override fun validate(address: String) {
        Address.fromString(address, thorchainKit.network)
    }

    override suspend fun send(amount: BigDecimal, address: String, memo: String?): String {
        return thorchainKit.send(
            to = Address.fromString(address, thorchainKit.network),
            amount = amount.movePointRight(thorchainKit.decimals).toBigInteger(),
            denom = denom,
            memo = memo,
            signer = signer
        )
    }

    // Node bonding

    // RUNE only, and not on Maya, which shares this adapter but bonds liquidity units
    val bondingSupported: Boolean
        get() = isNativeCoin && thorchainKit.network.supportsBonding

    override val bonds: List<ThorchainBond>
        get() = if (bondingSupported) thorchainKit.bonds.map { it.toThorchainBond(thorchainKit.decimals) } else emptyList()

    val bondsFlow: Flow<List<ThorchainBond>>
        get() = thorchainKit.bondsFlow.map { bonds -> bonds.map { it.toThorchainBond(thorchainKit.decimals) } }

    // false while the nodes that list the wallet have never been read, see ThorchainBondAmounts.total
    val bondsKnownFlow: Flow<Boolean>
        get() = thorchainKit.bondsKnownFlow

    val bondsKnown: Boolean
        get() = thorchainKit.bondsKnownFlow.value

    val bondedBalance: BigDecimal
        get() = if (bondingSupported) thorchainKit.totalBonded.toBigDecimal().movePointLeft(thorchainKit.decimals) else BigDecimal.ZERO

    // null when the address is not a node
    override suspend fun nodeInfo(nodeAddress: String): ThorchainNode? {
        val node = thorchainKit.fetchNode(Address.fromString(nodeAddress, thorchainKit.network)) ?: return null

        return ThorchainNode(
            address = node.address,
            status = node.status,
            operatorFeePercent = BigDecimal(node.operatorFeeBps).movePointLeft(2),
            canBond = node.isBondProvider(receiveAddress),
            bonded = node.bondOf(receiveAddress).toBigDecimal().movePointLeft(thorchainKit.decimals),
            totalBond = node.totalBond.toBigDecimal().movePointLeft(thorchainKit.decimals),
            pendingReward = node.pendingRewardOf(receiveAddress).toBigDecimal().movePointLeft(thorchainKit.decimals),
        )
    }

    // when node rewards were last paid out, in seconds since the epoch; null when not known
    suspend fun lastChurnTimestamp(): Long? = thorchainKit.fetchLastChurn()?.timestamp

    // Both conversions are exact: an amount that is not a whole number of base units throws
    // instead of being cut, see ThorchainBondAmounts.
    override suspend fun bond(nodeAddress: String, amount: BigDecimal): String {
        return thorchainKit.bond(
            nodeAddress = Address.fromString(nodeAddress, thorchainKit.network),
            amount = ThorchainBondAmounts.baseUnits(amount, thorchainKit.decimals),
            signer = signer
        )
    }

    // amount zero returns the whole bond
    override suspend fun unbond(nodeAddress: String, amount: BigDecimal): String {
        return thorchainKit.unbond(
            nodeAddress = Address.fromString(nodeAddress, thorchainKit.network),
            amount = ThorchainBondAmounts.baseUnits(amount, thorchainKit.decimals),
            signer = signer
        )
    }

    override val transactionsUpdatedFlow: Flow<Unit>
        get() = thorchainKit.transactionsFlow.map { }

    override fun hasUnsettledBond(nodeAddress: String): Boolean =
        bondingSupported && ThorchainUnsettledBonds.exists(
            pending = thorchainKit.getPendingTransactions(),
            nodeAddress = nodeAddress,
            now = System.currentTimeMillis() / 1000,
        )

    /**
     * The whitelist requests this wallet sent to RUNEBond, newest first, read from its own
     * history: see [RunebondRequests.sent].
     */
    val sentWhitelistRequests: List<SentWhitelistRequest>
        get() = if (bondingSupported) {
            RunebondRequests.sent(
                transactions = thorchainKit.getTransactions(limit = SENT_REQUESTS_LOOKBACK),
                walletAddress = receiveAddress,
                decimals = thorchainKit.decimals,
            )
        } else {
            emptyList()
        }

    suspend fun deposit(asset: String, amount: BigDecimal, memo: String): String {
        return thorchainKit.deposit(
            asset = Asset.fromString(asset),
            amount = amount.movePointRight(thorchainKit.decimals).toBigInteger(),
            memo = memo,
            signer = signer
        )
    }
}

// A request matters here for a day after it was sent, see RunebondRequests. This many of the
// latest transactions covers that for any wallet a person uses by hand.
private const val SENT_REQUESTS_LOOKBACK = 200

private fun io.horizontalsystems.thorchainkit.models.Bond.toThorchainBond(decimals: Int) = ThorchainBond(
    nodeAddress = nodeAddress,
    amount = amount.toBigDecimal().movePointLeft(decimals),
    status = nodeStatus,
)

// the wallet's bond on one node
data class ThorchainBond(
    val nodeAddress: String,
    val amount: BigDecimal,
    val status: NodeStatus,
)

// a node as seen from this wallet
data class ThorchainNode(
    val address: String,
    val status: NodeStatus,
    val operatorFeePercent: BigDecimal,
    // only the operator and the bond providers it whitelisted may bond
    val canBond: Boolean,
    // this wallet's bond on the node, read from the node itself
    val bonded: BigDecimal,
    // the bond of the operator and all providers together
    val totalBond: BigDecimal,
    // this wallet's part of what the node has earned since the last churn, after the operator's
    // fee; it is added to the bond at the next churn
    val pendingReward: BigDecimal,
)

