package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import cash.z.ecc.android.sdk.model.ZcashNetwork

/** Confirmation progress of the funds in a link's temporary wallet. */
internal object PrepaidLinkConfirmations {

    // The SDK treats a link's funds as spendable once they are this many blocks deep.
    const val REQUIRED = 10
    // The protocol's target block time, used until a link's wallet has seen enough blocks to measure it.
    private const val BLOCK_SECONDS = 75
    private const val MIN_MEASURED_BLOCKS = 3
    private const val SECONDS_PER_MINUTE = 60

    private const val QUERY = "SELECT (SELECT MAX(height) FROM blocks) - MAX(mined_height) + 1 " +
        "FROM transactions WHERE mined_height IS NOT NULL"
    private const val SPAN_QUERY = "SELECT MAX(height) - MIN(height), MAX(time) - MIN(time) FROM blocks"

    /**
     * Reads the newest funds' depth from the SDK's wallet database for [alias], which exists
     * while that link's redeemer is open. Returns 0 for funds not yet mined, null when unknown.
     */
    fun read(context: Context, alias: String, network: ZcashNetwork): Int? =
        PrepaidLinkWalletDatabase.read(context, alias, network) { db ->
            db.rawQuery(QUERY, null).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getInt(0).coerceIn(0, REQUIRED) else 0
            }
        }

    /** Average seconds per block over the blocks in [alias]'s wallet; null when it holds too few. */
    fun blockSeconds(context: Context, alias: String, network: ZcashNetwork): Int? =
        PrepaidLinkWalletDatabase.read(context, alias, network) { db ->
            db.rawQuery(SPAN_QUERY, null).use { cursor ->
                if (cursor.moveToFirst() && !cursor.isNull(0)) averageBlockSeconds(cursor.getLong(0), cursor.getLong(1)) else null
            }
        }

    /** Seconds per block over [heightSpan] blocks taking [timeSpan] seconds, or null over too few blocks. */
    fun averageBlockSeconds(heightSpan: Long, timeSpan: Long): Int? =
        if (heightSpan < MIN_MEASURED_BLOCKS || timeSpan <= 0) null else (timeSpan / heightSpan).toInt().coerceAtLeast(1)

    /** Minutes until [confirmations] reaches [REQUIRED], at [blockSeconds] per block, or the target block time. */
    fun minutesLeft(confirmations: Int, blockSeconds: Int? = null): Int {
        val seconds = (REQUIRED - confirmations).coerceAtLeast(0) * (blockSeconds ?: BLOCK_SECONDS)
        return (seconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE
    }

    const val RECHECK_MS = BLOCK_SECONDS * 1_000L
}
