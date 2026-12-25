package io.horizontalsystems.walletkit.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.horizontalsystems.walletkit.core.storage.BlockchainSettingsStorage
import io.horizontalsystems.walletkit.entities.BtcRestoreMode

object Migration_40_41 : Migration(40, 41) {
    override fun migrate(db: SupportSQLiteDatabase) {
        val btcRestoreKey = BlockchainSettingsStorage.keyBtcRestore
        db.execSQL("CREATE TABLE IF NOT EXISTS `BlockchainSettingRecord` (`blockchainUid` TEXT NOT NULL, `key` TEXT NOT NULL, `value` TEXT NOT NULL, PRIMARY KEY(`blockchainUid`, `key`))")

        db.query("SELECT * FROM BlockchainSetting").use { cursor ->
            while (cursor.moveToNext()) {
                val coinTypeColumnIndex = cursor.getColumnIndex("coinType")
                val keyColumnIndex = cursor.getColumnIndex("key")
                val valueColumnIndex = cursor.getColumnIndex("value")

                if (coinTypeColumnIndex >= 0 && keyColumnIndex >= 0 && valueColumnIndex >= 0) {
                    migrateSyncModeRow(
                        db = db,
                        btcRestoreKey = btcRestoreKey,
                        coinType = cursor.getString(coinTypeColumnIndex),
                        key = cursor.getString(keyColumnIndex),
                        value = cursor.getString(valueColumnIndex),
                    )
                }
            }
        }
        db.execSQL("DROP TABLE BlockchainSetting")
        db.execSQL("DROP TABLE AccountSettingRecord")
    }

    private fun migrateSyncModeRow(
        db: SupportSQLiteDatabase,
        btcRestoreKey: String,
        coinType: String?,
        key: String?,
        value: String?,
    ) {
        if (key != "sync_mode") return
        val btcBlockchain = BtcBlockchain.fromCoinType(coinType) ?: return
        val btcRestoreMode = if (value == "Slow") BtcRestoreMode.Blockchain else BtcRestoreMode.Hybrid
        db.execSQL(
            """
                INSERT INTO BlockchainSettingRecord (`blockchainUid`,`key`,`value`) 
                VALUES ('${btcBlockchain.raw}', '$btcRestoreKey', '${btcRestoreMode.raw}')
                """.trimIndent()
        )
    }
}

private enum class BtcBlockchain(val raw: String) {
    Bitcoin("bitcoin"),
    BitcoinCash("bitcoinCash"),
    Litecoin("litecoin"),
    Dash("dash");

    companion object {
        fun fromCoinType(coinType: String?): BtcBlockchain? = entries.firstOrNull { it.raw == coinType }
    }
}
