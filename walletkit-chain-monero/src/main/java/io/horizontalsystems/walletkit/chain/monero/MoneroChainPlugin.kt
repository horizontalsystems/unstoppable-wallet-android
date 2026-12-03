package io.horizontalsystems.walletkit.chain.monero

import android.content.Context
import androidx.compose.runtime.Composable
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionData
import java.math.BigDecimal
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.adapters.MoneroAdapter
import io.horizontalsystems.walletkit.core.adapters.MoneroSendUnknownException
import io.horizontalsystems.walletkit.core.adapters.toMoneroSeed
import io.horizontalsystems.walletkit.core.chain.ChainKeyRow
import io.horizontalsystems.walletkit.core.chain.ChainPlugin
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.core.managers.MoneroBirthdayProvider
import io.horizontalsystems.walletkit.core.managers.MoneroNodeManager
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.address.IAddressHandler
import io.horizontalsystems.walletkit.modules.blockchainsettings.BlockchainSettingsModule
import io.horizontalsystems.walletkit.modules.manageaccount.showmonerokey.ShowMoneroKeyModule
import io.horizontalsystems.walletkit.modules.manageaccount.showmonerokey.ShowMoneroKeyPage
import io.horizontalsystems.walletkit.modules.moneronetwork.MoneroNetworkPage
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.AbstractSendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceMonero
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.receive.monero.ReceiveMoneroScreen
import io.horizontalsystems.walletkit.modules.send.address.EnterAddressValidator
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.chain.SendMemoSupport
import io.horizontalsystems.walletkit.modules.memo.MemoVisibility
import io.horizontalsystems.monerokit.MoneroKit
import io.horizontalsystems.monerokit.MoneroMnemonic
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.LocalDate
import java.util.Date
import kotlin.reflect.KClass
import io.horizontalsystems.walletkit.modules.send.monero.v2.SendMoneroSettingsPage
import io.horizontalsystems.walletkit.modules.send.monero.v2.MoneroSendSettings

class MoneroChainPlugin(
    private val context: () -> Context,
    private val moneroNodeManager: () -> MoneroNodeManager,
) : ChainPlugin {

    override fun sendSettingsPage(wallet: Wallet, address: String?): HSPage = SendMoneroSettingsPage(wallet)

    override fun depositTransactionData(
        token: Token,
        data: SendTransactionData,
        settings: SendChainSettings?,
    ): SendTransactionData {
        if (data !is SendTransactionData.Monero) return data
        return data.copy(selectedOutputs = (settings as? MoneroSendSettings)?.unspentOutputs)
    }

    override fun sendAvailableBalance(token: Token, settings: SendChainSettings?): BigDecimal? {
        val outputs = (settings as? MoneroSendSettings)?.unspentOutputs ?: return null
        return outputs.sumOf { it.amount }
    }

    override fun sendTransactionData(
        token: Token,
        amount: BigDecimal,
        address: String,
        memo: String?,
        extraInput: String?,
        settings: SendChainSettings?,
    ) = SendTransactionData.Monero(
        address = address,
        amount = amount,
        memo = memo,
        selectedOutputs = (settings as? MoneroSendSettings)?.unspentOutputs,
    )

    override suspend fun sendMemoSupport(token: Token, address: String?) =
        SendMemoSupport(maxBytes = 120, visibility = MemoVisibility.Offchain)

    private val reselectScope = CoroutineScope(Dispatchers.Default)

    override val blockchainType: BlockchainType = BlockchainType.Monero

    private val birthdayProvider by lazy { MoneroBirthdayProvider() }

    override fun createAdapter(wallet: Wallet, restoreSettings: RestoreSettings): IAdapter =
        MoneroAdapter.create(
            context = context(),
            wallet = wallet,
            restoreSettings = restoreSettings,
            nodeManager = moneroNodeManager(),
        )

    override fun clearAccountData(accountId: String) {
        MoneroAdapter.clear(accountId)
    }

    override suspend fun onAppStart() {
        val nodeManager = moneroNodeManager()
        nodeManager.nodePinger = { serialized ->
            MoneroKit.pingNodes(context(), serialized).map {
                MoneroNodeManager.NodePingResult(it.serialized, it.isValid, it.responseTime, it.height)
            }
        }
        // Auto-Select: probe only when Monero is in use. The pinger is set either way: the
        // node settings screen and a wallet added later need it.
        nodeManager.repickNodeOnStartup(::isInUseAtStartup)
    }

    override suspend fun onEnterForeground() = reselectFastestIfUnsynced(retryIfNoSwitch = false)

    override suspend fun refreshKit() = reselectFastestIfUnsynced(retryIfNoSwitch = false)

    // The watcher's two-strike gate means the stall is persistent, so when no better node
    // exists the adapter is rebuilt on the current one — a terminally stopped sync only
    // recovers with a fresh start. Foreground/refresh skip that: they can fire on a
    // transient blip where a forced rebuild would churn.
    override suspend fun onSyncStalled() = reselectFastestIfUnsynced(retryIfNoSwitch = true)

    /**
     * Switches to the fastest reachable node when the current one has stopped working.
     *
     * Gated on an unsynced wallet so a healthy connection is never churned, and on connectivity
     * so a dead phone network is not mistaken for a dead node.
     */
    private fun reselectFastestIfUnsynced(retryIfNoSwitch: Boolean) {
        if (!App.connectivityManager.isConnected) return
        if (!hasUnsyncedWallet()) return

        // Launched rather than awaited: the probe can take seconds and both callers are latency
        // sensitive — refreshKit() is awaited by the balance pull-to-refresh spinner, and the
        // foreground hook runs plugins one after another. The switch lands asynchronously: the
        // adapter hands the new node to the kit. The manager guards with a mutex, so
        // overlapping calls collapse.
        reselectScope.launch {
            try {
                // The restart runs when no node was moved to. Also with Auto-Select off: a
                // sync that stopped for good only comes back with a fresh start, and the node
                // stays the one the user picked. Not after a reselection that was skipped:
                // another one is at work, or the user has just taken over, and a restart would
                // cut across that. It runs before another reselection can begin.
                moneroNodeManager().reselectFastestNode {
                    if (retryIfNoSwitch && hasUnsyncedWallet()) moneroNodeManager().retryCurrentNode()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Timber.e(e, "Monero node reselect failed")
            }
        }
    }

    // The kit deals with a node that fails a fee estimate or a send itself: before the
    // broadcast it moves to another node and does the work again there, after it it hands the
    // same signed transaction to the other nodes. What is left for the screen is a transfer
    // no node confirmed.
    override fun classifyNodeError(error: Throwable): NodeError? = when (error) {
        is MoneroSendUnknownException -> NodeError(preBroadcast = false, transactionHash = error.transactionHash)
        else -> null
    }

    override val switchesNodeForSend: Boolean = true

    // The node changes with the wallet open, so the adapter stays and there is nothing to wait for
    override suspend fun failoverForSend(token: Token): String? =
        moneroNodeManager().switchAwayFromNode()?.name

    override fun addressHandlers(): List<IAddressHandler> = listOf(AddressHandlerMonero())

    override fun addressValidator(token: Token): EnterAddressValidator = MoneroAddressValidator()

    override fun newWalletBirthdayHeight(): Long = birthdayProvider.restoreHeightForNewWallet()

    override fun firstBlockDate(): LocalDate = LocalDate.of(2014, 4, 18)

    override suspend fun estimateBlockDate(height: Long): Date? = MoneroKit.dateForRestoreHeight(height)

    override suspend fun estimateBlockHeightFromDate(date: Date): Long = MoneroKit.restoreHeightForDate(date)

    // Only a restart of the kit on its node: a node change keeps the wallet and its adapter
    override val walletReloadTrigger: Flow<*>
        get() = moneroNodeManager().currentNodeUpdatedFlow

    override val settingsRefreshTrigger: Flow<*>
        get() = moneroNodeManager().let { merge(it.currentNodeUpdatedFlow, it.nodeChangedFlow) }

    override fun statusInfo(): Map<String, Any>? {
        val wallet = App.walletManager.activeWallets
            .firstOrNull { it.token.blockchainType == BlockchainType.Monero } ?: return null
        return App.adapterManager.getAdapterForWallet<MoneroAdapter>(wallet)?.statusInfo
    }

    override fun networkSettingsPage(): HSPage = MoneroNetworkPage

    override fun blockchainSettingsItem(): BlockchainSettingsModule.BlockchainItem.Chain? {
        val nodeManager = moneroNodeManager()
        val blockchain = nodeManager.blockchain ?: return null
        return BlockchainSettingsModule.BlockchainItem.Chain(
            blockchain = blockchain,
            subtitle = nodeManager.currentNode.name,
            btcLike = true,
            page = MoneroNetworkPage,
            statEvent = StatEvent.OpenBlockchainSettingsCryptoNote(blockchain.uid),
        )
    }

    override suspend fun swapDestinationAddress(account: Account): String? =
        withContext(Dispatchers.IO) {
            MoneroKit.getAddress(account.type.toMoneroSeed(), 0, 1)
        }

    override fun sendTransactionService(token: Token): AbstractSendTransactionService {
        val adapter = App.adapterManager.getAdapterForToken<MoneroAdapter>(token)
            ?: throw IllegalStateException("MoneroAdapter is null")
        return SendTransactionServiceMonero(adapter)
    }


    override val hasReceiveScreen: Boolean get() = true

    @Composable
    override fun ReceiveScreen(navigation: HSNavigation, wallet: Wallet, receiveEntryPointDestId: KClass<out HSPage>?) {
        ReceiveMoneroScreen(navigation, wallet, receiveEntryPointDestId)
    }

    override fun validateWatchViewKey(viewKey: String, address: String) {
        MoneroKit.validatePrivateViewKey(viewKey, address)
    }

    override fun altMnemonicSuggestions(word: String): List<String> = MoneroMnemonic.suggestions(word)

    override fun isAltMnemonicWord(word: String, partial: Boolean): Boolean =
        MoneroMnemonic.isValidWord(word, partial)

    override val altMnemonicWordCount: Int get() = MoneroMnemonic.WORD_COUNT

    override fun buildAltMnemonicAccount(words: List<String>, passphrase: String): AccountType? = try {
        MoneroMnemonic.validateChecksum(words)
        // The passphrase is wallet2's seed offset. A whitespace-only value would derive a
        // real offset wallet, yet local backup drops it (isNotBlank) and restores it as "",
        // silently yielding a different wallet — collapse blank to empty so every consumer
        // (backup, stats, description) agrees the offset is absent.
        AccountType.MoneroMnemonic(words, passphrase.ifBlank { "" })
    } catch (e: Exception) {
        null
    }

    override fun privateKeyRows(account: Account): List<ChainKeyRow> =
        ShowMoneroKeyModule.getPrivateMoneroKeys(account)?.let { keys ->
            listOf(
                ChainKeyRow(
                    titleRes = R.string.PrivateKeys_MoneroPrivateKey,
                    descriptionRes = R.string.PrivateKeys_MoneroPrivateKeyDescription,
                    page = ShowMoneroKeyPage(ShowMoneroKeyPage.Input(keys)),
                    statPage = StatPage.MoneroPrivateKey,
                )
            )
        }.orEmpty()

    override fun publicKeyRows(account: Account): List<ChainKeyRow> =
        ShowMoneroKeyModule.getPublicMoneroKeys(account)?.let { keys ->
            listOf(
                ChainKeyRow(
                    titleRes = R.string.PublicKeys_MoneroPublicKey,
                    descriptionRes = R.string.PublicKeys_MoneroPublicKeyDescription,
                    page = ShowMoneroKeyPage(ShowMoneroKeyPage.Input(keys)),
                    statPage = StatPage.MoneroPublicKey,
                )
            )
        }.orEmpty()

    @Composable
    override fun TokenBalanceExtraCells(wallet: Wallet, navigation: HSNavigation) {
        MoneroAccountCell(wallet, navigation)
    }
}
