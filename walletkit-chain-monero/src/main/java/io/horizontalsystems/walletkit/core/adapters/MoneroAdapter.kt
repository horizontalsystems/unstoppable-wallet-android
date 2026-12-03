package io.horizontalsystems.walletkit.core.adapters

import android.content.Context
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BackgroundManager
import io.horizontalsystems.walletkit.core.BackgroundManagerState
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.IMoneroAccountsAdapter
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.core.ISendMoneroAdapter
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.core.LocalizedException
import io.horizontalsystems.walletkit.core.MoneroAccountInfo
import io.horizontalsystems.walletkit.core.MoneroSendAll
import io.horizontalsystems.walletkit.core.MoneroUnspentOutput
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.settings.privacy.tor.TorStatus
import io.horizontalsystems.monerokit.Balance
import io.horizontalsystems.monerokit.DaemonNode
import io.horizontalsystems.monerokit.MoneroKit
import io.horizontalsystems.monerokit.Seed
import io.horizontalsystems.monerokit.SendAllEstimate
import io.horizontalsystems.monerokit.SendResult
import io.horizontalsystems.monerokit.SyncState
import io.horizontalsystems.monerokit.data.MoneroAccount
import io.horizontalsystems.monerokit.data.Subaddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

class MoneroAdapter(
    private val kit: MoneroKit,
    private val transactionsProvider: MoneroTransactionsProvider,
    private val transactionsAdapter: MoneroTransactionsAdapter,
    private val backgroundManager: BackgroundManager,
    private val _activeAccountFlow: MutableStateFlow<Int>,
    private val localStorage: ILocalStorage,
    private val walletAccountId: String,
    private val nodeManager: MoneroNodeManager,
) : IAdapter, IBalanceAdapter, IReceiveAdapter, ISendMoneroAdapter, IMoneroAccountsAdapter,
    ITransactionsAdapter by transactionsAdapter {

    private val coroutineScope = CoroutineScope(Dispatchers.Default)

    private val _balanceUpdatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _balanceStateUpdatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override var balanceState: AdapterState = kit.syncStateFlow.value.toAdapterState()

    override val balanceData: BalanceData
        get() = activeAccountBalanceData

    override val balanceUpdatedFlow: Flow<Unit>
        get() = _balanceUpdatedFlow

    override val balanceStateUpdatedFlow: Flow<Unit>
        get() = _balanceStateUpdatedFlow

    override val receiveAddress: String
        get() = kit.receiveAddress(activeAccount)

    override val activeAccountFlow: StateFlow<Int> = _activeAccountFlow.asStateFlow()

    override var activeAccount: Int
        get() = _activeAccountFlow.value
        set(value) {
            _activeAccountFlow.value = value
            localStorage.setMoneroActiveAccount(walletAccountId, value)
            // poke balance collectors so screens re-read account-scoped data
            _balanceUpdatedFlow.tryEmit(Unit)
        }

    override val accountsFlow: StateFlow<List<MoneroAccountInfo>> = kit.accountsFlow
        .map { accounts -> accounts.map { it.toAccountInfo() } }
        .stateIn(coroutineScope, SharingStarted.Eagerly, kit.accountsFlow.value.map { it.toAccountInfo() })

    override val activeAccountBalanceData: BalanceData
        get() {
            // accounts are dense and ordered (0..n-1), so position equals index
            val account = kit.accountsFlow.value.getOrNull(activeAccount)
                ?: return BalanceData(BigDecimal.ZERO)
            return account.balance.toBalanceData()
        }

    override fun createAccount(label: String?) {
        kit.createAccount(label)
    }

    override fun renameAccount(accountIndex: Int, label: String) {
        kit.setAccountLabel(accountIndex, label)
    }

    override val isMainNet: Boolean
        get() = true

    override fun start() {
        coroutineScope.launch {
            kit.accountsFlow.collect { accounts ->
                // a persisted selection may point to an account that no longer exists
                // (e.g. the wallet was re-created from seed)
                if (accounts.isNotEmpty() && accounts.none { it.index == activeAccount }) {
                    activeAccount = 0
                }

                _balanceUpdatedFlow.tryEmit(Unit)
            }
        }

        coroutineScope.launch {
            kit.syncStateFlow.collect {
                balanceState = it.toAdapterState()

                _balanceStateUpdatedFlow.tryEmit(Unit)
            }
        }

        coroutineScope.launch {
            kit.allTransactionsFlow.collect(transactionsProvider::onTransactions)
        }

        coroutineScope.launch {
            // The wallet stays open and goes on from the height it has; nothing is rebuilt.
            // The node is read here and not taken from the flow, whose last value can be from
            // before this adapter.
            nodeManager.nodeChangedFlow.collect {
                val node = nodeManager.currentNode
                requestedNode = node.serialized
                kit.setNode(node.serialized, node.trusted)
            }
        }

        coroutineScope.launch {
            // The kit moves to another node itself when a send needs one. A node this adapter
            // asked for is not news: the user may have picked another one since.
            kit.nodeFlow.collect { daemon ->
                if (daemon.node != requestedNode) nodeManager.adoptNode(daemon.node)
            }
        }

        val torManager = App.torKitManager
        if (torManager.isTorEnabled) {
            // The wallet reads the Tor SOCKS port once, when it opens. Tor reports its port only
            // once connected, and a restarted Tor listens on a new one, so reopen on every connect
            coroutineScope.launch {
                torManager.torStatusFlow.filter { it == TorStatus.Connected }.collect {
                    kit.stop()
                    kit.start()
                }
            }
        } else {
            kit.start()
        }

        coroutineScope.launch {
            backgroundManager.stateFlow.collect {
                if (it == BackgroundManagerState.EnterBackground) {
                    kit.saveState()
                }
            }
        }
    }

    override fun stop() {
        stopped = true
        kit.saveState()
        kit.stop()
        coroutineScope.cancel()
    }

    override fun refresh() {
        if (kit.syncStateFlow.value is SyncState.NotSynced) {
            kit.stop()
            kit.start()
        }
    }

    override val debugInfo: String
        get() = ""

    // JNI: refreshes the coins list under the wallet2 mutex, which the background
    // refresh can hold for seconds - never call on the main thread
    override suspend fun getUnspentOutputs(): List<MoneroUnspentOutput> = withContext(Dispatchers.IO) {
        val accountIndex = activeAccount
        val timestamps = kit.allTransactionsFlow.value.associate { it.hash to it.timestamp }
        kit.getUnspentOutputs(accountIndex)
            .filter { it.unlocked && !it.frozen }
            .map { output ->
                MoneroUnspentOutput(
                    keyImage = output.keyImage,
                    amount = output.amount.scaledDown(DECIMALS),
                    txHash = output.txHash,
                    address = kit.getSubaddress(accountIndex, output.subaddressIndex)?.address ?: "",
                    timestamp = timestamps[output.txHash]
                )
            }
    }

    // JNI: builds and broadcasts the transaction, blocking for seconds on decoy
    // fetching and signing - keep it off the CPU-bound Default pool
    override suspend fun send(
        amount: BigDecimal,
        address: String,
        memo: String?,
        selectedOutputs: List<String>?
    ): String = withContext(Dispatchers.IO) {
        val amountInPiconero = amount.movePointRight(DECIMALS).toLong()
        transactionHash(withOpenWallet { kit.send(amountInPiconero, address, memo, selectedOutputs, activeAccount) })
    }

    // JNI: broadcasts the transfer estimateSendAll built and kept
    override suspend fun sendAll(estimate: MoneroSendAll, memo: String?): String = withContext(Dispatchers.IO) {
        val kept = SendAllEstimate(
            amount = estimate.amount.movePointRight(DECIMALS).toLong(),
            fee = estimate.fee.movePointRight(DECIMALS).toLong(),
            transactionIds = estimate.transactionIds,
        )
        transactionHash(withOpenWallet { kit.sendAll(kept, memo) })
    }

    private fun transactionHash(result: SendResult): String =
        when (result) {
            is SendResult.Sent -> result.transactionHash
            is SendResult.Unknown -> throw MoneroSendUnknownException(result.transactionHash, result.message)
            is SendResult.NotSent -> throw when (result.reason) {
                // The wallet closed between the check and the send
                SendResult.Reason.WalletClosed -> LocalizedException(R.string.Swap_ErrorWalletNotSynced)
                else -> MoneroNotSentException(result.reason, result.message)
            }
        }

    // JNI: blocks on daemon RPC
    override suspend fun estimateFee(
        amount: BigDecimal,
        address: String,
        memo: String?
    ): BigDecimal = withContext(Dispatchers.IO) {
        val amountInPiconero = amount.movePointRight(DECIMALS).toLong()
        withOpenWallet { kit.estimateFee(amountInPiconero, address, memo, activeAccount) }.scaledDown(DECIMALS)
    }

    // JNI: builds and signs the transfer, as long as a send takes, and drops it
    override suspend fun estimateSendAll(
        address: String,
        memo: String?,
        selectedOutputs: List<String>?
    ): MoneroSendAll = withContext(Dispatchers.IO) {
        val estimate = withOpenWallet { kit.estimateSendAll(address, memo, selectedOutputs, activeAccount) }
        MoneroSendAll(
            amount = estimate.amount.scaledDown(DECIMALS),
            fee = estimate.fee.scaledDown(DECIMALS),
            transactionIds = estimate.transactionIds,
        )
    }

    // Set by stop(): the kit keeps its last sync state after it stops, so a replaced adapter
    // would otherwise still look open to withOpenWallet.
    @Volatile
    private var stopped = false

    // The node the kit was last asked to be on, in the form it is given
    @Volatile
    private var requestedNode = kit.nodeFlow.value.node

    // The kit holds no wallet object while it is still opening, or after the open or the start
    // failed, and its fee and send calls then fail with a bare "Wallet is NULL" that the
    // confirmation page shows as is. Refuse first, with the same words the send form uses for
    // these states. A wallet that failed to open is started again on the way out, since the
    // kit never retries by itself and the user is about to try again. Read from the kit, not
    // from balanceState, which follows it asynchronously.
    //
    // The wallet can still close between the check and the call. For a fee estimate the kit
    // reports that with an IllegalStateException ending in WALLET_CLOSED, which is mapped to
    // the same error; other IllegalStateExceptions carry node failures and pass through. A
    // send says it in its result.
    private inline fun <T> withOpenWallet(call: () -> T): T {
        val messageRes = when {
            stopped -> R.string.Swap_ErrorWalletNotSynced
            else -> when (kit.syncStateFlow.value.toAdapterState()) {
                is AdapterState.NotSynced -> {
                    refresh()
                    R.string.Swap_ErrorWalletNotSynced
                }
                AdapterState.Connecting -> R.string.Swap_ErrorWalletSyncing
                else -> null
            }
        }
        if (messageRes != null) throw LocalizedException(messageRes)

        try {
            return call()
        } catch (e: IllegalStateException) {
            if (e.message?.endsWith(WALLET_CLOSED) == true) throw LocalizedException(R.string.Swap_ErrorWalletNotSynced)
            throw e
        }
    }

    fun getSubaddresses(): List<Subaddress> {
        return kit.getSubaddresses(activeAccount)
    }

    val statusInfo: Map<String, Any>
        get() = kit.statusInfo()

    companion object {
        const val DECIMALS = 12

        // Tail of every closed-wallet failure message in the kit
        private const val WALLET_CLOSED = "Wallet is NULL"

        fun create(
            context: Context,
            wallet: Wallet,
            restoreSettings: RestoreSettings,
            nodeManager: MoneroNodeManager,
        ): MoneroAdapter {
            val node = nodeManager.currentNode
            val birthdayHeightStr: String?
            val seed: Seed
            when (val accountType = wallet.account.type) {
                is AccountType.Mnemonic -> {
                    birthdayHeightStr = restoreSettings.birthdayHeight?.toString()
                    seed = Seed.Bip39(accountType.words, accountType.passphrase)
                }

                is AccountType.MoneroWatchAccount -> {
                    birthdayHeightStr = accountType.restoreHeight.toString()
                    seed = Seed.WatchOnly(accountType.address, accountType.privateViewKey)
                }

                is AccountType.MoneroMnemonic -> {
                    birthdayHeightStr = restoreSettings.birthdayHeight?.toString()
                    seed = Seed.Electrum(accountType.words, accountType.passphrase)
                }

                else -> throw IllegalStateException("Unsupported account type: ${wallet.account.type.javaClass.simpleName}")
            }

            val birthdayHeightOrDate: String = when (wallet.account.origin) {
                AccountOrigin.Created -> {
                    birthdayHeightStr ?: LocalDate.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
                }

                AccountOrigin.Restored -> {
                    birthdayHeightStr ?: "0"
                }
            }

            val kit = MoneroKit.getInstance(
                context,
                seed,
                birthdayHeightOrDate,
                wallet.account.id,
                node.serialized,
                node.trusted,
                // With Auto-Select on, a send or a fee estimate the node fails goes on through
                // the other nodes Auto-Select may pick. A node the user picked stays the only
                // one their transfers are sent to. Read at the time of the send: the switch
                // can change.
                fallbackNodes = {
                    if (nodeManager.autoSelectEnabled) {
                        nodeManager.allNodes.map { DaemonNode(it.serialized, it.trusted) }
                    } else {
                        emptyList()
                    }
                },
            )

            val walletAccountId = wallet.account.id
            val activeAccountFlow = MutableStateFlow(App.localStorage.moneroActiveAccount(walletAccountId))
            val transactionsProvider = MoneroTransactionsProvider(activeAccountFlow)
            val transactionsAdapter = MoneroTransactionsAdapter(kit, transactionsProvider, wallet)

            return MoneroAdapter(
                kit,
                transactionsProvider,
                transactionsAdapter,
                App.backgroundManager,
                activeAccountFlow,
                App.localStorage,
                walletAccountId,
                nodeManager,
            )
        }

        fun clear(walletId: String) {
            MoneroKit.deleteWallet(App.instance, walletId)
        }
    }
}

/** Nothing was sent. The kit has already tried another node where it may. */
class MoneroNotSentException(val reason: SendResult.Reason, message: String?) : Exception(message)

/** The transfer may be in the network, and no node the kit could ask confirmed it. */
class MoneroSendUnknownException(val transactionHash: String?, message: String?) : Exception(message)

fun SyncState.toAdapterState(): AdapterState = when (this) {
    is SyncState.NotSynced -> {
        if (error is MoneroKit.SyncError.NotStarted) {
            AdapterState.Connecting
        } else {
            AdapterState.NotSynced(error)
        }
    }
    is SyncState.Synced -> AdapterState.Synced
    is SyncState.Connecting -> AdapterState.Connecting
    is SyncState.Syncing -> AdapterState.Syncing(
        progress = progress?.let {
            (it * 100).roundToInt().coerceAtMost(100)
        },
        blocksRemained = remainingBlocks
    )
}

fun AccountType.toMoneroSeed() = when (this) {
    is AccountType.Mnemonic -> Seed.Bip39(words, passphrase)
    is AccountType.MoneroMnemonic -> Seed.Electrum(words, passphrase)
    else -> throw IllegalArgumentException("Account type ${this.javaClass.simpleName} can not be converted to Monero Seed")
}

fun Balance.toBalanceData(): BalanceData {
    val available = unlocked.scaledDown(MoneroAdapter.DECIMALS)
    val pending = (all - unlocked).coerceAtLeast(0).scaledDown(MoneroAdapter.DECIMALS)
    return BalanceData(available, pending = pending)
}

fun MoneroAccount.toAccountInfo() = MoneroAccountInfo(
    index = index,
    label = label,
    balance = balance.all.scaledDown(MoneroAdapter.DECIMALS),
    unlocked = balance.unlocked.scaledDown(MoneroAdapter.DECIMALS),
)