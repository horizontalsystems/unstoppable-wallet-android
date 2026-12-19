package io.horizontalsystems.bankwallet

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.model.GiftCard
import cash.z.ecc.android.sdk.model.ZcashNetwork
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import io.horizontalsystems.walletkit.modules.prepaidlinks.PrepaidLinkBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Confirmation counts and redemption checks read the SDK's private wallet database by path. This
 * fails when an SDK update moves that file or drops a table or column those reads use.
 */
@RunWith(AndroidJUnit4::class)
class PrepaidLinkWalletDatabaseTest {

    // A fixed test pattern, never funded.
    private val secret = ByteArray(PrepaidLinkBuilder.SECRET_BYTES) { (it * 7 + 1).toByte() }

    @Test
    fun theSdkWalletDatabaseStillHasWhatTheChecksRead() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val card = GiftCard.parse(PrepaidLinkBuilder.build(secret, HEIGHT, null, null))
        @Suppress("DEPRECATION")
        val redeemer = GiftCardRedeemer.new(context, card, ZcashNetwork.Mainnet, LightWalletEndpoint(HOST, PORT, true), false)
        try {
            val file = File(context.noBackupFilesDir, "co.electricoin.zcash/${redeemer.alias}_${ZcashNetwork.Mainnet.networkName}_data.sqlite3")
            // The SDK creates the database on the first check; the scan that follows isn't needed.
            val check = launch(Dispatchers.IO) { runCatching { redeemer.check() } }
            val ready = withTimeoutOrNull(DB_WAIT_MS) {
                while (!file.exists() || runCatching { readAll(file) }.isFailure) delay(POLL_MS)
            }
            check.cancel()
            assertTrue("SDK wallet database moved", file.exists())
            if (ready == null) readAll(file)
        } finally {
            redeemer.close()
            card.wipe()
        }
    }

    private fun readAll(file: File) = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
        READS.forEach { query -> db.rawQuery("$query LIMIT 0", null).close() }
    }

    private companion object {
        const val DB_WAIT_MS = 60_000L
        const val POLL_MS = 500L
        const val HEIGHT = 3_000_000L
        const val HOST = "zec.rocks"
        const val PORT = 443

        // Every table and column PrepaidLinkConfirmations and PrepaidLinkMempool query.
        val READS = listOf("SELECT height, time FROM blocks", "SELECT id_tx, mined_height FROM transactions") +
            listOf("ironwood", "orchard", "sapling").flatMap { pool ->
                listOf(
                    "SELECT nf FROM ${pool}_received_notes",
                    "SELECT transaction_id FROM ${pool}_received_note_spends",
                )
            }
    }
}
