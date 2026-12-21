package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.walletkit.core.providers.RunebondMemo
import io.horizontalsystems.walletkit.core.providers.WhitelistRequest
import java.math.BigDecimal

/**
 * What stands in the way of a whitelist request, and what the user should know before sending one.
 *
 * A request is a paid transaction that RUNEBond and the operator read later. Nothing on-chain
 * rejects a pointless one, so these checks are the only thing that stops the user paying for it.
 */
object ThorchainWhitelistRequestRules {

    /**
     * @param amount the bond the user intends to make
     * @param cost what the request itself takes from the wallet: RUNEBond's minimum plus the fee
     */
    fun error(
        amount: BigDecimal?,
        minBond: BigDecimal,
        spendable: BigDecimal,
        cost: BigDecimal,
        whitelisted: Boolean,
        pending: Boolean,
        decimals: Int,
    ): WhitelistRequestError? = when {
        whitelisted -> WhitelistRequestError.AlreadyWhitelisted
        pending -> WhitelistRequestError.RequestPending
        spendable < cost -> WhitelistRequestError.InsufficientBalance
        // the memo carries the amount in base units; the operator must read what the user typed
        ThorchainBondAmounts.isTooPrecise(amount, decimals) -> WhitelistRequestError.TooPrecise
        amount != null && amount.signum() > 0 && amount < minBond -> WhitelistRequestError.BelowMinimum
        else -> null
    }

    /**
     * True when the wallet could not make the bond it is asking for after paying for the request.
     * The request is still allowed: the RUNE may arrive while the operator decides.
     */
    fun exceedsBalance(amount: BigDecimal?, spendable: BigDecimal, cost: BigDecimal): Boolean =
        amount != null && amount > (spendable - cost).coerceAtLeast(BigDecimal.ZERO)

    /**
     * The request's memo for an intended bond of [amount], or null when that is not a positive
     * whole number of base units.
     */
    fun memo(amount: BigDecimal?, nodeAddress: String, providerAddress: String, decimals: Int): String? {
        val units = try {
            amount?.let { ThorchainBondAmounts.baseUnits(it, decimals) }
        } catch (_: ArithmeticException) {
            null
        }

        return units?.takeIf { it.signum() > 0 }?.let { RunebondMemo.whitelistRequest(nodeAddress, providerAddress, it) }
    }

    /** The request that decides what can be done with [nodeAddress] now: the latest one sent to it. */
    fun latest(requests: List<WhitelistRequest>, nodeAddress: String): WhitelistRequest? =
        requests.filter { it.nodeAddress == nodeAddress }.maxByOrNull { it.requestedAt ?: 0 }

    fun isPending(requests: List<WhitelistRequest>, nodeAddress: String): Boolean =
        latest(requests, nodeAddress)?.status == WhitelistRequest.Status.Pending
}

/** The request was not sent: the node already lists the wallet as a bond provider. */
class RequestNotNeededException : Exception()

enum class WhitelistRequestError {
    AlreadyWhitelisted,
    RequestPending,
    InsufficientBalance,
    BelowMinimum,
    TooPrecise,
}
