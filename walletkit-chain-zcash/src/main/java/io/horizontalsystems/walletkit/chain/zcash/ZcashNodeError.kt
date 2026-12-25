package io.horizontalsystems.walletkit.chain.zcash

import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter.ZcashSubmitException
import io.horizontalsystems.walletkit.core.chain.NodeError

/**
 * Whether a failed Zcash send was the server's failure. A proposal is built from the wallet's
 * own data, so only the submission reaches the server: when that call fails the transaction
 * is already built and kept by the wallet, and it may have been received, or be sent again by
 * the wallet later. The same holds for a refusal that is not final: the wallet submits that
 * transaction again. A transaction refused for good is not a server failure.
 *
 * A refusal after an earlier transaction of the same transfer was taken is not one either, but
 * part of the transfer is out, so the screen must not offer the send again.
 */
internal fun zcashNodeError(error: Throwable): NodeError? =
    generateSequence(error) { it.cause }
        .filterIsInstance<ZcashSubmitException>()
        .firstOrNull()
        ?.takeIf { it.grpcError || it.partlySent }
        ?.let { NodeError(preBroadcast = false, transactionHash = it.transactionHash, partlySent = it.partlySent) }
