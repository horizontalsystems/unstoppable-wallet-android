package io.horizontalsystems.walletkit.core.providers

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.HttpException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * RUNEBond's listed nodes, and the whitelist requests and rewards of an address.
 *
 * Answers are kept for a short while, so moving between the bonding screens does not ask again.
 * Asking about an address tells RUNEBond that address, so the per-address calls are made only by
 * the screens that show their result.
 */
class RunebondProvider(
    private val api: RunebondApi,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val config = Cached<RunebondApi.ConfigResponse>(LISTING_TTL)
    private val nodes = Cached<List<RunebondNode>>(LISTING_TTL)
    private val requests = ConcurrentHashMap<String, Cached<List<WhitelistRequest>>>()
    private val rewards = ConcurrentHashMap<String, Cached<RunebondRewards>>()

    // the time before which RUNEBond asked not to be called again (HTTP 429)
    @Volatile
    private var blockedUntil = 0L

    private val _requestsChangedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits when a request was sent from this device, so screens showing requests can reload. */
    val requestsChangedFlow: Flow<Unit> = _requestsChangedFlow

    /**
     * What a whitelist request costs and how long it lasts. The published values stand in while
     * RUNEBond cannot be reached.
     *
     * @throws RunebondError.UntrustedConfig when RUNEBond answers with an address other than its
     * known one, or an amount above what a request may cost. Nothing is sent on such an answer:
     * either RUNEBond has moved and the known address is stale, or the answer is not RUNEBond's.
     */
    suspend fun config(): RunebondConfig {
        val response = try {
            config.get(false) { api.config() }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Throwable) {
            return RunebondConfig.Default
        }

        return RunebondMapper.config(response) ?: throw RunebondError.UntrustedConfig
    }

    suspend fun listedNodes(refresh: Boolean = false): List<RunebondNode> = nodes.get(refresh) {
        // An answer without the list is not an empty directory. Kept as one it would say "no
        // nodes" and "this node is not listed" for as long as the answer is cached.
        api.listedNodes().takeIf { it.nodes != null }?.let(RunebondMapper::nodes) ?: throw RunebondError.InvalidResponse
    }

    /**
     * Newest first. [sent] are the requests in the wallet's own history; those RUNEBond does not
     * report yet are included as waiting, see [RunebondRequests.merge].
     */
    suspend fun whitelistRequests(
        address: String,
        sent: List<SentWhitelistRequest>,
        refresh: Boolean = false,
    ): List<WhitelistRequest> {
        val reported = requests.getOrPut(address) { Cached(ADDRESS_TTL) }.get(refresh) {
            RunebondMapper.requests(address, api.whitelistRequests(address, REQUESTS_LIMIT))
                ?: throw RunebondError.InvalidResponse
        }

        return RunebondRequests.merge(reported, sent, now())
    }

    suspend fun rewards(address: String, refresh: Boolean = false): RunebondRewards =
        rewards.getOrPut(address) { Cached(ADDRESS_TTL) }.get(refresh) {
            // the totals cover all time whatever the series length, so the shortest series is asked for
            RunebondMapper.rewards(
                address = address,
                total = api.rewards(address, churns = 1, limit = 1),
                byNode = api.rewardsByNode(address, churns = 1),
            ) ?: throw RunebondError.InvalidResponse
        }

    /** Tells the screens that show requests that one was just sent, so they read them again. */
    fun notifyRequestSent() {
        _requestsChangedFlow.tryEmit(Unit)
    }

    private inner class Cached<T : Any>(private val ttl: Long) {
        private val mutex = Mutex()
        private var value: T? = null
        private var fetchedAt = 0L

        // The stored answer while it is fresh; otherwise a new one. When RUNEBond cannot be asked
        // (rate limit) an old answer is better than none, so it is returned as it is.
        suspend fun get(refresh: Boolean, fetch: suspend () -> T): T = mutex.withLock {
            val stored = value
            if (stored != null && !refresh && now() - fetchedAt < ttl) return stored

            if (now() < blockedUntil) return stored ?: throw RunebondError.RateLimited

            try {
                fetch().also {
                    value = it
                    fetchedAt = now()
                }
            } catch (error: HttpException) {
                if (error.code() == HTTP_TOO_MANY_REQUESTS) {
                    val seconds = error.response()?.headers()?.get("Retry-After")?.toLongOrNull() ?: DEFAULT_RETRY_AFTER
                    blockedUntil = now() + TimeUnit.SECONDS.toMillis(seconds.coerceIn(1, MAX_RETRY_AFTER))
                    stored ?: throw RunebondError.RateLimited
                } else {
                    throw error
                }
            }
        }
    }

    companion object {
        private val LISTING_TTL = TimeUnit.MINUTES.toMillis(10)
        private val ADDRESS_TTL = TimeUnit.MINUTES.toMillis(1)

        private const val REQUESTS_LIMIT = 200
        private const val HTTP_TOO_MANY_REQUESTS = 429
        private const val DEFAULT_RETRY_AFTER = 60L
        private const val MAX_RETRY_AFTER = 3600L
    }
}

sealed class RunebondError : Exception() {
    object InvalidResponse : RunebondError()
    object UntrustedConfig : RunebondError()
    object RateLimited : RunebondError()
}
