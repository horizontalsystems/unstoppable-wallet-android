package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import cash.z.ecc.android.sdk.model.ZcashNetwork
import co.electriccoin.lightwallet.client.LightWalletClient
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import co.electriccoin.lightwallet.client.model.Response
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Spots a redemption while it is still unmined: spending a note publishes its nullifier, so a
 * pending transaction that carries one of the link wallet's nullifiers is redeeming it.
 */
internal object PrepaidLinkMempool {

    const val QUICK_LOOK_MS = 5_000L

    // One table per shielded pool; a link paid after NU8 holds Ironwood notes.
    private val NOTE_TABLES = listOf("ironwood_received_notes", "orchard_received_notes", "sapling_received_notes")

    /** The nullifiers of the notes in the link wallet for [alias], readable while its redeemer is open. */
    fun nullifiers(context: Context, alias: String, network: ZcashNetwork): List<ByteArray> =
        PrepaidLinkWalletDatabase.read(context, alias, network) { db ->
            NOTE_TABLES.flatMap { table ->
                // A table this SDK version does not have is skipped.
                runCatching {
                    db.rawQuery("SELECT nf FROM $table WHERE nf IS NOT NULL", null).use { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.getBlob(0)) }
                    }
                }.getOrDefault(emptyList())
            }
        }.orEmpty()

    /** Whether a mined transaction spends a note of the link wallet for [alias], which means it was redeemed. */
    fun spentOnChain(context: Context, alias: String, network: ZcashNetwork): Boolean =
        PrepaidLinkWalletDatabase.read(context, alias, network) { db ->
            NOTE_TABLES.any { table ->
                runCatching {
                    db.rawQuery(
                        "SELECT 1 FROM ${table.removeSuffix("s")}_spends s JOIN transactions t ON t.id_tx = s.transaction_id " +
                            "WHERE t.mined_height IS NOT NULL LIMIT 1",
                        null,
                    ).use { it.moveToFirst() }
                }.getOrDefault(false)
            }
        } == true

    /**
     * Watches pending transactions for up to [timeoutMs] and returns true as soon as one spends a
     * note in [nullifiers]. Returns null when it cannot look: with Tor on, since this client
     * connects directly, or when the server fails.
     */
    suspend fun spendPending(
        context: Context,
        endpoint: LightWalletEndpoint,
        torEnabled: Boolean,
        nullifiers: List<ByteArray>,
        timeoutMs: Long,
    ): Boolean? {
        if (torEnabled || nullifiers.isEmpty()) return null
        val client = clientOf(context, endpoint)
        // No match before the deadline is a clean "not spent"; a failed watch is unknown.
        return client?.let { c -> firstMatch(c, timeoutMs) { raw -> true.takeIf { spends(raw, nullifiers) } }.fold({ it ?: false }, { null }) }
    }

    /**
     * Watches pending transactions for up to [timeoutMs] and returns the id of the first link in
     * [nullifiersById] that one of them redeems. Null when none does or the watch cannot run.
     */
    suspend fun linkBeingRedeemed(
        context: Context,
        endpoint: LightWalletEndpoint,
        torEnabled: Boolean,
        nullifiersById: Map<String, List<ByteArray>>,
        timeoutMs: Long,
    ): String? {
        if (torEnabled || nullifiersById.isEmpty()) return null
        val client = clientOf(context, endpoint)
        return client?.let { c ->
            firstMatch(c, timeoutMs) { raw -> redeemedLink(raw, nullifiersById) }.getOrNull()
        }
    }

    /** The first pending transaction [match] accepts, null at the deadline, or a failure when the watch failed. */
    private suspend fun <T : Any> firstMatch(client: LightWalletClient, timeoutMs: Long, match: (ByteArray) -> T?): Result<T?> {
        // The stream blocks between transactions and ignores cancellation, so it runs detached
        // and disposing the client is what ends it at the deadline.
        val watch = CoroutineScope(Dispatchers.IO).async {
            runCatching {
                client.observeMempool().mapNotNull { response ->
                    (response as? Response.Success)?.let { match(it.result.data) }
                }.firstOrNull()
            }
        }
        return try {
            (withTimeoutOrNull(timeoutMs) { watch.await() } ?: Result.success(null))
                .onFailure { Timber.w("Prepaid link mempool watch failed: %s", it::class.java.simpleName) }
        } finally {
            withContext(NonCancellable) {
                watch.cancel()
                client.dispose()
            }
        }
    }

    /** Whether a pending transaction is already redeeming the link whose redeemer has [alias] open. */
    suspend fun redeemingNow(
        context: Context,
        alias: String,
        network: ZcashNetwork,
        endpoint: LightWalletEndpoint,
        torEnabled: Boolean,
    ): Boolean = spendPending(context, endpoint, torEnabled, nullifiers(context, alias, network), QUICK_LOOK_MS) == true

    /** The id of a link in [nullifiersById] whose notes the raw transaction [raw] spends. */
    fun redeemedLink(raw: ByteArray, nullifiersById: Map<String, List<ByteArray>>): String? =
        nullifiersById.entries.firstOrNull { spends(raw, it.value) }?.key

    /** Whether the raw transaction [raw] contains any of [nullifiers], which are 32 random bytes each. */
    fun spends(raw: ByteArray, nullifiers: List<ByteArray>): Boolean =
        nullifiers.any { nf -> nf.isNotEmpty() && contains(raw, nf) }

    private fun clientOf(context: Context, endpoint: LightWalletEndpoint): LightWalletClient? =
        attempt { LightWalletClient.new(context, endpoint) }
            .onFailure { Timber.w("Prepaid link mempool client failed: %s", it::class.java.simpleName) }
            .getOrNull()

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean =
        (0..haystack.size - needle.size).any { i -> needle.indices.all { haystack[i + it] == needle[it] } }
}
