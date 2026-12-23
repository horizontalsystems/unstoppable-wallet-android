package io.horizontalsystems.walletkit.modules.multiswap

import androidx.compose.runtime.Composable
import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.core.chain.ChainPlugin
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.SpendPurpose
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.math.BigDecimal

class TokenBalanceServiceTest {

    private class FakeAction(override val inProgress: Boolean) : ISwapProviderAction {
        @Composable
        override fun getTitle() = ""

        @Composable
        override fun getTitleInProgress() = ""

        @Composable
        override fun executor(navigation: HSNavigation, onActionCompleted: () -> Unit): () -> Unit = {}
    }

    private class FakeZcashPlugin : ChainPlugin {
        override val blockchainType = BlockchainType.Zcash
        override fun clearAccountData(accountId: String) = Unit

        var balance: BigDecimal? = null
        // funds only a send may spend, as Zcash's post-quantum funds
        var sendOnly: BigDecimal = BigDecimal.ZERO
        var action: ISwapProviderAction? = null
        val requestedPurposes = mutableListOf<SpendPurpose>()

        override fun spendBalance(token: Token) = balance

        override fun spendBalance(token: Token, purpose: SpendPurpose) = when (purpose) {
            SpendPurpose.Send -> balance?.plus(sendOnly)
            SpendPurpose.Swap -> balance
        }

        override fun spendStep(
            token: Token,
            amount: BigDecimal,
            purpose: SpendPurpose,
        ): ISwapProviderAction? {
            requestedPurposes += purpose
            return action
        }
    }

    private class FakeBalanceAdapter(var available: BigDecimal) : IBalanceAdapter {
        override var balanceState: AdapterState = AdapterState.Synced
        val stateUpdates = MutableSharedFlow<Unit>()
        override var balanceStateUpdatedFlow: Flow<Unit> = stateUpdates
        override val balanceData: BalanceData get() = BalanceData(available)
        override val balanceUpdatedFlow = MutableSharedFlow<Unit>()
    }

    private class FakeAdapterManager(private val adapter: IBalanceAdapter) : IAdapterManager {
        override val adaptersReadyFlow: Flow<Map<Wallet, IAdapter>> = emptyFlow()
        override fun startAdapterManager() = Unit
        override suspend fun refresh() = Unit
        override fun <T> getAdapterForWallet(wallet: Wallet): T? = null
        @Suppress("UNCHECKED_CAST")
        override fun <T> getAdapterForToken(token: Token): T? = adapter as T
        override fun getBalanceAdapterForWallet(wallet: Wallet): IBalanceAdapter? = null
        override fun getReceiveAdapterForWallet(wallet: Wallet): IReceiveAdapter? = null
        override fun refreshByWallet(wallet: Wallet) = Unit
    }

    private val zec = Token(
        coin = Coin("zcash", "Zcash", "ZEC"),
        blockchain = Blockchain(BlockchainType.Zcash, "Zcash", null),
        type = TokenType.Native,
        decimals = 8,
    )

    private lateinit var plugin: FakeZcashPlugin
    private lateinit var adapter: FakeBalanceAdapter
    private lateinit var service: TokenBalanceService

    @Before
    fun setUp() {
        plugin = FakeZcashPlugin()
        ChainRegistry.register(plugin)
        adapter = FakeBalanceAdapter(BigDecimal("2"))
        service = TokenBalanceService(FakeAdapterManager(adapter), SpendPurpose.Send)
        service.setToken(zec)
    }

    @Test
    fun balance_comesFromChain() {
        plugin.balance = BigDecimal("12")
        service.refresh()

        assertEquals(BigDecimal("12"), service.stateFlow.value.balance)
    }

    @Test
    fun balance_isTheOneOfTheFormsPurpose() {
        plugin.balance = BigDecimal("12")
        plugin.sendOnly = BigDecimal("3")
        service.refresh()
        assertEquals(BigDecimal("15"), service.stateFlow.value.balance)

        val swap = TokenBalanceService(FakeAdapterManager(adapter), SpendPurpose.Swap)
        swap.setToken(zec)
        assertEquals(BigDecimal("12"), swap.stateFlow.value.balance)
    }

    @Test
    fun balance_fallsBackToAvailable() {
        assertEquals(BigDecimal("2"), service.stateFlow.value.balance)
    }

    @Test
    fun stepFromChain_replacesError() {
        val action = FakeAction(false)
        plugin.balance = BigDecimal("12")
        plugin.action = action
        service.refresh()
        service.setAmount(BigDecimal("8.5"))

        val state = service.stateFlow.value
        assertNull(state.error)
        assertSame(action, state.spendStep)
        assertEquals(listOf(SpendPurpose.Send), plugin.requestedPurposes)
    }

    @Test
    fun noStepWithinBalance_proceeds() {
        plugin.balance = BigDecimal("12")
        service.refresh()
        service.setAmount(BigDecimal("1.5"))

        val state = service.stateFlow.value
        assertNull(state.error)
        assertNull(state.spendStep)
    }

    @Test
    fun noStepAboveBalance_isInsufficient() {
        plugin.balance = BigDecimal("12")
        service.refresh()
        service.setAmount(BigDecimal("12.1"))

        val state = service.stateFlow.value
        assertEquals(SwapError.InsufficientBalanceFrom, state.error)
        assertNull(state.spendStep)
    }

    @Test
    fun stepEndsWhenFundsBecomeSpendable() {
        plugin.balance = BigDecimal("12")
        plugin.action = FakeAction(true)
        service.refresh()
        service.setAmount(BigDecimal("8.5"))

        plugin.action = null
        service.refresh()

        val state = service.stateFlow.value
        assertNull(state.error)
        assertNull(state.spendStep)
    }

    // Runs [notify] once followAdapter has subscribed and done its own first read, and returns
    // after the read that the notification causes: what is asserted next is that read's result.
    private fun followAdapterAndNotify(notify: suspend () -> Unit): Unit = runBlocking {
        val refreshes = MutableStateFlow(0)
        val job = launch(Dispatchers.Default) { service.followAdapter { refreshes.value++ } }
        try {
            withTimeout(5_000) {
                refreshes.first { it > 0 }
                val before = refreshes.value
                notify()
                refreshes.first { it > before }
            }
        } finally {
            job.cancel()
        }
    }

    @Test
    fun followAdapter_syncEndsWithoutBalanceChange_clearsSyncingError() {
        adapter.balanceState = AdapterState.Syncing()
        service.setAmount(BigDecimal("1"))
        assertTrue(service.stateFlow.value.error is WalletSyncing)

        followAdapterAndNotify {
            assertTrue(service.stateFlow.value.error is WalletSyncing)
            adapter.balanceState = AdapterState.Synced
            adapter.stateUpdates.emit(Unit)
        }

        assertNull(service.stateFlow.value.error)
    }

    @Test
    fun followAdapter_balanceChange_updatesBalance() {
        followAdapterAndNotify {
            adapter.available = BigDecimal("3")
            adapter.balanceUpdatedFlow.emit(Unit)
        }

        assertEquals(BigDecimal("3"), service.stateFlow.value.balance)
    }

    @Test
    fun followAdapter_syncStateChangeWithSameState_callsOnRefresh() {
        val stateBefore = service.stateFlow.value

        // Returns only after the refresh callback has run for the notification
        followAdapterAndNotify {
            adapter.balanceState = AdapterState.Syncing()
            adapter.stateUpdates.emit(Unit)
        }

        assertEquals(stateBefore, service.stateFlow.value)
    }

    @Test
    fun followAdapter_syncEndsBeforeSubscription_clearsSyncingError(): Unit = runBlocking {
        adapter.balanceState = AdapterState.Syncing()
        service.setAmount(BigDecimal("1"))
        // The sync ends as the flow is subscribed, and its notification is not replayed
        adapter.balanceStateUpdatedFlow = flow {
            adapter.balanceState = AdapterState.Synced
            awaitCancellation()
        }

        val job = launch(Dispatchers.Default) { service.followAdapter() }
        try {
            withTimeout(5_000) {
                service.stateFlow.first { it.error == null }
            }
        } finally {
            job.cancel()
        }
    }
}
