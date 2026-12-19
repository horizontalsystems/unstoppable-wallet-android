package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import cash.z.ecc.android.sdk.model.ZcashNetwork

/** Confirmation progress of the funds in a link's temporary wallet. */
internal object PrepaidLinkConfirmations {

    // The SDK treats a link's funds as spendable once they are this many blocks deep.
    const val REQUIRED = 10
    private const val BLOCK_SECONDS = 75
    private const val SECONDS_PER_MINUTE = 60

    private const val QUERY = "SELECT (SELECT MAX(height) FROM blocks) - MAX(mined_height) + 1 " +
        "FROM transactions WHERE mined_height IS NOT NULL"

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

    /** Minutes until [confirmations] reaches [REQUIRED], at the target block time. */
    fun minutesLeft(confirmations: Int): Int {
        val seconds = (REQUIRED - confirmations).coerceAtLeast(0) * BLOCK_SECONDS
        return (seconds + SECONDS_PER_MINUTE - 1) / SECONDS_PER_MINUTE
    }

    const val RECHECK_MS = BLOCK_SECONDS * 1_000L
}
