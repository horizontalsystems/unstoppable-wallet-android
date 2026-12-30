package io.horizontalsystems.walletkit.core.managers

import android.util.Log
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.nearkit.NearKit
import io.horizontalsystems.nearkit.NearWallet
import io.horizontalsystems.nearkit.network.Network
import io.horizontalsystems.nearkit.transaction.ISigner
import io.horizontalsystems.nearkit.transaction.Signer
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BackgroundManager
import io.horizontalsystems.walletkit.core.BackgroundManagerState
import io.horizontalsystems.walletkit.core.UnsupportedAccountException
import io.horizontalsystems.walletkit.core.signing.AccountSigningKeys
import io.horizontalsystems.walletkit.core.signing.NearSignerAdapter
import io.horizontalsystems.walletkit.core.signing.SigningContext
import io.horizontalsystems.walletkit.core.signing.SigningKey
import io.horizontalsystems.walletkit.core.signing.nearSigningKey
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One NearKit per active account, shared by every wallet of that account, refreshed on foreground. */
class NearKitManager(
    private val backgroundManager: BackgroundManager,
    private val rpcSourceManager: NearRpcSourceManager,
    private val restoreSettingsManager: RestoreSettingsManager,
    private val signingKeys: AccountSigningKeys,
) {
    private val scope = CoroutineScope(Dispatchers.Default)
    private var job: Job? = null
    private var sourceJob: Job? = null
    private val _kitStartedFlow = MutableStateFlow(false)
    val kitStartedFlow: StateFlow<Boolean> = _kitStartedFlow

    // Signals that the running kit was torn down because the user changed the RPC provider;
    // WalletManager reloads NEAR wallets on this, which rebuilds the adapters and the kit with
    // the newly selected source. tryEmit stays synchronous so it fires before
    // handleUpdateNetwork cancels the collector coroutine it runs in.
    private val _kitStoppedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val kitStoppedFlow: SharedFlow<Unit> = _kitStoppedFlow.asSharedFlow()

    var kitWrapper: NearKitWrapper? = null
        private set(value) {
            field = value
            _kitStartedFlow.update { value != null }
        }

    private var useCount = 0
    var currentAccount: Account? = null
        private set
    private var currentNearAccountId: String? = null

    val statusInfo: Map<String, Any>?
        get() = kitWrapper?.kit?.statusInfo()

    @Synchronized
    fun getKitWrapper(account: Account): NearKitWrapper {
        val nearAccountId = chosenNearAccountId(account)

        // The chosen NEAR account is a restore setting, not part of Account, so a change of it
        // alone must also replace the kit.
        if (this.kitWrapper != null && (currentAccount != account || currentNearAccountId != nearAccountId)) {
            stop()
        }

        if (this.kitWrapper == null) {
            this.kitWrapper = createKitInstance(account, nearAccountId)
            scope.launch {
                start()
            }
            useCount = 0
            currentAccount = account
            currentNearAccountId = nearAccountId
        }

        useCount++
        return this.kitWrapper!!
    }

    // The kit gets only the account id: it holds no key, and each send is given a signer
    private fun createKitInstance(account: Account, nearAccountId: String?): NearKitWrapper {
        val signingKey = signingKey(account)
        val kit = NearKit.getInstance(
            App.instance,
            nearWallet(account, nearAccountId) { signingKey },
            Network.MainNet,
            account.id,
            rpcUrls = rpcSourceManager.rpcUrls(),
            fastNearApiKey = App.appConfigProvider.fastNearApiKey,
        )
        return NearKitWrapper(kit, signingKey)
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

    @Synchronized
    private fun handleUpdateNetwork() {
        stop()
        _kitStoppedFlow.tryEmit(Unit)
    }

    private fun stop() {
        kitWrapper?.kit?.stop()
        job?.cancel()
        sourceJob?.cancel()
        kitWrapper = null
        currentAccount = null
        currentNearAccountId = null
    }

    private fun start() {
        kitWrapper?.kit?.start()
        // Both collectors share `scope`, which start() reuses after stop(): a throw in either
        // would cancel it for good and silently end lifecycle handling for every later kit.
        sourceJob = scope.launch {
            rpcSourceManager.rpcSourceUpdatedFlow.collect {
                try {
                    handleUpdateNetwork()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e(TAG, "rpc source update handling error: ${e.message}", e)
                }
            }
        }
        job = scope.launch {
            backgroundManager.stateFlow.collectLatest { state ->
                try {
                    when (state) {
                        BackgroundManagerState.EnterForeground -> {
                            kitWrapper?.kit?.let { kit ->
                                kit.resume()
                                delay(1000)
                                kit.refresh()
                            }
                        }
                        BackgroundManagerState.EnterBackground -> {
                            kitWrapper?.kit?.pause()
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e(TAG, "background state handling error: ${e.message}", e)
                }
            }
        }
    }

    fun getAddress(account: Account): String {
        val nearAccountId = chosenNearAccountId(account)
        return NearKit.accountId(nearWallet(account, nearAccountId) { signingKey(account) })
    }

    private fun signingKey(account: Account): SigningKey? =
        account.type.nearSigningKey()?.let { signingKeys.signingKey(account, it, BlockchainType.Near.uid) }

    /** The named account the user chose for the key, `null` for its implicit account. */
    private fun chosenNearAccountId(account: Account): String? {
        val accountType = account.type
        if (accountType !is AccountType.Mnemonic && accountType !is AccountType.NearAddress) {
            throw UnsupportedAccountException()
        }
        return restoreSettingsManager.settings(account, BlockchainType.Near).nearAccountId
    }

    // The key is asked for only where the address is made from it
    private fun nearWallet(account: Account, nearAccountId: String?, signingKey: () -> SigningKey?): NearWallet {
        val watchedAddress = (account.type as? AccountType.NearAddress)?.address
        val accountId = watchedAddress
            ?: nearAccountId
            ?: signingKey()?.let { Signer.address(it.publicKey) }
            ?: throw UnsupportedAccountException()
        return NearWallet.WatchOnly(accountId)
    }

    companion object {
        private const val TAG = "NearKitManager"
    }
}

class NearKitWrapper(val kit: NearKit, private val signingKey: SigningKey?) {
    /** Token contracts of the enabled NEP-141 wallets; their balances are read from the contracts every sync. */
    private val watchedTokens = mutableSetOf<String>()

    /** [purpose] is what the user is asked to approve. `null` when the account cannot sign. */
    fun signer(purpose: SigningContext.Purpose = SigningContext.Purpose.Transaction): ISigner? =
        signingKey?.let { NearSignerAdapter(it, purpose) }

    @Synchronized
    fun watchToken(contractId: String) {
        if (watchedTokens.add(contractId)) kit.watchTokens(watchedTokens.toSet())
    }

    @Synchronized
    fun unwatchToken(contractId: String) {
        if (watchedTokens.remove(contractId)) kit.watchTokens(watchedTokens.toSet())
    }
}

fun NearKit.SyncState.toAdapterState(): AdapterState = when (this) {
    is NearKit.SyncState.NotSynced -> AdapterState.NotSynced(error)
    is NearKit.SyncState.Synced -> AdapterState.Synced
    is NearKit.SyncState.Syncing -> AdapterState.Syncing()
}
