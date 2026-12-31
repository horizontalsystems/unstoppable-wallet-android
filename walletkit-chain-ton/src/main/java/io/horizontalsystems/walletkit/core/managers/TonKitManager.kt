package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BackgroundManager
import io.horizontalsystems.walletkit.core.BackgroundManagerState
import io.horizontalsystems.walletkit.core.UnsupportedAccountException
import io.horizontalsystems.walletkit.core.adapters.TonTransactionRecord
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.core.signing.AccountSigningKeys
import io.horizontalsystems.walletkit.core.signing.SigningContext
import io.horizontalsystems.walletkit.core.signing.SigningKey
import io.horizontalsystems.walletkit.core.signing.TonSignerAdapter
import io.horizontalsystems.walletkit.core.signing.tonSigningKey
import io.horizontalsystems.walletkit.core.stats.StatSection
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoViewItem
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoViewItem.Status
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoViewItem.Value
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionViewItemFactoryHelper
import io.horizontalsystems.walletkit.modules.transactions.TransactionStatus
import io.horizontalsystems.walletkit.modules.transactions.TransactionViewItem
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.tonkit.core.TonKit
import io.horizontalsystems.tonkit.core.TonWallet
import io.horizontalsystems.tonkit.models.Jetton
import io.horizontalsystems.tonkit.models.Network
import io.horizontalsystems.tonkit.models.SyncState
import io.horizontalsystems.tonkit.signer.ISigner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class TonKitManager(
    private val backgroundManager: BackgroundManager,
    private val signingKeys: AccountSigningKeys,
) {
    private val scope = CoroutineScope(Dispatchers.Default)
    private var job: Job? = null
    private val _kitStartedFlow = MutableStateFlow(false)
    val kitStartedFlow: StateFlow<Boolean> = _kitStartedFlow

    var tonKitWrapper: TonKitWrapper? = null
        private set(value) {
            field = value

            _kitStartedFlow.update { value != null }
        }

    private var useCount = 0
    var currentAccount: Account? = null
        private set

    val statusInfo: Map<String, Any>?
        get() = tonKitWrapper?.tonKit?.statusInfo()

    @Synchronized
    fun getTonKitWrapper(account: Account): TonKitWrapper {
        if (this.tonKitWrapper != null && currentAccount != account) {
            stop()
        }

        if (this.tonKitWrapper == null) {
            this.tonKitWrapper = createKitInstance(account)
            scope.launch {
                start()
            }
            useCount = 0
            currentAccount = account
        }

        useCount++
        return this.tonKitWrapper!!
    }

    fun getNonActiveTonKitWrapper(account: Account): TonKitWrapper = createKitInstance(account)

    // The kit gets only the public key or the address: it holds no private key, and each send is given a signer
    private fun createKitInstance(account: Account): TonKitWrapper {
        val signingKey = signingKey(account)
        val kit = TonKit.getInstance(
            tonWallet(account, signingKey),
            Network.MainNet,
            App.instance,
            account.id,
            App.appConfigProvider.tonApiKey,
        )

        return TonKitWrapper(kit, signingKey)
    }

    @Synchronized
    fun unlink(account: Account) {
        if (account == currentAccount) {
            useCount -= 1

            if (useCount < 1) {
                stop()
            }
        }
    }

    private fun stop() {
        tonKitWrapper?.tonKit?.stop()
        job?.cancel()
        tonKitWrapper = null
        currentAccount = null
    }

    private suspend fun start() {
        tonKitWrapper?.tonKit?.start()
        job = scope.launch {
            backgroundManager.stateFlow.collect { state ->
                if (state == BackgroundManagerState.EnterForeground) {
                    tonKitWrapper?.tonKit?.let { kit ->
                        delay(1000)
                        kit.refresh()
                    }
                }
            }
        }
    }

    fun getAddress(account: Account): String =
        tonWallet(account, signingKey(account)).address.toUserFriendly(false)

    /**
     * The signer of an account whose kit is not needed. [purpose] is what the user is asked to
     * approve. Throws for an account that cannot sign.
     */
    fun signer(account: Account, purpose: SigningContext.Purpose): ISigner =
        signingKey(account).toSigner(purpose)

    private fun signingKey(account: Account): SigningKey? =
        account.type.tonSigningKey()?.let { signingKeys.signingKey(account, it, BlockchainType.Ton.uid) }

    private fun tonWallet(account: Account, signingKey: SigningKey?): TonWallet {
        val accountType = account.type
        return when {
            signingKey != null -> TonWallet.PublicKey(signingKey.publicKey)
            accountType is AccountType.TonAddress -> TonWallet.WatchOnly(accountType.address)
            else -> throw UnsupportedAccountException()
        }
    }
}

class TonKitWrapper(val tonKit: TonKit, private val signingKey: SigningKey?) {
    /** Asked for each signature; it holds no key material. Throws for an account that cannot sign. */
    fun signer(): ISigner = signingKey.toSigner(SigningContext.Purpose.Transaction)
}

private fun SigningKey?.toSigner(purpose: SigningContext.Purpose): ISigner =
    this?.let { TonSignerAdapter(it, purpose) } ?: throw TonKit.WalletError.WatchOnly

fun TonKit.statusInfo() = buildMap {
    put("Sync State", syncStateFlow.value.toAdapterState())
    put("Event Sync State", eventSyncStateFlow.value.toAdapterState())
    put("Jetton Sync State", jettonSyncStateFlow.value.toAdapterState())
}

val Jetton.tokenType
    get() = TokenType.Jetton(address.toUserFriendly(true))

fun SyncState.toAdapterState(): AdapterState = when (this) {
    is SyncState.NotSynced -> AdapterState.NotSynced(error)
    is SyncState.Synced -> AdapterState.Synced
    is SyncState.Syncing -> AdapterState.Syncing()
}
