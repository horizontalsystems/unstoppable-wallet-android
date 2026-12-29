package io.horizontalsystems.walletkit.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// The public keys, extended public keys and fingerprint of each account that stores a secret.
object Migration88To89 : Migration(88, 89) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS `AccountPublicKeyRecord` (`accountId` TEXT NOT NULL, `keyRef` TEXT NOT NULL, `kind` TEXT NOT NULL, `value` BLOB NOT NULL, PRIMARY KEY(`accountId`, `keyRef`, `kind`))")
    }
}
