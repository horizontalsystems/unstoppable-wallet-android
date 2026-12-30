package io.horizontalsystems.walletkit.core.managers

import android.util.Log
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.xrpkit.XrpKit
import io.horizontalsystems.xrpkit.models.TrustLine
import io.horizontalsystems.xrpkit.network.Network
import io.horizontalsystems.xrpkit.transaction.ISigner
import io.horizontalsystems.xrpkit.transaction.Signer
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BackgroundManager
import io.horizontalsystems.walletkit.core.BackgroundManagerState
import io.horizontalsystems.walletkit.core.UnsupportedAccountException
import io.horizontalsystems.walletkit.core.signing.AccountSigningKeys
import io.horizontalsystems.walletkit.core.signing.SigningKey
import io.horizontalsystems.walletkit.core.signing.XrpSignerAdapter
import io.horizontalsystems.walletkit.core.signing.xrpSigningKey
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

/** One XrpKit per active account, shared by every wallet of that account, refreshed on foreground. */
class XrpKitManager(
    private val backgroundManager: BackgroundManager,
    private val rpcSourceManager: XrpRpcSourceManager,
    private val signingKeys: AccountSigningKeys,
) {
    private val scope = CoroutineScope(Dispatchers.Default)
    private var job: Job? = null
    private var sourceJob: Job? = null
    private val _kitStartedFlow = MutableStateFlow(false)
    val kitStartedFlow: StateFlow<Boolean> = _kitStartedFlow

    // Signals that the running kit was torn down because the user changed the RPC provider;
    // WalletManager reloads XRP wallets on this, which rebuilds the adapters and the kit with
    // the newly selected source. tryEmit stays synchronous so it fires before
    // handleUpdateNetwork cancels the collector coroutine it runs in.
    private val _kitStoppedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val kitStoppedFlow: SharedFlow<Unit> = _kitStoppedFlow.asSharedFlow()

    var kitWrapper: XrpKitWrapper? = null
        private set(value) {
            field = value
            _kitStartedFlow.update { value != null }
        }

    private var useCount = 0
    var currentAccount: Account? = null
        private set

    // The kit holds no key, so by itself it calls every account watch-only
    val statusInfo: Map<String, Any>?
        get() = kitWrapper?.let { it.kit.statusInfo() + ("Watch Only" to (it.signer() == null)) }

    @Synchronized
    fun getKitWrapper(account: Account): XrpKitWrapper {
        if (this.kitWrapper != null && currentAccount != account) {
            stop()
        }

        if (this.kitWrapper == null) {
            this.kitWrapper = createKitInstance(account)
            scope.launch {
                start()
            }
            useCount = 0
            currentAccount = account
        }

        useCount++
        return this.kitWrapper!!
    }

    // The kit gets only the address: it holds no key, and each send is given a signer
    private fun createKitInstance(account: Account): XrpKitWrapper {
        val signingKey = signingKey(account)
        val kit = XrpKit.getInstance(
            App.instance,
            address(account, signingKey),
            Network.MainNet,
            account.id,
            rpcUrls = rpcSourceManager.rpcUrls(),
        )
        return XrpKitWrapper(kit, signingKey)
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
    }

    private fun start() {
        kitWrapper?.kit?.start()
        // Re-established on every kit creation: the collector only lives while a kit exists,
        // and reloadWallets recreates it after a provider change.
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

    fun getAddress(account: Account): String = address(account, signingKey(account))

    private fun signingKey(account: Account): SigningKey? =
        account.type.xrpSigningKey()?.let { signingKeys.signingKey(account, it, BlockchainType.Xrp.uid) }

    private fun address(account: Account, signingKey: SigningKey?): String =
        (account.type as? AccountType.XrpAddress)?.address
            ?: signingKey?.let { Signer.address(it.publicKey) }
            ?: throw UnsupportedAccountException()

    companion object {
        private const val TAG = "XrpKitManager"
    }
}

class XrpKitWrapper(val kit: XrpKit, private val signingKey: SigningKey?) {
    /** `null` when the account cannot sign. */
    fun signer(): ISigner? = signingKey?.let { XrpSignerAdapter(it) }

    /**
     * Trust lines the kit had in storage when this wrapper was created, before the kit was
     * started: the baseline XrpAccountManager's restore-time auto-enable gate is keyed on.
     */
    val persistedTrustLines: List<TrustLine> = kit.trustLines
}

fun XrpKit.SyncState.toAdapterState(): AdapterState = when (this) {
    is XrpKit.SyncState.NotSynced -> AdapterState.NotSynced(error)
    is XrpKit.SyncState.Synced -> AdapterState.Synced
    is XrpKit.SyncState.Syncing -> AdapterState.Syncing()
}

val TokenType.XrpAsset.displayCode: String
    get() = XrpKit.displayCurrencyCode(currency)
