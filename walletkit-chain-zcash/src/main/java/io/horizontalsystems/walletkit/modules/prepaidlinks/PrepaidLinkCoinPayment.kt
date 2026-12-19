package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.modules.crosspay.CrossPayManager
import io.horizontalsystems.walletkit.modules.multiswap.history.SwapStatus
import io.horizontalsystems.walletkit.modules.multiswap.providers.IMultiSwapProvider
import io.horizontalsystems.walletkit.modules.multiswap.providers.MultiSwapProviderRegistry
import io.horizontalsystems.walletkit.modules.multiswap.providers.USwapZcashAddressPolicy
import io.horizontalsystems.walletkit.modules.multiswap.providers.ZcashAddressKind
import kotlinx.coroutines.CancellationException
import retrofit2.HttpException
import timber.log.Timber
import java.math.BigDecimal

/**
 * Paying a prepaid link with another coin: a CrossPay exact-output order whose recipient is the
 * link's Orchard address. The code is shared once the order's swap record completes.
 */
internal object PrepaidLinkCoinPayment {

    enum class Route { Shielded, TransparentOnly, Unsupported, Refused, Unknown }

    /**
     * Whether the route CrossPay would take pays out to a shielded address. The redeemer sweeps
     * only shielded funds, so a link is never paid on a route that sends transparent ZEC.
     */
    suspend fun route(tokenIn: Token, tokenOut: Token, amountOut: BigDecimal): Route {
        if (!CrossPayManager.supportsPair(tokenIn, tokenOut)) return Route.Unsupported
        return runCatching { destinationKind(tokenIn, tokenOut, amountOut) }.fold(
            onSuccess = { kind ->
                when {
                    kind == null -> Route.Refused
                    takesOrchardOnly(kind) -> Route.Shielded
                    else -> Route.TransparentOnly
                }
            },
            onFailure = { e ->
                if (e is CancellationException) throw e
                Timber.w("Prepaid link route check failed: %s", e::class.java.simpleName)
                // A client error is the server refusing this pair at this amount; an outage or a rate
                // limit is worth retrying as it is.
                if (e is HttpException && e.code() in REFUSAL_CODES && e.code() != TOO_MANY_REQUESTS) Route.Refused else Route.Unknown
            },
        )
    }

    // The ZEC address kind of the route CrossPay previews, chosen as CrossPayManager chooses it.
    private suspend fun destinationKind(tokenIn: Token, tokenOut: Token, amountOut: BigDecimal): ZcashAddressKind? {
        val rate = MultiSwapProviderRegistry.uswap
            .exactOutputRate(tokenIn, tokenOut, amountOut, IMultiSwapProvider.DEFAULT_SLIPPAGE)
        val route = CrossPayManager.bestTransferRoute(rate, App.swapProviderInfoManager)
        val providerId = route?.providerId ?: return null
        return USwapZcashAddressPolicy.destinationKind(
            route.addressRules,
            tokenIn.blockchainType,
            App.swapProviderInfoManager.executionType(providerId),
        )
    }

    /**
     * Moves links paid with another coin on to their orders' outcome. Links still Created are
     * included, since the user can leave the CrossPay screen after its order was placed.
     */
    fun refresh(store: PrepaidLinkStore) {
        val open = store.all().filter { it.state in OPEN_STATES }
        if (open.isEmpty()) return
        val orders = App.swapRecordManager.getAll()
        open.forEach { record ->
            val paying = orders.filter { it.recipientAddress == record.address }
            val next = stateFromOrders(record.state, paying.map { it.status })
            val progress = orderProgress(
                orders.map { OrderSnapshot(it.recipientAddress, it.status, it.timestamp, it.estimatedTime) },
                record.address,
            )
            val changed = next != record.state || progress.status != record.orderStatus || progress.expectedAt != record.orderExpectedAt
            if (changed) {
                attempt {
                    store.update(record.id) { current ->
                        if (current.state != record.state) {
                            current
                        } else {
                            current.copy(
                                state = next,
                                payCoinCode = current.payCoinCode ?: paying.firstOrNull()?.tokenInCoinCode,
                                paidAt = if (next == PrepaidLinkState.Funded) System.currentTimeMillis() else current.paidAt,
                                orderStatus = progress.status,
                                orderExpectedAt = progress.expectedAt,
                            )
                        }
                    }
                }
            }
        }
    }

    /** Whether a CrossPay order was already placed for [address]: its swap record is written at commit. */
    fun hasOrder(address: String): Boolean = App.swapRecordManager.getAll().any { it.recipientAddress == address }

    private val REFUSAL_CODES = 400..499
    private const val TOO_MANY_REQUESTS = 429

    private val OPEN_STATES = setOf(PrepaidLinkState.Created, PrepaidLinkState.Paying, PrepaidLinkState.PaymentFailed)

    // The link address is Orchard-only, so the route must take a unified address that needs no
    // transparent receiver and accepts an Orchard one.
    private fun takesOrchardOnly(kind: ZcashAddressKind): Boolean {
        val unified = kind as? ZcashAddressKind.Unified ?: return false
        val orchard = USwapZcashAddressPolicy.RECEIVER_ORCHARD
        val receivers = unified.receivers.map { it.lowercase() }
        val required = unified.requiresOneOf.map { it.lowercase() }
        return !unified.carriesTransparent &&
            (receivers.isEmpty() || orchard in receivers) &&
            (required.isEmpty() || orchard in required)
    }
}

private val ENDED_ORDER_STATUSES = setOf(
    SwapStatus.Completed.name,
    SwapStatus.Refunded.name,
    SwapStatus.Failed.name,
    SwapStatus.Expired.name,
)

/**
 * A link's state from the statuses of every order paying it. Any completed order pays it; an order
 * still running keeps it paying. When all ended unpaid it shows as failed, which the chain check
 * still overturns if a late deposit arrives.
 */
internal fun stateFromOrders(current: PrepaidLinkState, statuses: List<String>): PrepaidLinkState = when {
    statuses.isEmpty() -> current
    SwapStatus.Completed.name in statuses -> PrepaidLinkState.Funded
    statuses.any { it !in ENDED_ORDER_STATUSES } -> PrepaidLinkState.Paying
    else -> PrepaidLinkState.PaymentFailed
}

/** What [orderProgress] reads from a swap record. [estimatedTime] is the provider's quote in seconds. */
internal data class OrderSnapshot(val recipient: String?, val status: String, val timestamp: Long, val estimatedTime: Long?)

/** The step of the newest order still paying [address], and when its exchange expects it done, in epoch millis. */
internal data class OrderProgress(val status: String?, val expectedAt: Long?)

internal fun orderProgress(orders: List<OrderSnapshot>, address: String): OrderProgress {
    val running = orders
        .filter { it.recipient == address && it.status !in ENDED_ORDER_STATUSES }
        .maxByOrNull { it.timestamp }
    return OrderProgress(
        status = running?.status,
        expectedAt = running?.let { order -> order.estimatedTime?.let { order.timestamp + it * MILLIS_PER_SECOND } },
    )
}

private const val MILLIS_PER_SECOND = 1_000L
