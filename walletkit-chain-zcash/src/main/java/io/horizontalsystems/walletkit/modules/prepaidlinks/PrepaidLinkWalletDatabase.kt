package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import cash.z.ecc.android.sdk.model.ZcashNetwork
import java.io.File

/**
 * Read-only access to the SDK's database of a link's temporary wallet, which exists while that
 * link's redeemer is open. The schema is private to the SDK, which offers no public read of note
 * depths or nullifiers; a query that does not fit the schema returns null.
 */
internal object PrepaidLinkWalletDatabase {

    fun <T> read(context: Context, alias: String, network: ZcashNetwork, query: (SQLiteDatabase) -> T): T? = runCatching {
        val file = File(context.noBackupFilesDir, "co.electricoin.zcash/${alias}_${network.networkName}_data.sqlite3")
        if (!file.exists()) return@runCatching null
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use(query)
    }.getOrNull()
}
