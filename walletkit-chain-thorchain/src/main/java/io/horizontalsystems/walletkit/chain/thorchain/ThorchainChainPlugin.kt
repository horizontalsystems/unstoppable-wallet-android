package io.horizontalsystems.walletkit.chain.thorchain

import androidx.compose.runtime.Composable
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionData
import java.math.BigDecimal
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.adapters.ThorchainTransactionConverter
import io.horizontalsystems.walletkit.core.adapters.ThorchainTransactionsAdapter
import io.horizontalsystems.walletkit.core.chain.ChainPlugin
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.core.managers.ThorchainAccountManager
import io.horizontalsystems.walletkit.core.signing.PublicKeyRequest
import io.horizontalsystems.walletkit.core.signing.thorchainSigningKey
import io.horizontalsystems.walletkit.core.managers.ThorchainKitManager
import io.horizontalsystems.walletkit.core.managers.ThorchainRpcSourceManager
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.address.AddressHandlerThorchain
import io.horizontalsystems.walletkit.modules.address.IAddressHandler
import io.horizontalsystems.walletkit.modules.blockchainsettings.BlockchainSettingsModule
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.AbstractSendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceThorchain
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.send.address.EnterAddressValidator
import io.horizontalsystems.walletkit.modules.send.address.ThorchainAddressValidator
import io.horizontalsystems.walletkit.modules.thorchainnetwork.ThorchainNetworkPage
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.chain.SendMemoSupport
import io.horizontalsystems.walletkit.modules.memo.MemoVisibility
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.thorchainkit.models.Asset as ThorAsset
import io.horizontalsystems.thorchainkit.models.ThorchainAssetResolver
import io.horizontalsystems.thorchainkit.ThorchainKit
import io.horizontalsystems.thorchainkit.network.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class ThorchainChainPlugin : ChainPlugin {

    override fun sendTransactionData(
        token: Token,
        amount: BigDecimal,
        address: String,
        memo: String?,
        extraInput: String?,
        settings: SendChainSettings?,
    ) = SendTransactionData.Thorchain.Send(address, amount, memo.orEmpty())

    override suspend fun sendMemoSupport(token: Token, address: String?) =
        SendMemoSupport(maxBytes = 250, visibility = MemoVisibility.Public)

    override val blockchainType: BlockchainType = BlockchainType.Thorchain

    val rpcSourceManager by lazy {
        ThorchainRpcSourceManager(
            App.blockchainSettingsStorage,
            App.marketKit,
            BlockchainType.Thorchain,
            ThorchainRpcSourceManager.thorchainSources,
        )
    }

    val kitManager by lazy {
        ThorchainKitManager(
            App.backgroundManager,
            rpcSourceManager,
            Network.Mainnet,
            BlockchainType.Thorchain,
            App.accountSigningKeys,
        )
    }

    private val accountManager by lazy {
        ThorchainAccountManager(
            App.accountManager,
            App.walletManager,
            kitManager,
            App.marketKit,
            App.tokenAutoEnableManager,
            BlockchainType.Thorchain,
        )
    }

    override suspend fun onAppStart() {
        accountManager.start()
    }

    override fun createAdapter(wallet: Wallet, restoreSettings: RestoreSettings): IAdapter? =
        when (wallet.token.type) {
            TokenType.Native,
            is TokenType.ThorchainAsset -> ThorchainAdapter(kitManager.getThorchainKitWrapper(wallet.account), wallet)
            else -> null
        }

    // What is kept per account: the kit's database (balances, bonds, history with its memos)
    // and the set of nodes the user hid on the Bonding page (checklist ACC-3).
    override fun clearAccountData(accountId: String) {
        ThorchainKit.clear(App.instance, Network.Mainnet, accountId)
        App.localStorage.setThorchainHiddenNodes(accountId, emptySet())
    }

    override fun createTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val baseToken = App.coinManager.getToken(TokenQuery(BlockchainType.Thorchain, TokenType.Native)) ?: return null
        val thorchainKitWrapper = kitManager.getThorchainKitWrapper(source.account)

        val transactionConverter = ThorchainTransactionConverter(
            App.coinManager,
            source,
            thorchainKitWrapper.thorchainKit.receiveAddress,
            baseToken,
            BlockchainType.Thorchain,
            thorchainKitWrapper.thorchainKit.network,
        )

        return ThorchainTransactionsAdapter(thorchainKitWrapper, transactionConverter)
    }

    // One key serves THORChain and Maya
    override fun publicKeyRequests(account: Account): List<PublicKeyRequest> =
        listOfNotNull(account.type.thorchainSigningKey()).map { PublicKeyRequest(it, PublicKeyRequest.Kind.PublicKey) }

    override fun unlink(account: Account) {
        kitManager.unlink(account)
    }

    override val walletReloadTrigger: Flow<*>
        get() = kitManager.kitStoppedFlow

    // The settings row shows the current RPC source, so it refreshes on source changes
    // (the kit-stopped signal only fires when a running kit restarts).
    override val settingsRefreshTrigger: Flow<*>
        get() = rpcSourceManager.rpcSourceUpdatedFlow

    override fun statusInfo(): Map<String, Any>? = kitManager.statusInfo

    override suspend fun refreshKit() {
        kitManager.thorchainKitWrapper?.thorchainKit?.refresh()
    }

    override fun networkSettingsPage(): HSPage = ThorchainNetworkPage

    override fun blockchainSettingsItem(): BlockchainSettingsModule.BlockchainItem.Chain? {
        val blockchain = rpcSourceManager.blockchain ?: return null
        return BlockchainSettingsModule.BlockchainItem.Chain(
            blockchain = blockchain,
            subtitle = rpcSourceManager.rpcSource.name,
            btcLike = false,
            page = ThorchainNetworkPage,
            statEvent = StatEvent.Open(StatPage.BlockchainSettingsThorchain),
        )
    }

    override fun backupSyncSourceName(): String = rpcSourceManager.rpcSource.name

    override suspend fun swapDestinationAddress(account: Account): String =
        withContext(Dispatchers.IO) { kitManager.getAddress(account) }

    override fun sendTransactionService(token: Token): AbstractSendTransactionService {
        val adapter = App.adapterManager.getAdapterForToken<ThorchainAdapter>(token)
            ?: throw IllegalStateException("ThorchainAdapter is null")
        return SendTransactionServiceThorchain(adapter, BlockchainType.Thorchain)
    }

    // The swap server names THORChain-native assets by their notation (THOR.RUNE, THOR.RUJI,
    // BTC-BTC); the kit's resolver turns that into the bank denom, including the irregular
    // ones (RUJI is `x/ruji`), which is what marketkit keys the token on.
    override fun swapAssetTokenType(assetIdentifier: String): TokenType? {
        // One identifier the kit cannot parse must not take the whole provider down with it.
        val asset = try {
            ThorAsset.fromString(assetIdentifier)
        } catch (_: Exception) {
            return null
        }
        val denom = ThorchainAssetResolver.denomFor(asset)
        return if (denom == ThorchainAssetResolver.nativeDenom) TokenType.Native else TokenType.ThorchainAsset(denom)
    }

    override fun addressHandlers(): List<IAddressHandler> =
        listOf(AddressHandlerThorchain(Network.Mainnet, BlockchainType.Thorchain))

    override fun addressValidator(token: Token): EnterAddressValidator = ThorchainAddressValidator(token)

    @Composable
    override fun TokenBalanceExtraCells(wallet: Wallet, navigation: HSNavigation) {
        ThorchainBondedCell(wallet, navigation)
    }

}
