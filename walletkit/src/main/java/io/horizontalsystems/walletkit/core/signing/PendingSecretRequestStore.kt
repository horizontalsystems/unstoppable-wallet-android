package io.horizontalsystems.walletkit.core.signing

import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow

/** A background read that waits for the user. [serve] runs with the secret of the next read the user starts. */
internal class PendingSecretRequest(
    val purpose: SecretPurpose,
    val serve: (AccountSecret) -> Unit,
)

/**
 * The parked background reads of each account, in memory only. Nothing is parked while the
 * Keystore is the only secret source. The mutable state is read and written under [lock] only.
 */
internal class PendingSecretRequestStore {
    private val lock = Any()
    private val requests = mutableMapOf<String, MutableList<ParkedRequest>>()

    // The generation of the last request parked for each account and purpose, whether that
    // request still waits, is being served or was served. Kept for what waits or, while a
    // drain of the account is active, for all that was parked.
    private val latestGenerations = mutableMapOf<String, MutableMap<SecretPurpose, Int>>()
    private var lastGeneration = 0

    // The account ids of the drains being served, by drain id. The removal of an account takes its drains out.
    private val activeDrains = mutableMapOf<Int, String>()
    private var lastDrainId = 0

    private val _accountUpdatedFlow = MutableSharedFlow<String>(
        extraBufferCapacity = 64,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )

    /** Emits the id of an account whose pending requests changed. */
    val accountUpdatedFlow: SharedFlow<String> = _accountUpdatedFlow

    /** A request with the same purpose replaces the one already parked, so a retried read waits once. */
    fun park(request: PendingSecretRequest, accountId: String) {
        synchronized(lock) {
            lastGeneration += 1
            latestGenerations.getOrPut(accountId) { mutableMapOf() }[request.purpose] = lastGeneration
            enqueue(ParkedRequest(lastGeneration, request), accountId)
        }
        notifyUpdated(accountId)
    }

    fun pending(accountId: String): List<PendingSecretRequest> =
        synchronized(lock) { requests[accountId]?.map { it.request } ?: emptyList() }

    fun remove(accountId: String) {
        val removed = synchronized(lock) {
            activeDrains.values.removeAll { it == accountId }
            latestGenerations.remove(accountId)
            requests.remove(accountId)
        }
        if (removed != null) {
            notifyUpdated(accountId)
        }
    }

    fun clear() {
        val accountIds = synchronized(lock) {
            val accountIds = requests.keys.toList()
            requests.clear()
            activeDrains.clear()
            latestGenerations.clear()
            accountIds
        }
        accountIds.forEach { notifyUpdated(it) }
    }

    // Called under lock. Replaces the waiting request of the same purpose.
    private fun enqueue(parked: ParkedRequest, accountId: String) {
        val waiting = requests.getOrPut(accountId) { mutableListOf() }
        waiting.removeAll { it.request.purpose == parked.request.purpose }
        waiting.add(parked)
    }

    // The rest is for SecretReader, which calls all but notifyUpdated while it holds a secret
    // and notifies when it no longer does.

    /** A request with its place in the order of all [park] calls. */
    class ParkedRequest(val generation: Int, val request: PendingSecretRequest)

    class Drain(val id: Int, val accountId: String, val requests: List<ParkedRequest>)

    /**
     * Takes the requests out, so that two concurrent reads do not serve one twice. Every drain
     * ends with [finish]. Does not notify.
     */
    fun drain(accountId: String): Drain = synchronized(lock) {
        lastDrainId += 1
        activeDrains[lastDrainId] = accountId
        Drain(lastDrainId, accountId, requests.remove(accountId) ?: emptyList())
    }

    /** False once the account of the drain was removed: its remaining requests must not be served. */
    fun isActive(drain: Drain): Boolean = synchronized(lock) { activeDrains.containsKey(drain.id) }

    /**
     * Puts back each of the [failed] requests of the drain that is still the last one parked
     * for its purpose. One that was followed by a newer one is obsolete, whether the newer one
     * waits, is being served by another drain or was served already. So of two overlapping
     * drains that both fail the newer request is left, whichever ends first. Puts nothing back
     * when the account was removed since the drain. Does not notify.
     */
    fun finish(drain: Drain, failed: List<ParkedRequest>) {
        synchronized(lock) {
            if (activeDrains.remove(drain.id) == null) return

            for (parked in failed) {
                if (latestGenerations[drain.accountId]?.get(parked.request.purpose) == parked.generation) {
                    enqueue(parked, drain.accountId)
                }
            }

            // without an active drain only the waiting requests can be restored later
            if (!activeDrains.containsValue(drain.accountId)) {
                val waiting = requests[drain.accountId]
                if (waiting == null) {
                    latestGenerations.remove(drain.accountId)
                } else {
                    latestGenerations[drain.accountId] =
                        waiting.associateTo(mutableMapOf()) { it.request.purpose to it.generation }
                }
            }
        }
    }

    fun notifyUpdated(accountId: String) {
        _accountUpdatedFlow.tryEmit(accountId)
    }
}
