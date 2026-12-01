package io.horizontalsystems.walletkit.chain.tron

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.tronkit.TronKit
import io.horizontalsystems.tronkit.network.Network
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionData
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.core.address.AddressChecker
import io.horizontalsystems.walletkit.core.address.Trc20AddressValidator
import io.horizontalsystems.walletkit.core.adapters.Trc20Adapter
import io.horizontalsystems.walletkit.core.adapters.TronAdapter
import io.horizontalsystems.walletkit.core.adapters.TronTransactionConverter
import io.horizontalsystems.walletkit.core.adapters.TronTransactionsAdapter
import io.horizontalsystems.walletkit.core.chain.ChainKeyRow
import io.horizontalsystems.walletkit.core.chain.ChainPlugin
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.core.managers.TronAccountManager
import io.horizontalsystems.walletkit.core.managers.TronKitManager
import io.horizontalsystems.walletkit.core.managers.TronSourcePinger
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.toRawHexString
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.entities.transactionrecords.tron.TronApproveTransactionRecord
import io.horizontalsystems.walletkit.modules.addtoken.AddTokenModule
import io.horizontalsystems.walletkit.modules.addtoken.AddTronTokenBlockchainService
import io.horizontalsystems.walletkit.modules.address.AddressHandlerTron
import io.horizontalsystems.walletkit.modules.address.IAddressHandler
import io.horizontalsystems.walletkit.modules.balance.BalanceModule
import io.horizontalsystems.walletkit.modules.blockchainsettings.BlockchainSettingsModule
import io.horizontalsystems.walletkit.modules.manageaccount.evmaddress.AddressPage
import io.horizontalsystems.walletkit.modules.manageaccount.evmprivatekey.PrivateKeyPage
import io.horizontalsystems.walletkit.modules.multiswap.action.ActionApprove
import io.horizontalsystems.walletkit.modules.multiswap.action.ActionRevoke
import io.horizontalsystems.walletkit.modules.multiswap.action.ISwapProviderAction
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.AbstractSendTransactionService
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceTron
import io.horizontalsystems.walletkit.modules.send.address.EnterAddressValidator
import io.horizontalsystems.walletkit.modules.send.address.TronAddressValidator
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import java.math.BigDecimal
import java.math.BigInteger
import kotlinx.coroutines.flow.Flow
import io.horizontalsystems.tronkit.transaction.Signer as TronSigner

class TronChainPlugin : ChainPlugin {

    // A broadcast no node answered, for a transaction no node has yet: it may be out, or still
    // get there. The kit names it, so the screen looks for that transaction and does not offer
    // another send, which would be a second transaction. The kit already goes through its
    // other nodes by itself, so there is no node for the screen to move to.
    override fun classifyNodeError(error: Throwable): NodeError? =
        generateSequence(error) { it.cause }
            .filterIsInstance<TronKit.TransactionError.BroadcastUnconfirmed>()
            .firstOrNull()
            ?.let { NodeError(preBroadcast = false, transactionHash = it.txId) }

    // Besides the nodes of the selected source the kit asks TronGrid, which serves the history
    // whatever source is selected: a source that has died does not leave the question open
    override suspend fun isTransactionSent(transactionHash: String): Boolean =
        kitManager.tronKitWrapper?.tronKit?.confirmSent(transactionHash) ?: false

    override fun sendTransactionData(
        token: Token,
        amount: BigDecimal,
        address: String,
        memo: String?,
        extraInput: String?,
        settings: SendChainSettings?,
    ) = SendTransactionData.Tron.Simple(address, amount)

    override val blockchainType = BlockchainType.Tron

    val kitManager by lazy { TronKitManager(App.evmSyncSourceManager, App.backgroundManager) }

    private val accountManager by lazy {
        TronAccountManager(
            App.accountManager,
            App.walletManager,
            App.marketKit,
            kitManager,
            App.tokenAutoEnableManager
        )
    }

    override suspend fun onAppStart() {
        accountManager.start()

        // Auto-Select: probe only when Tron is in use. The kit already falls over between
        // built-in sources on its own; this only moves the preferred one when the stored
        // source is dead, stale or clearly slower.
        if (!isInUseAtStartup()) return
        App.evmSyncSourceManager.autoSelect.repickOnStartup(
            BlockchainType.Tron,
            TronSourcePinger.LAG_THRESHOLD,
            TronSourcePinger(App.appConfigProvider.trongridApiKeys)::probe,
        )
    }

    override fun createAdapter(wallet: Wallet, restoreSettings: RestoreSettings): IAdapter? =
        when (val tokenType = wallet.token.type) {
            TokenType.Native -> TronAdapter(kitManager.getTronKitWrapper(wallet.account))
            is TokenType.Eip20 -> {
                baseToken()?.let { baseToken ->
                    Trc20Adapter(
                        kitManager.getTronKitWrapper(wallet.account),
                        tokenType.address,
                        wallet,
                        App.coinManager,
                        baseToken,
                        App.evmLabelManager
                    )
                }
            }
            else -> null
        }

    override fun createTransactionsAdapter(source: TransactionSource): ITransactionsAdapter? {
        val baseToken = baseToken() ?: return null
        val tronKitWrapper = kitManager.getTronKitWrapper(source.account)
        val converter = TronTransactionConverter(App.coinManager, tronKitWrapper, source, baseToken, App.evmLabelManager)
        return TronTransactionsAdapter(tronKitWrapper, converter)
    }

    private fun baseToken(): Token? =
        App.coinManager.getToken(TokenQuery(BlockchainType.Tron, TokenType.Native))

    override fun unlink(account: Account) {
        kitManager.unlink(account)
    }

    override fun clearAccountData(accountId: String) {
        TronAdapter.clear(accountId)
    }

    override fun statusInfo(): Map<String, Any>? = kitManager.statusInfo

    override suspend fun refreshKit() {
        kitManager.tronKitWrapper?.tronKit?.refresh()
    }

    override val walletReloadTrigger: Flow<*>
        get() = kitManager.kitStoppedFlow

    override suspend fun swapDestinationAddress(account: Account): String? =
        kitManager.getAddress(account)

    override suspend fun balanceWarning(wallet: Wallet): BalanceModule.BalanceWarning? {
        val adapter = App.adapterManager.getAdapterForWallet<io.horizontalsystems.walletkit.core.adapters.BaseTronAdapter>(wallet)
            ?: return null
        return if (!adapter.tronKit.accountActive) {
            BalanceModule.BalanceWarning.TronInactiveAccountWarning
        } else {
            null
        }
    }

    override fun addressHandlers(): List<IAddressHandler> = listOf(AddressHandlerTron())

    override fun addressValidator(
        token: Token,
        allowOwnAddress: Boolean,
        transparentOnly: Boolean,
    ): EnterAddressValidator = TronAddressValidator(token, App.adapterManager, allowOwnAddress)

    override fun blacklistAddressChecker(): AddressChecker = Trc20BlacklistAddressChecker(Trc20AddressValidator())

    override val supportsCustomTokens: Boolean get() = true

    override fun addTokenBlockchainService(blockchain: Blockchain): AddTokenModule.IAddTokenBlockchainService =
        AddTronTokenBlockchainService.getInstance(blockchain)

    override fun blockchainSettingsItem(): BlockchainSettingsModule.BlockchainItem? =
        App.marketKit.blockchain(BlockchainType.Tron.uid)?.let { blockchain ->
            BlockchainSettingsModule.BlockchainItem.Evm(
                blockchain,
                App.evmSyncSourceManager.getSyncSource(BlockchainType.Tron)
            )
        }

    override fun sendTransactionService(token: Token): AbstractSendTransactionService =
        SendTransactionServiceTron(token)


    override suspend fun eip20Allowance(token: Token, spenderAddress: String): BigDecimal? {
        if (token.type !is TokenType.Eip20) return null

        val trc20Adapter = App.adapterManager.getAdapterForToken<Trc20Adapter>(token) ?: return null
        return trc20Adapter.allowance(spenderAddress)
    }

    override suspend fun eip20ApproveAction(
        allowance: BigDecimal?,
        amountIn: BigDecimal,
        spenderAddress: String,
        token: Token,
    ): ISwapProviderAction? {
        if (allowance == null || allowance >= amountIn) return null
        val trc20Adapter = App.adapterManager.getAdapterForToken<Trc20Adapter>(token) ?: return null

        val approveTransaction = trc20Adapter.getPendingTransactions()
            .filterIsInstance<TronApproveTransactionRecord>()
            .filter { it.spender.equals(spenderAddress, true) }
            .maxByOrNull { it.timestamp }

        val revoke = allowance > BigDecimal.ZERO && isUsdt(token)

        return if (revoke) {
            val revokeInProgress = approveTransaction != null && approveTransaction.value.zeroValue
            ActionRevoke(
                token,
                spenderAddress,
                revokeInProgress,
                allowance
            )
        } else {
            val approveInProgress = approveTransaction != null && !approveTransaction.value.zeroValue
            ActionApprove(
                amountIn,
                spenderAddress,
                token,
                approveInProgress
            )
        }
    }

    private fun isUsdt(token: Token): Boolean {
        val tokenType = token.type

        return token.blockchainType is BlockchainType.Tron
                && tokenType is TokenType.Eip20
                && tokenType.address.lowercase() == "TR7NHqjeKQxGTCi8q8ZY4pL8otSzgjLj6t".lowercase()
    }

    override fun privateKeyRows(account: Account): List<ChainKeyRow> {
        val privateKey = when (val accountType = account.type) {
            is AccountType.Mnemonic -> privateKeyHex(TronSigner.privateKey(accountType.seed, Network.Mainnet))
            is AccountType.TronPrivateKey -> privateKeyHex(accountType.key)
            else -> null
        } ?: return emptyList()

        return listOf(
            ChainKeyRow(
                titleRes = R.string.PrivateKeys_TronPrivateKey,
                descriptionRes = R.string.PrivateKeys_TronPrivateKeyDescription,
                page = PrivateKeyPage(PrivateKeyPage.Input(privateKey, PrivateKeyPage.Type.Tron)),
                statPage = StatPage.TronPrivateKey,
            )
        )
    }

    override fun publicKeyRows(account: Account): List<ChainKeyRow> {
        val address = when (val accountType = account.type) {
            is AccountType.Mnemonic -> {
                val privateKey = TronSigner.privateKey(accountType.seed, Network.Mainnet)
                TronSigner.address(privateKey, Network.Mainnet).base58
            }

            is AccountType.TronPrivateKey ->
                // Same validity rule as privateKeyRows — an out-of-range key must not be
                // silently reduced modulo the curve order into a foreign address.
                if (normalizedKeyBytes(accountType.key) != null) {
                    TronSigner.address(accountType.key, Network.Mainnet).base58
                } else {
                    null
                }

            else -> null
        } ?: return emptyList()

        return listOf(
            ChainKeyRow(
                titleRes = R.string.PublicKeys_TronAddress,
                descriptionRes = R.string.PublicKeys_TronAddress_Description,
                page = AddressPage(AddressPage.Input(address, AddressPage.Type.Tron)),
                statPage = StatPage.TronAddress,
            )
        )
    }

    /** Renders a private key as its canonical 64-char hex form, or null for values no 32-byte key can produce. */
    private fun privateKeyHex(key: BigInteger): String? = normalizedKeyBytes(key)?.toRawHexString()

    // A value outside the valid secp256k1 scalar range [1, n-1] yields null — the key
    // screens omit their row rather than showing a key or address the account does not
    // hold (the signer would silently reduce such a value modulo the curve order). Same
    // range the restore flow accepts in RestorePrivateKeyViewModel.getValidPrivateKey.
    // BigInteger.toByteArray() drops leading zero bytes and may prepend a sign byte, so
    // valid values are normalized to exactly 32 bytes.
    private fun normalizedKeyBytes(key: BigInteger): ByteArray? {
        if (key <= BigInteger.ZERO || key >= secp256k1Order) return null
        val bytes = key.toByteArray()
        val stripped = if (bytes.size == 33 && bytes[0] == 0.toByte()) bytes.copyOfRange(1, 33) else bytes
        return if (stripped.size < 32) ByteArray(32 - stripped.size) + stripped else stripped
    }

    private val secp256k1Order = BigInteger(
        "fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141",
        16
    )
}

private class Trc20BlacklistAddressChecker(
    private val validator: Trc20AddressValidator
) : AddressChecker {
    override suspend fun isClear(address: Address, token: Token): Boolean = validator.isClear(address, token)
    override fun supports(token: Token): Boolean = validator.supports(token)
}
