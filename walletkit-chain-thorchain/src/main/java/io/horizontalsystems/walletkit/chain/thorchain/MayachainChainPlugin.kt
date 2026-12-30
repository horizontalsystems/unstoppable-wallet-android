package io.horizontalsystems.walletkit.chain.thorchain

import io.horizontalsystems.walletkit.core.App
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
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.address.AddressHandlerThorchain
import io.horizontalsystems.walletkit.modules.address.IAddressHandler
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.AbstractSendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceThorchain
import io.horizontalsystems.walletkit.modules.send.address.EnterAddressValidator
import io.horizontalsystems.walletkit.modules.send.address.ThorchainAddressValidator
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.chain.SendMemoSupport
import io.horizontalsystems.walletkit.modules.memo.MemoVisibility
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.thorchainkit.ThorchainKit
import io.horizontalsystems.thorchainkit.network.Network
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class MayachainChainPlugin : ChainPlugin {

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

    override val blockchainType: BlockchainType = BlockchainType.Mayachain

    val rpcSourceManager by lazy {
        ThorchainRpcSourceManager(
            App.blockchainSettingsStorage,
            App.marketKit,
            BlockchainType.Mayachain,
            ThorchainRpcSourceManager.mayachainSources,
        )
    }

    val kitManager by lazy {
        ThorchainKitManager(
            App.backgroundManager,
            rpcSourceManager,
            Network.MayaMainnet,
            BlockchainType.Mayachain,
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
            BlockchainType.Mayachain,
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

    // the kit's database for the account: balances and history with its memos (checklist ACC-3)
    override fun clearAccountData(accountId: String) {
        ThorchainKit.clear(App.instance, Network.MayaMainnet, accountId)
    }

    override fun createTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val baseToken = App.coinManager.getToken(TokenQuery(BlockchainType.Mayachain, TokenType.Native)) ?: return null
        val thorchainKitWrapper = kitManager.getThorchainKitWrapper(source.account)

        val transactionConverter = ThorchainTransactionConverter(
            App.coinManager,
            source,
            thorchainKitWrapper.thorchainKit.receiveAddress,
            baseToken,
            BlockchainType.Mayachain,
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

    override suspend fun refreshKit() {
        kitManager.thorchainKitWrapper?.thorchainKit?.refresh()
    }

    override suspend fun swapDestinationAddress(account: Account): String =
        withContext(Dispatchers.IO) { kitManager.getAddress(account) }

    override fun sendTransactionService(token: Token): AbstractSendTransactionService {
        val adapter = App.adapterManager.getAdapterForToken<ThorchainAdapter>(token)
            ?: throw IllegalStateException("ThorchainAdapter is null")
        return SendTransactionServiceThorchain(adapter, BlockchainType.Mayachain)
    }

    // Only the settlement coin is served on Maya; it lists no secured assets.
    override fun swapAssetTokenType(assetIdentifier: String): TokenType? =
        if (assetIdentifier == "MAYA.CACAO") TokenType.Native else null

    override fun addressHandlers(): List<IAddressHandler> =
        listOf(AddressHandlerThorchain(Network.MayaMainnet, BlockchainType.Mayachain))

    override fun addressValidator(token: Token): EnterAddressValidator = ThorchainAddressValidator(token)

}
