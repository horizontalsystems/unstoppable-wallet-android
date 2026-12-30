package io.horizontalsystems.walletkit.modules.multiswap.sendtransaction

import io.horizontalsystems.nearkit.NearKit
import io.horizontalsystems.nearkit.transaction.TransactionSender.SendError
import io.horizontalsystems.walletkit.core.ISendNearAdapter
import io.horizontalsystems.walletkit.core.NearSendEstimate
import io.horizontalsystems.walletkit.core.signing.AccountSignerError
import io.horizontalsystems.walletkit.core.signing.NearSignerAdapter
import kotlinx.coroutines.CancellationException

/**
 * Sends and returns the transaction hash.
 *
 * Past signing, the kit keeps a transaction that may have reached a node as pending, and it
 * resolves in the history; reporting a failure would invite a second send. So a failed
 * broadcast that left a new pending transaction counts as sent.
 */
internal suspend fun ISendNearAdapter.sendOrFindPending(
    data: SendTransactionData.Near,
    estimate: NearSendEstimate,
): String {
    val pendingBefore = pendingTransactionHashes

    return runCatching { send(data.amount, data.address, data.memo, estimate) }.getOrElse { error ->
        val newPending = if (error.mayFollowBroadcast()) pendingTransactionHashes - pendingBefore else emptySet()
        newPending.firstOrNull() ?: throw error
    }
}

/** A failure known to come before the broadcast: a new pending transaction is not this one. */
private fun Throwable.mayFollowBroadcast(): Boolean = when (this) {
    is CancellationException, is Error -> false
    is AccountSignerError, is NearSignerAdapter.SigningError, is NearKit.SignError -> false
    // kept as pending when the kit cannot tell whether an earlier attempt got it on chain
    is SendError -> this is SendError.Rejected
    else -> true
}
