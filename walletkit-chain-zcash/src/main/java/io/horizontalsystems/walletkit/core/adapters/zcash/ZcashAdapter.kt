package io.horizontalsystems.walletkit.core.adapters.zcash

import android.content.Context
import android.util.Log
import cash.z.ecc.android.sdk.CloseableSynchronizer
import cash.z.ecc.android.sdk.SdkSynchronizer
import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.WalletInitMode
import cash.z.ecc.android.sdk.block.processor.CompactBlockProcessor
import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.ext.convertZecToZatoshi
import cash.z.ecc.android.sdk.ext.fromHex
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.AccountBalance
import cash.z.ecc.android.sdk.model.AccountCreateSetup
import cash.z.ecc.android.sdk.model.AccountImportSetup
import cash.z.ecc.android.sdk.model.AccountPurpose
import cash.z.ecc.android.sdk.model.BlockHeight
import cash.z.ecc.android.sdk.model.CreatedTransaction
import cash.z.ecc.android.sdk.model.FirstClassByteArray
import cash.z.ecc.android.sdk.model.PercentDecimal
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.TransactionOverview
import cash.z.ecc.android.sdk.model.TransactionState
import cash.z.ecc.android.sdk.model.UnifiedFullViewingKey
import cash.z.ecc.android.sdk.model.UnifiedAddressRequest
import cash.z.ecc.android.sdk.model.Zatoshi
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.android.sdk.type.AddressType
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import com.zodl.slipstream.SlipstreamSynchronizer
import io.horizontalsystems.bitcoincore.extensions.toReversedHex
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.IBalanceAdapter
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.core.adapters.zcash.ISendZcashAdapter
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.UnsupportedAccountException
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.managers.RestoreSettings
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinIncomingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinOutgoingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.zcash.ZcashShieldingTransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import io.horizontalsystems.walletkit.core.toRawHexString
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.Instant
import java.math.BigDecimal
import java.util.Date
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.max
import kotlin.math.min
import timber.log.Timber
import io.horizontalsystems.walletkit.entities.Account as WalletAccount

class ZcashAdapter(
    context: Context,
    private val wallet: Wallet,
    restoreSettings: RestoreSettings,
    private val localStorage: ILocalStorage,
    private val lightWalletEndpoint: LightWalletEndpoint,
    // The other servers the wallet may send through that answer, best first
    private val otherEndpointsThatAnswer: suspend () -> List<LightWalletEndpoint> = { emptyList() },
) : IAdapter, IBalanceAdapter, IReceiveAdapter, ITransactionsAdapter, ISendZcashAdapter {

    private val accountBirthday: Long?
    private val existingWallet = localStorage.zcashAccountIds.contains(wallet.account.id)
    private val confirmationsThreshold = 10
    private val decimalCount = 8
    private val network: ZcashNetwork = ZcashNetwork.Mainnet
    private val feeChangeHeight: Long = 1_077_550
    private val ironwoodActivationHeight: Long = when (network) {
        ZcashNetwork.Testnet -> 4_134_000
        else -> 3_428_143 // NU6.3 mainnet activation
    }

    private val appContext: Context = context.applicationContext
    private var migrationProposal: Proposal? = null

    private val synchronizer: CloseableSynchronizer
    private val transactionsProvider: ZcashTransactionsProvider

    // The Slipstream synchronizer exposes no coroutine scope of its own; collectors and the
    // transactions provider run on this scope, cancelled together with the synchronizer in stop()
    private val adapterScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _adapterStateUpdatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _lastBlockUpdatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    private val _balanceUpdatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    // A mnemonic account syncs and spends; a viewing-key account only syncs.
    private val seed: ByteArray? = when (val type = wallet.account.type) {
        is AccountType.Mnemonic -> type.seed
        is AccountType.ZcashViewingKey -> null
        else -> throw UnsupportedAccountException()
    }
    private val viewingKey = wallet.account.type as? AccountType.ZcashViewingKey

    private val zcashAccount: Account

    override val receiveAddress: String

    override val receiveAddressTransparent: String?

    private val postQuantumReceiver: ZcashPostQuantumReceiver

    override val isMainNet: Boolean = true

    private var currentSyncProgress: Float = 0f
    private var lastProcessorError: Throwable? = null

    private var syncState: AdapterState = AdapterState.Syncing()
        set(value) {
            if (value != field) {
                field = value
                _adapterStateUpdatedFlow.tryEmit(Unit)
            }
        }

    override val debugInfo: String
        get() = ""

    override val balanceState: AdapterState
        get() = syncState

    override val balanceStateUpdatedFlow: Flow<Unit>
        get() = _adapterStateUpdatedFlow

    override var balanceData: BalanceData? = null

    private var accountBalance: AccountBalance? = null

    // Transactions the wallet sent: transfers, migrations and shieldings. Incoming ones do not
    // count, so funds arriving while a shielding confirms do not end it early.
    @Volatile
    private var ownTransactions: List<ZcashOwnTransaction> = emptyList()

    // A shielding just broadcast, until the transaction list has it. In between the form must
    // not offer Shield again: its transparent inputs are spent already.
    @Volatile
    private var sentShieldingTxId: String? = null

    /**
     * The balance send and swap forms offer and the step an amount above what is spendable
     * needs, or null until the balance is loaded.
     */
    @Volatile
    var shieldBalance: ZcashShieldBalance? = null
        private set

    /**
     * Orchard-pool balance that must be migrated to the Ironwood pool, or null while
     * the network has not reached NU6.3 activation or there is nothing to migrate.
     */
    val ironwoodMigrationRequiredBalance: BigDecimal?
        get() {
            // Only report when fully synced: mid-sync the Orchard balance is provisional
            // (notes spent in not-yet-scanned blocks still count), so the migration
            // alerts would show with a wrong amount
            if (syncState != AdapterState.Synced) return null
            if (seed == null) return null
            val tip = synchronizer.latestHeight?.value ?: return null
            if (tip < ironwoodActivationHeight) return null
            val orchard = accountBalance?.orchard ?: return null
            // Spendable balance only, matching what proposeIronwoodMigration can sweep:
            // the all-or-nothing proposal fails while any Orchard note is still pending,
            // and showing pending funds here would advertise an amount the confirmation
            // screen cannot migrate
            if (orchard.available.value <= 0) return null
            return orchard.available.convertZatoshiToZec(decimalCount)
        }

    val statusInfo: Map<String, Any>
        get() {
            val statusInfo = LinkedHashMap<String, Any>()
            statusInfo["Last Block Info"] = lastBlockInfo ?: ""
            statusInfo["Sync State"] = syncState
            statusInfo["Birthday Height"] = accountBirthday ?: 0
            statusInfo["Fully Scanned Height"] = synchronizer.fullyScannedHeight.value?.value ?: ""
            accountBalance?.let { statusInfo["Post-Quantum Balance"] = it.tpq.statusText() }
            return statusInfo
        }

    override val balanceUpdatedFlow: Flow<Unit>
        get() = _balanceUpdatedFlow

    override val explorerTitle: String
        get() = "blockchair.com"

    override val transactionsState: AdapterState
        get() = syncState

    override val transactionsStateUpdatedFlow: Flow<Unit>
        get() = _adapterStateUpdatedFlow

    override val lastBlockInfo: LastBlockInfo?
        get() = synchronizer.latestHeight?.value?.toInt()?.let { LastBlockInfo(it) }

    override val lastBlockUpdatedFlow: Flow<Unit>
        get() = _lastBlockUpdatedFlow

    init {
        val walletInitMode = if (existingWallet) {
            WalletInitMode.ExistingWallet
        } else when (wallet.account.origin) {
            AccountOrigin.Created -> WalletInitMode.NewWallet
            AccountOrigin.Restored -> WalletInitMode.RestoreWallet
        }

        val birthday = when (wallet.account.origin) {
            AccountOrigin.Created -> runBlocking {
                BlockHeight.ofLatestCheckpoint(context, network)
            }

            // A viewing-key account stores the height entered when it was added next to the
            // key, so backups authenticate it, as a Monero watch account does. The plain-text
            // restore settings are only for seed accounts.
            AccountOrigin.Restored -> (viewingKey?.birthdayHeight ?: restoreSettings.birthdayHeight)
                ?.let { height ->
                    max(network.saplingActivationHeight.value, height)
                }
                ?.let {
                    BlockHeight.new(it)
                }
        }

        accountBirthday = birthday?.value

        synchronizer = runBlocking {
            SlipstreamSynchronizer.new(
                alias = getValidAliasFromAccountId(wallet.account.id),
                birthday = birthday,
                context = context,
                lightWalletEndpoint = lightWalletEndpoint,
                // Slipstream creates accounts only from a seed; a viewing-key wallet opens
                // without one and gets its account through importAccountByUfvk below.
                setup = seed?.let {
                    AccountCreateSetup(accountName = wallet.account.name, keySource = null, seed = FirstClassByteArray(it))
                },
                walletInitMode = if (seed == null) WalletInitMode.ExistingWallet else walletInitMode,
                zcashNetwork = network,
                isTorEnabled = localStorage.torEnabled,
                isExchangeRateEnabled = false
            )
        }

        zcashAccount = runBlocking {
            try {
                if (viewingKey != null) {
                    viewOnlyAccount(synchronizer, viewingKey, wallet.account.name, birthday)
                } else {
                    awaitFirstAccount(synchronizer)
                }
            } catch (e: Throwable) {
                // Without close() the Slipstream InstanceGuard keeps holding this alias and
                // every retry of adapter creation would fail on the single-instance check
                synchronizer.close()
                throw e
            }
        }
        // The wallet's standing address (quick copy, swap destination): the SDK's default
        // unified address with all its receivers. The receive screen hands out a fresh
        // Orchard-only one instead, see getFreshReceiveAddress.
        receiveAddress = runBlocking { synchronizer.getUnifiedAddress(zcashAccount) }
        postQuantumReceiver = ZcashPostQuantumReceiver(synchronizer, zcashAccount, isSeedWallet = seed != null) {
            syncState == AdapterState.Synced
        }
        // A viewing key may leave out the transparent component, and then has no transparent address.
        receiveAddressTransparent = runBlocking {
            try {
                synchronizer.getTransparentAddress(zcashAccount)
            } catch (e: Exception) {
                if (viewingKey == null || e is CancellationException) throw e
                null
            }
        }
        val blockTimeResolver = ZcashBlockTimeResolver.forEndpoint(appContext, lightWalletEndpoint, network) {
            localStorage.torEnabled
        }
        transactionsProvider = ZcashTransactionsProvider(
            accountUuid = zcashAccount.accountUuid,
            scope = adapterScope,
            synchronizer = synchronizer,
            isMigrationTransaction = { txHash ->
                // Migration txids recorded at broadcast; match both hash orientations since
                // TransferResult.Success txid endianness is not guaranteed
                val migrationTxIds = localStorage.zcashMigrationTransactionIds
                migrationTxIds.contains(txHash.toRawHexString()) || migrationTxIds.contains(txHash.toReversedHex())
            },
            blockTime = blockTimeResolver::blockTime,
        )
        synchronizer.onCriticalErrorHandler = { error ->
            Log.e("ZcashAdapter", "Critical error", error)
            true
        }
        synchronizer.onSetupErrorHandler = { error ->
            Log.e("ZcashAdapter", "Setup error", error)
            true
        }


        synchronizer.onProcessorErrorHandler = ::onProcessorError
        synchronizer.onProcessorErrorResolved = {
            synchronized(syncStateLock) { lastProcessorError = null }
            Log.e("ZcashAdapter", "Processor error resolved")
        }
        synchronizer.onChainErrorHandler = ::onChainError

    }

    override fun start() {
        subscribe(synchronizer)
        if (!existingWallet) {
            localStorage.zcashAccountIds += wallet.account.id
        }
    }

    override fun stop() {
        adapterScope.cancel()
        synchronizer.close()
    }

    override fun refresh() {
    }

    override suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
    ): List<TransactionRecord> {
        val fromParams = from?.let {
            val transactionHash = it.transactionHash.fromHex().reversedArray()
            Triple(transactionHash, it.timestamp, it.transactionIndex)
        }
        return transactionsProvider.getTransactions(fromParams, transactionType, address, limit)
            .map { getTransactionRecord(it) }
    }

    override fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Flow<List<TransactionRecord>> {
        return transactionsProvider.getNewTransactionsFlow(transactionType, address)
            .map { transactions ->
                transactions.map { getTransactionRecord(it) }
            }
    }

    override fun getTransactionUrl(transactionHash: String): String =
        "https://blockchair.com/zcash/transaction/$transactionHash"

    override val availableBalance: BigDecimal
        get() = balanceData?.available ?: BigDecimal.ZERO

    override suspend fun validate(address: String): ZCashAddressType {
        if (ZcashPostQuantumAddress.isOwn(address, receiveAddress, postQuantumReceiver.knownAddress)) {
            throw ZcashError.SendToSelfNotAllowed
        }
        val recipient = synchronizer.validateAddress(address)
        recipient.checkSaplingDeposit(synchronizer.latestHeight?.value)
        return when (recipient) {
            is AddressType.Invalid -> throw ZcashError.InvalidAddress
            is AddressType.Transparent -> ZCashAddressType.Transparent
            is AddressType.Shielded -> ZCashAddressType.Shielded
            is AddressType.Tex -> ZCashAddressType.Transparent
            // A unified address whose only receiver is post-quantum is paid through a
            // transparent output, which carries no memo.
            AddressType.Unified ->
                if (synchronizer.canReceiveMemo(address)) ZCashAddressType.Unified else ZCashAddressType.Transparent
        }
    }

    // ZIP 219, see saplingDepositsClosedFor. The address check tells the user early about a
    // Sapling address; the check of the proposal, which every payment takes, also catches a
    // unified address the SDK would pay through its Sapling receiver.
    private suspend fun checkSaplingDeposit(address: String) =
        synchronizer.validateAddress(address).checkSaplingDeposit(synchronizer.latestHeight?.value)

    /**
     * Gets a fresh unified address with an Orchard receiver only: NU8 closes Sapling deposits
     * (ZIP 219), so a new address carries no Sapling receiver a sender could be steered to.
     * Falls back to the wallet's standing address, which has all receivers, if generation fails.
     */
    override suspend fun getFreshReceiveAddress(): String {
        // A new address stored while the engine is in a sync pass fails that pass, which shows
        // as a sync error until the engine restarts it. The standing address is just as valid.
        if (syncState != AdapterState.Synced) return receiveAddress
        return try {
            synchronizer.getCustomUnifiedAddress(zcashAccount, UnifiedAddressRequest.Orchard)
        } catch (_: Exception) {
            receiveAddress
        }
    }

    /**
     * A fresh unified address with Sapling and Orchard receivers only, for a refund target or a
     * route memo that must name no transparent receiver. Unlike [getFreshReceiveAddress] there
     * is no fallback: the default unified address carries a transparent receiver, so an error
     * is the only honest answer. The SDK stores the address in the wallet database, which fails
     * a sync pass in progress, so the call is refused until the wallet is synced; callers keep
     * the address for the whole operation instead of asking again.
     */
    suspend fun shieldedUnifiedAddress(): String {
        if (syncState != AdapterState.Synced) {
            throw IllegalStateException("Wait for the wallet to finish syncing")
        }
        return synchronizer.getCustomUnifiedAddress(zcashAccount, UnifiedAddressRequest.shielded)
    }

    /**
     * Generates and returns an ephemeral transparent address for one-time use.
     * Used for receiving swaps from decentralized exchanges or other single-use scenarios.
     * Falls back to the standard transparent address if ephemeral address generation fails.
     */
    override suspend fun getFreshReceiveAddressTransparent(): String? {
        //TODO transparent address rotation is disabled for now
        return receiveAddressTransparent
//        return try {
//            synchronizer.getSingleUseTransparentAddress(zcashAccount.accountUuid).address
//        } catch (e: Exception) {
//            receiveAddressTransparent
//        }
    }

    /** Whether the receive screen offers the wallet's post-quantum address. */
    suspend fun isPostQuantumAddressOffered(): Boolean = postQuantumReceiver.isOffered()

    override suspend fun getPostQuantumReceiveAddress(): String? = postQuantumReceiver.address()

    /**
     * Proposes an immediate full-balance Orchard -> Ironwood migration and returns the
     * net migrated amount plus the implied fee (Orchard total minus migrated amount).
     * The proposed schedule is retained for the subsequent execution step.
     */
    /**
     * Proposes the Orchard -> Ironwood migration through the SDK: a single all-or-nothing
     * transaction sweeping the account's entire Orchard balance to its own internal
     * receiver, with the fee computed so nothing is left in Orchard. The proposal is
     * retained for [executeIronwoodMigration].
     */
    suspend fun proposeIronwoodMigration(): IronwoodMigrationProposal {
        val orchard = accountBalance?.orchard ?: throw IllegalStateException("Orchard balance is not loaded yet")
        val availableZatoshi = orchard.available.value
        if (availableZatoshi <= 0) {
            throw IllegalStateException("No spendable Orchard balance yet, wait for the wallet to finish syncing")
        }

        val proposal = synchronizer.proposeOrchardToIronwoodMigration(zcashAccount)
        migrationProposal = proposal

        val feeZatoshi = proposal.totalFeeRequired().value
        return IronwoodMigrationProposal(
            amount = Zatoshi((availableZatoshi - feeZatoshi).coerceAtLeast(0)).convertZatoshiToZec(decimalCount),
            fee = Zatoshi(feeZatoshi).convertZatoshiToZec(decimalCount)
        )
    }

    data class IronwoodMigrationProposal(
        val amount: BigDecimal,
        val fee: BigDecimal
    )

    /**
     * Signs and broadcasts the self-transfer proposal retained by [proposeIronwoodMigration]
     * through the ordinary send path, records every submitted txid for transaction-history
     * labeling, and returns the first one.
     */
    suspend fun executeIronwoodMigration(): String {
        val proposal = migrationProposal ?: throw IllegalStateException("Migration was not proposed")

        val txHashes = send(proposal)
        val txHash = txHashes.firstOrNull() ?: throw IllegalStateException("Migration send returned no transaction id")

        migrationProposal = null
        localStorage.zcashMigrationTransactionIds += txHashes.map { it.lowercase() }
        return txHash
    }

    suspend fun sendShieldProposal() {
        val shieldProposal = shieldProposal() ?: throw IllegalStateException("Couldn't create shield proposal")
        val txIds = send(shieldProposal)
        sentShieldingTxId = txIds.firstOrNull()
        refreshShieldBalance()
    }

    suspend fun shieldTransactionFee(): BigDecimal? =
        shieldProposal()?.totalFeeRequired()?.convertZatoshiToZec(decimalCount)

    private suspend fun shieldProposal(): Proposal? = synchronizer.proposeShielding(
        account = zcashAccount,
        shieldingThreshold = minimalShieldThreshold.convertZecToZatoshi(),
        memo = ""
    )

    override suspend fun proposeTransfer(amount: BigDecimal, address: String, memo: String): Proposal {
        return transferProposal(amount, address, memo)
    }

    override suspend fun fee(amount: BigDecimal, address: String, memo: String): BigDecimal {
        return transferProposal(amount, address, memo).totalFeeRequired().convertZatoshiToZec(decimalCount)
    }

    private suspend fun transferProposal(
        amount: BigDecimal,
        address: String,
        memo: String
    ): Proposal {
        checkSaplingDeposit(address)
        return synchronizer.proposeTransfer(
            account = zcashAccount,
            recipient = address,
            amount = amount.convertZecToZatoshi(),
            memo = memo
        ).checkedForSaplingDeposit(synchronizer.latestHeight?.value)
    }

    private suspend fun send(proposal: Proposal): List<String> {
        val seed = seed ?: throw IllegalStateException("A Zcash viewing key cannot spend")

        try {
            // The SDK derives the keys it signs with from the seed. A copy, so nothing the SDK
            // does to its array reaches ours; never logged: the wrapper prints its bytes.
            val create = suspend {
                synchronizer.broadcaster.createProposedTransactions(proposal, zcashAccount, FirstClassByteArray(seed.copyOf()))
            }
            val result = ZcashSendFlow(
                create = create,
                hashOf = CreatedTransaction::txIdString,
                submit = ::submit,
                ownServer = { lightWalletEndpoint },
                otherServersThatAnswer = otherEndpointsThatAnswer,
            ).run()
            return when (result) {
                is ZcashSendResult.Sent -> result.transactionHashes
                is ZcashSendResult.NotSent -> throw ZcashSubmitException(result.message, grpcError = false)
                is ZcashSendResult.Unknown ->
                    throw ZcashSubmitException(result.message, grpcError = true, transactionHash = result.transactionHash)
                is ZcashSendResult.PartlySent ->
                    throw ZcashSubmitException(result.message, grpcError = false, partlySent = true)
            }
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("Invalid proposal: ${e.message}", e)
        } catch (e: Exception) {
            throw RuntimeException("Unexpected error while sending Zcash: ${e.message}", e)
        }
    }

    // Hands a transaction the wallet built and stored to one server. A server that cannot be
    // reached at all gave no answer either.
    private suspend fun submit(transaction: CreatedTransaction, endpoint: LightWalletEndpoint): Submission =
        try {
            synchronizer.broadcaster.submit(transaction, endpoint).toSubmission()
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Exception) {
            Timber.w(expected, "Zcash submission to %s failed", endpoint.host)
            Submission.Unanswered("Transaction submission failed. TxId: ${transaction.txIdString()}, ${expected.message}")
        }

    suspend fun createProposal(outputs: List<TransferOutput>): Proposal {
        outputs.forEach { checkSaplingDeposit(it.address) }
        val paymentUri = zcashPaymentUri(outputs)
        return synchronizer.proposeFulfillingPaymentUri(
            zcashAccount,
            paymentUri,
        ).checkedForSaplingDeposit(synchronizer.latestHeight?.value)
    }

    override suspend fun sendProposal(proposal: Proposal): String? {
        return send(proposal).firstOrNull()
    }

    data class TransferOutput(
        val amount: BigDecimal,
        val address: String,
        val memo: String = ""
    )

    // Subscribe to a synchronizer on the adapter scope and begin responding to events
    private fun subscribe(synchronizer: Synchronizer) {
        // Note: If any of these callback functions directly touch the UI, then the scope used here
        //       should not live longer than that UI or else the context and view tree will be
        //       invalid and lead to crashes. adapterScope is cancelled in stop(), together with
        //       the synchronizer itself.
        val scope = adapterScope
        scope.launch {
            synchronizer.allTransactions
                // On a fresh restore Slipstream falls back to the scanned height in a wallet
                // database that its deferred preparation may not have opened yet, and throws.
                .retryWhen { cause, attempt ->
                    Log.w("ZcashAdapter", "Transactions flow failed, retrying", cause)
                    delay(min(1_000L shl attempt.coerceAtMost(5).toInt(), 30_000L))
                    true
                }
                .collect { transactions ->
                    transactionsProvider.onTransactions(transactions)
                    onTransactions(transactions)
                }
        }
        scope.launch {
            synchronizer.status.collect(::onStatus)
        }
        scope.launch {
            synchronizer.progress.collect(::onDownloadProgress)
        }
        scope.launch {
            synchronizer.walletBalances.mapNotNull { it?.get(zcashAccount.accountUuid) }.collect(::onBalance)
        }
        scope.launch {
            synchronizer.processorInfo.collect(::onProcessorInfo)
        }
        scope.launch {
            // Slipstream defers preparation to a background job, so its failures never reach
            // onSetupErrorHandler; they are latched on this StateFlow instead
            synchronizer.setupError.filterNotNull().collect { error ->
                Log.e("ZcashAdapter", "Deferred setup error", error)
                onProcessorError(error)
            }
        }
    }

    private fun onProcessorError(error: Throwable?): Boolean {
        Log.e("ZcashAdapter", "Processor error", error)
        // Under the lock so a concurrent STOPPED status publishes this error rather than
        // racing past it to the generic fallback message.
        synchronized(syncStateLock) {
            lastProcessorError = error
            ZcashSyncState.fromProcessorError(syncState, error)?.let { syncState = it }
        }
        return true
    }

    private fun onChainError(errorHeight: BlockHeight, rewindHeight: BlockHeight) {

        Log.e("ZcashAdapter", "Chain error errorHeight = $errorHeight, rewindHeight = $rewindHeight")
    }

    // Status and progress collectors run on separate coroutines; the lock keeps their
    // check-then-write on syncState atomic (see ZcashSyncState for why ordering matters).
    private val syncStateLock = Any()

    @Volatile
    private var lastStatus: Synchronizer.Status? = null

    private fun onStatus(status: Synchronizer.Status) {
        synchronized(syncStateLock) {
            lastStatus = status
            if (status == Synchronizer.Status.SYNCED) lastProcessorError = null
            syncState = ZcashSyncState.fromStatus(status, lastProcessorError, syncState, blocksBehind())
        }
    }

    // A wallet kept synced while it catches up shows syncing once it falls further behind;
    // the status itself does not change for that.
    private fun refreshCatchUp() {
        synchronized(syncStateLock) {
            if (lastStatus != Synchronizer.Status.SYNCING || syncState != AdapterState.Synced) return
            if (!ZcashSyncState.isCatchingUp(syncState, blocksBehind())) syncState = AdapterState.Syncing()
        }
    }

    private fun blocksBehind(): Long? {
        val network = synchronizer.networkHeight.value?.value ?: return null
        val scanned = synchronizer.fullyScannedHeight.value?.value ?: return null
        return (network - scanned).coerceAtLeast(0)
    }

    private fun onDownloadProgress(progress: PercentDecimal) {
        currentSyncProgress = progress.decimal
        val blocksRemaining = calculateBlocksRemaining()
        val progressPercent = progress.toPercentage().coerceIn(0, 100)

        synchronized(syncStateLock) {
            ZcashSyncState.fromProgress(syncState, progressPercent, blocksRemaining)?.let {
                syncState = it
            }
        }
    }

    @Suppress("UNUSED_PARAMETER")
    private fun onProcessorInfo(processorInfo: CompactBlockProcessor.ProcessorInfo) {
        _lastBlockUpdatedFlow.tryEmit(Unit)
        refreshCatchUp()
        // Confirmations and expiry move with the chain tip alone.
        refreshShieldBalance()
    }

    private fun calculateBlocksRemaining(): Long? {
        val birthday = accountBirthday ?: return null
        val latestHeight = synchronizer.latestHeight?.value ?: return null
        val totalBlocks = latestHeight - birthday
        if (totalBlocks <= 0 || currentSyncProgress <= 0f) return null

        return max(1L, (totalBlocks * (1 - currentSyncProgress)).toLong())
    }

    private fun onBalance(balance: AccountBalance) {
        accountBalance = balance
        // Confirmed funds at the post-quantum address are spent like shielded ones, by a
        // send, a swap or a payment, so they count as available. They are public and cannot
        // be shielded, which keeps them out of unshielded.
        val balanceAvailable = (balance.available + balance.tpq.spendable).convertZatoshiToZec(decimalCount)
        // Post-quantum coins still confirming wait like any other incoming funds.
        val balancePending = (balance.pending + balance.tpq.pending).convertZatoshiToZec(decimalCount)
        val balanceUnshielded = balance.unshielded.convertZatoshiToZec(decimalCount)

        balanceData = BalanceData(
            available = balanceAvailable,
            pending = balancePending,
            unshielded = balanceUnshielded,
        )

        refreshShieldBalance()
        _balanceUpdatedFlow.tryEmit(Unit)
    }

    private fun onTransactions(transactions: List<TransactionOverview>) {
        ownTransactions = transactions
            .filter { it.isSentTransaction || it.isShielding }
            .map {
                ZcashOwnTransaction(
                    txId = it.txId.txIdString(),
                    isShielding = it.isShielding,
                    minedHeight = it.minedHeight?.value,
                    expiryHeight = it.expiryHeight?.value,
                    timestamp = it.blockTimeEpochSeconds ?: 0,
                    received = it.totalReceived.convertZatoshiToZec(decimalCount),
                    // Kept, not dropped: a shielding just sent is waited on until the list has it.
                    expired = it.transactionState == TransactionState.Expired,
                )
            }
        refreshShieldBalance()
    }

    @Synchronized
    private fun refreshShieldBalance() {
        val balance = accountBalance ?: return
        // Shielded funds only: post-quantum coins are neither shielded nor shieldable.
        val available = balance.available.convertZatoshiToZec(decimalCount)
        val pending = balance.pending.convertZatoshiToZec(decimalCount)
        val tip = synchronizer.latestHeight?.value ?: 0L
        val own = ownTransactions

        val sentTxId = sentShieldingTxId
        val sentPending = sentTxId != null && own.none { it.txId == sentTxId }
        if (sentTxId != null && !sentPending) sentShieldingTxId = null

        // The wait ends once the newest own transaction is not a shielding in flight: a later
        // send spends past it.
        val latestOwn = ZcashOwnTransaction.latest(own, tip)
        val shielding = sentPending ||
            (latestOwn?.isShielding == true && ZcashShieldBalance.isShieldingInFlight(latestOwn.minedHeight, tip))
        // Held from the newest shielding regardless of later transactions: a send right after
        // it does not make its output spendable any sooner.
        val heldOutput = ZcashOwnTransaction.latest(own.filter { it.isShielding }, tip)
            ?.takeIf { ZcashShieldBalance.isHeld(it.minedHeight, tip) }
            ?.received
            ?: BigDecimal.ZERO

        val updated = ZcashShieldBalance(
            available = available,
            full = available + pending,
            transparent = balance.unshielded.convertZatoshiToZec(decimalCount),
            threshold = minimalShieldThreshold,
            shielding = shielding,
            heldOutput = heldOutput,
            postQuantum = balance.tpq.spendable.convertZatoshiToZec(decimalCount),
        )
        if (updated != shieldBalance) {
            shieldBalance = updated
            _balanceUpdatedFlow.tryEmit(Unit)
        }
    }

    private fun getTransactionRecord(transaction: ZcashTransaction): TransactionRecord {
        val transactionHashHex = transaction.transactionHash.toReversedHex()

        return when {
            transaction.shieldDirection != null -> {
                ZcashShieldingTransactionRecord(
                    token = wallet.token,
                    uid = transactionHashHex,
                    transactionHash = transactionHashHex,
                    transactionIndex = transaction.transactionIndex,
                    blockHeight = transaction.minedHeight?.toInt(),
                    confirmationsThreshold = confirmationsThreshold,
                    timestamp = transaction.timestamp,
                    fee = transaction.feePaid?.convertZatoshiToZec(decimalCount),
                    failed = transaction.failed,
                    lockInfo = null,
                    conflictingHash = null,
                    showRawTransaction = false,
                    amount = transaction.value.convertZatoshiToZec(decimalCount),
                    direction = ZcashShieldingTransactionRecord.Direction.from(transaction.shieldDirection),
                    memo = transaction.memo,
                    source = wallet.transactionSource
                )
            }

            transaction.isIncoming -> {
                BitcoinIncomingTransactionRecord(
                    token = wallet.token,
                    uid = transactionHashHex,
                    transactionHash = transactionHashHex,
                    transactionIndex = transaction.transactionIndex,
                    blockHeight = transaction.minedHeight?.toInt(),
                    confirmationsThreshold = confirmationsThreshold,
                    timestamp = transaction.timestamp,
                    fee = transaction.feePaid.convertZatoshiToZec(decimalCount),
                    failed = transaction.failed,
                    lockInfo = null,
                    conflictingHash = null,
                    showRawTransaction = false,
                    amount = transaction.value.convertZatoshiToZec(decimalCount),
                    from = null,
                    memo = transaction.memo,
                    source = wallet.transactionSource
                )
            }

            else -> {
                BitcoinOutgoingTransactionRecord(
                    token = wallet.token,
                    uid = transactionHashHex,
                    transactionHash = transactionHashHex,
                    transactionIndex = transaction.transactionIndex,
                    blockHeight = transaction.minedHeight?.toInt(),
                    confirmationsThreshold = confirmationsThreshold,
                    timestamp = transaction.timestamp,
                    fee = transaction.feePaid.convertZatoshiToZec(decimalCount),
                    failed = transaction.failed,
                    lockInfo = null,
                    conflictingHash = null,
                    showRawTransaction = false,
                    amount = transaction.value.convertZatoshiToZec(decimalCount).negate(),
                    to = transaction.recipientAddress,
                    sentToSelf = transaction.sentToSelf,
                    memo = transaction.memo,
                    source = wallet.transactionSource,
                    replaceable = false
                )
            }
        }
    }

    enum class ZCashAddressType {
        Shielded, Transparent, Unified
    }

    /**
     * A transaction the wallet built was not taken. [grpcError]: no server the wallet may use
     * answered, so whether one received it is not known; the wallet keeps the transaction
     * and submits it again by itself until it expires. Otherwise a server answered and
     * refused it.
     */
    class ZcashSubmitException(
        message: String,
        val grpcError: Boolean,
        // the id of the transaction that was not taken, when the send names one
        val transactionHash: String? = null,
        // an earlier transaction of the transfer was taken before this one was refused
        val partlySent: Boolean = false,
    ) : IllegalStateException(message)

    sealed class ZcashError : Exception() {
        object InvalidAddress : ZcashError()
        object SendToSelfNotAllowed : ZcashError()

        /** The recipient can be paid only into the Sapling pool, which NU8 closed to deposits. */
        object SaplingDepositsClosed : ZcashError() {
            override val message: String
                get() = Translator.getString(R.string.Send_Address_Error_ZcashSaplingDepositsClosed)
        }
    }

    companion object {
        val minimalShieldThreshold = BigDecimal("0.0004") // minimal transparent balance to shielding

        private const val ACCOUNT_WAIT_TIMEOUT_MS = 120_000L

        private const val ALIAS_PREFIX = "zcash_"

        private fun getValidAliasFromAccountId(accountId: String): String {
            return ALIAS_PREFIX + accountId.replace("-", "_")
        }

        fun clear(accountId: String) {
            runBlocking {
                val alias = getValidAliasFromAccountId(accountId)
                SlipstreamSynchronizer.erase(App.instance, ZcashNetwork.Mainnet, alias)
                // Accounts created before the Slipstream migration still have a classic-engine database
                Synchronizer.erase(App.instance, ZcashNetwork.Mainnet, alias)
            }
        }

        suspend fun getTransparentAddress(account: WalletAccount, lightWalletEndpoint: LightWalletEndpoint): String =
            withTemporarySynchronizer(account, lightWalletEndpoint) { synchronizer ->
                synchronizer.getTransparentAddress(awaitFirstAccount(synchronizer))
            }

        suspend fun getUnifiedAddress(account: WalletAccount, lightWalletEndpoint: LightWalletEndpoint): String =
            withTemporarySynchronizer(account, lightWalletEndpoint) { synchronizer ->
                synchronizer.getUnifiedAddress(awaitFirstAccount(synchronizer))
            }

        /**
         * The Slipstream synchronizer's new() returns before its background preparation has
         * created the wallet database and account, so on a fresh wallet getAccounts() is
         * legitimately empty for a while. accountsFlow emits a non-null list only once
         * accounts exist or account creation is no longer pending; a preparation failure
         * completes the flow, which is surfaced through setupError.
         */
        private suspend fun awaitFirstAccount(synchronizer: Synchronizer): Account {
            // A preparation failure completes accountsFlow (surfaced through setupError), so
            // the timeout only guards against a pathological stall of the preparation job.
            // Generous on purpose: on first launch after the engine switch this wait also
            // covers Slipstream's grafting migrations over a large existing wallet database.
            val accounts = withTimeoutOrNull(ACCOUNT_WAIT_TIMEOUT_MS) {
                synchronizer.accountsFlow.filterNotNull().firstOrNull { it.isNotEmpty() }
            }
            return accounts?.first()
                ?: throw (synchronizer.setupError.value
                    ?: IllegalStateException("Zcash wallet preparation failed or timed out without accounts"))
        }

        /**
         * The wallet's view-only account, imported from the viewing key the first time the
         * wallet opens. With no seed Slipstream starts on an empty account list, so the
         * import is what gives the engine an account to scan.
         */
        private suspend fun viewOnlyAccount(
            synchronizer: Synchronizer,
            viewingKey: AccountType.ZcashViewingKey,
            accountName: String,
            birthday: BlockHeight?,
        ): Account {
            synchronizer.getAccounts().firstOrNull()?.let { return it }

            return synchronizer.importAccountByUfvk(
                AccountImportSetup(
                    accountName = accountName,
                    keySource = null,
                    purpose = AccountPurpose.ViewOnly,
                    ufvk = UnifiedFullViewingKey(viewingKey.ufvk),
                    birthday = birthday,
                )
            )
        }

        private suspend fun <T> withTemporarySynchronizer(
            account: WalletAccount,
            lightWalletEndpoint: LightWalletEndpoint,
            block: suspend (Synchronizer) -> T,
        ): T {
            val seed = (account.type as? AccountType.Mnemonic)?.seed
                ?: throw IllegalArgumentException("Unsupported account type for Zcash")

            val alias = getValidAliasFromAccountId(account.id)
            val network = ZcashNetwork.Mainnet
            val context = App.instance
            val existingWallet = App.localStorage.zcashAccountIds.contains(account.id)
            val restoreSettings = App.restoreSettingsManager.settings(account, BlockchainType.Zcash)

            val walletInitMode = if (existingWallet) {
                WalletInitMode.ExistingWallet
            } else when (account.origin) {
                AccountOrigin.Created -> WalletInitMode.NewWallet
                AccountOrigin.Restored -> WalletInitMode.RestoreWallet
            }

            val birthday = when (account.origin) {
                AccountOrigin.Created -> {
                    BlockHeight.ofLatestCheckpoint(context, network)
                }

                AccountOrigin.Restored -> restoreSettings.birthdayHeight
                    ?.let { height ->
                        max(network.saplingActivationHeight.value, height)
                    }
                    ?.let {
                        BlockHeight.new(it)
                    }
            }

            val synchronizer = SlipstreamSynchronizer.new(
                alias = alias,
                birthday = birthday,
                context = context,
                lightWalletEndpoint = lightWalletEndpoint,
                setup = AccountCreateSetup(
                    accountName = account.name,
                    keySource = null,
                    seed = FirstClassByteArray(seed)
                ),
                walletInitMode = walletInitMode,
                zcashNetwork = network,
                isTorEnabled = App.localStorage.torEnabled,
                isExchangeRateEnabled = false
            )

            return synchronizer.use { synchronizer ->
                block(synchronizer)
            }
        }

        suspend fun estimateBirthdayHeight(context: Context, date: Date): Long {
            val blockHeight = SdkSynchronizer.estimateBirthdayHeight(
                context = context,
                date = Instant.fromEpochMilliseconds(date.time),
                network = ZcashNetwork.Mainnet
            )
            return blockHeight.value
        }

        suspend fun estimateBirthdayDate(context: Context, height: Long) = try {
            val instant = SdkSynchronizer.estimateBirthdayDate(
                context = context,
                height = BlockHeight.new(height),
                network = ZcashNetwork.Mainnet
            )

            Date(instant.toEpochMilliseconds())
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }
}

val AccountBalance.available: Zatoshi
    get() = this.sapling.available + this.orchard.available + this.ironwood.available

val AccountBalance.pending: Zatoshi
    get() = this.sapling.pending + this.orchard.pending + this.ironwood.pending

private fun TPQBalance.statusText(): String =
    "${spendable.convertZatoshiToZec()} spendable, ${pending.convertZatoshiToZec()} pending"
