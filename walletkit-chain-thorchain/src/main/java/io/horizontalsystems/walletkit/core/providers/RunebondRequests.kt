package io.horizontalsystems.walletkit.core.providers

import io.horizontalsystems.thorchainkit.models.Transaction
import java.util.concurrent.TimeUnit

/**
 * The wallet's whitelist requests, from what RUNEBond reports and what the wallet itself sent.
 *
 * RUNEBond learns of a request from the chain, a little after it is sent. Until then the wallet's
 * own history is the only record of it, and what keeps the user from paying for a second request
 * to the same node. History outlives the app being closed, unlike a note kept in memory.
 */
object RunebondRequests {

    // A request RUNEBond still does not report after this long is not coming. The user is let
    // through to ask again rather than held until the request would have expired.
    private val UNREPORTED_WAIT = TimeUnit.HOURS.toMillis(24)

    /**
     * The whitelist requests among [transactions], the wallet's own history: transfers from
     * [walletAddress] to RUNEBond's address whose memo is a request. A failed one is left out;
     * one still on its way counts, it is the reason not to send another.
     */
    fun sent(transactions: List<Transaction>, walletAddress: String, decimals: Int): List<SentWhitelistRequest> =
        transactions
            .filter { !it.isFailed && it.incoming.any { transfer -> transfer.address == walletAddress } }
            .filter { it.outgoing.any { transfer -> transfer.address == RunebondConfig.ADDRESS } }
            .mapNotNull { transaction ->
                RunebondMemo.parse(transaction.memo, walletAddress)?.let { (nodeAddress, amount) ->
                    SentWhitelistRequest(
                        nodeAddress = nodeAddress,
                        intendedBond = amount.toBigDecimal().movePointLeft(decimals),
                        txId = transaction.hash,
                        sentAt = TimeUnit.SECONDS.toMillis(transaction.timestamp),
                    )
                }
            }

    fun merge(reported: List<WhitelistRequest>, sent: List<SentWhitelistRequest>, now: Long): List<WhitelistRequest> {
        val reportedTxIds = reported.mapNotNull { it.txId?.uppercase() }.toSet()

        val unreported = sent
            .filter { it.txId.uppercase() !in reportedTxIds }
            .filter { now - it.sentAt < UNREPORTED_WAIT }
            // RUNEBond keeps one record per node, carrying the latest request. An earlier one of
            // the wallet's, replaced by it, is not waiting for anything.
            .filter { request ->
                reported.none { it.nodeAddress == request.nodeAddress && (it.requestedAt ?: 0) >= request.sentAt }
            }
            .map {
                WhitelistRequest(
                    nodeAddress = it.nodeAddress,
                    intendedBond = it.intendedBond,
                    status = WhitelistRequest.Status.Pending,
                    requestedAt = it.sentAt,
                    expiresAt = it.sentAt + TimeUnit.DAYS.toMillis(RunebondConfig.Default.requestExpiryDays.toLong()),
                    txId = it.txId,
                )
            }

        return (unreported + reported).sortedByDescending { it.requestedAt ?: 0 }
    }
}
