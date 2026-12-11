package io.horizontalsystems.walletkit.core.storage.migrations

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

// RecentAddress held one address per account and blockchain; it now holds several, newest first.
object Migration87To88 : Migration(87, 88) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `RecentAddress` RENAME TO `RecentAddress_old`")
        db.execSQL("CREATE TABLE IF NOT EXISTS `RecentAddress` (`accountId` TEXT NOT NULL, `blockchainType` TEXT NOT NULL, `address` TEXT NOT NULL, `timestamp` INTEGER NOT NULL, PRIMARY KEY(`accountId`, `blockchainType`, `address`))")
        db.execSQL("INSERT INTO `RecentAddress` (`accountId`, `blockchainType`, `address`, `timestamp`) SELECT `accountId`, `blockchainType`, `address`, 0 FROM `RecentAddress_old`")
        db.execSQL("DROP TABLE `RecentAddress_old`")
    }
}
