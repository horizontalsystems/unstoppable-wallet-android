package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.Synchronizer
import cash.z.ecc.android.sdk.model.Account
import cash.z.ecc.android.sdk.model.QuantumSafeConditions
import kotlin.coroutines.cancellation.CancellationException

/** The rules for the wallet's own post-quantum address. */
object ZcashPostQuantumAddress {

    /**
     * Whether the receive screen offers the address. Only a wallet opened with its seed has
     * one, and the SDK hands it out only once NU8 is active at the wallet's chain tip.
     * [conditions] is null when the wallet could not report them.
     */
    fun offered(isSeedWallet: Boolean, conditions: QuantumSafeConditions?): Boolean =
        isSeedWallet && conditions?.allHold == true

    /**
     * Whether [address] is one of the wallet's own addresses the send form refuses as a
     * recipient: its standing unified address, or its post-quantum address once the receive
     * screen has shown it. [postQuantum] is null until then.
     */
    fun isOwn(address: String, standing: String, postQuantum: String?): Boolean =
        address == standing || (postQuantum != null && address == postQuantum)
}

/**
 * Hands out the wallet's post-quantum address: one fixed address, public on the chain like a
 * transparent one. A viewing-key wallet has none, and the SDK has none before NU8.
 *
 * The first request for a wallet makes the SDK issue the address, which marks it as handed out
 * and stores that in the wallet database. So the address is asked for only when the user opens
 * it, and, like a fresh shielded address, not while the engine is in a sync pass, which the
 * write would fail.
 */
class ZcashPostQuantumReceiver(
    private val synchronizer: Synchronizer,
    private val account: Account,
    private val isSeedWallet: Boolean,
    private val isSynced: () -> Boolean,
) {
    /** The address, once [address] has returned it in this run of the app. */
    @Volatile
    var knownAddress: String? = null
        private set

    /** Reads the wallet only: unlike [address] it does not make the SDK issue the address. */
    suspend fun isOffered(): Boolean {
        val conditions = if (isSeedWallet) quietly { synchronizer.getQuantumSafeConditions(account) } else null
        return ZcashPostQuantumAddress.offered(isSeedWallet, conditions)
    }

    /** Null for a viewing-key wallet, while the wallet is not synced, and when the SDK has no address to give. */
    suspend fun address(): String? {
        if (knownAddress == null && isSeedWallet && isSynced()) {
            knownAddress = quietly { synchronizer.getTPQAddress(account) }
        }
        return knownAddress
    }

    private suspend fun <T> quietly(block: suspend () -> T?): T? =
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
}
