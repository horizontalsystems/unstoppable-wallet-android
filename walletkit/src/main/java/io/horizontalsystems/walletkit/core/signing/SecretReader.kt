package io.horizontalsystems.walletkit.core.signing

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * The one way to a secret source, for the signer and the exporter. A source that needs the
 * user is never asked by a background read: the read is parked, and the next read the user
 * starts for the account serves it with the same secret.
 *
 * @param dispatcher where the source is read and the secret is used, whatever thread the
 * caller is on: the record is read from the database and decrypted, and the bodies derive keys
 * and sign.
 */
internal class SecretReader(
    private val source: ISecretSource,
    private val pendingRequestStore: PendingSecretRequestStore,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    val requiresUserInteraction: Boolean
        get() = source.requiresUserInteraction

    /**
     * @param onServedLater receives the value of [body] when the read was parked: its caller
     * has already got [AccountSignerError.InteractionRequired].
     */
    suspend fun <T> withSecret(
        accountId: String,
        purpose: SecretPurpose,
        initiation: SecretInitiation,
        onServedLater: ((T) -> Unit)? = null,
        body: (AccountSecret) -> T,
    ): T {
        coroutineContext.ensureActive()

        if (initiation == SecretInitiation.Background && source.requiresUserInteraction) {
            val request = PendingSecretRequest(purpose) { secret ->
                val value = body(secret)
                onServedLater?.invoke(value)
            }
            pendingRequestStore.park(request, accountId)
            throw AccountSignerError.InteractionRequired()
        }

        return withContext(dispatcher) { read(accountId, purpose, initiation, body) }
    }

    private suspend fun <T> read(
        accountId: String,
        purpose: SecretPurpose,
        initiation: SecretInitiation,
        body: (AccountSecret) -> T,
    ): T {
        val job = coroutineContext[Job]
        var hasServed = false

        try {
            return source.withSecret(accountId, purpose, initiation) { secret ->
                // the source may have waited for the user, and the call may have been cancelled meanwhile
                job?.ensureActive()

                try {
                    body(secret)
                } finally {
                    // also when body throws: the source has supplied the secret all the same
                    if (initiation == SecretInitiation.User) {
                        hasServed = servePending(accountId, secret)
                    }
                }
            }
        } finally {
            // after the source has let go of the secret, also when it throws
            if (hasServed) {
                pendingRequestStore.notifyUpdated(accountId)
            }
        }
    }

    /**
     * A request that fails waits for the next read; it does not fail the one the user started.
     * Returns whether there were any.
     */
    private fun servePending(accountId: String, secret: AccountSecret): Boolean {
        val drain = pendingRequestStore.drain(accountId)
        val failed = mutableListOf<PendingSecretRequestStore.ParkedRequest>()

        for (parked in drain.requests) {
            // the account may have been removed since the drain; a removal during serve stops only the requests after it
            if (!pendingRequestStore.isActive(drain)) break

            // whatever a parked body throws, it must not reach the read the user started
            runCatching { parked.request.serve(secret) }.onFailure { failed.add(parked) }
        }

        pendingRequestStore.finish(drain, failed)

        return drain.requests.isNotEmpty()
    }
}
