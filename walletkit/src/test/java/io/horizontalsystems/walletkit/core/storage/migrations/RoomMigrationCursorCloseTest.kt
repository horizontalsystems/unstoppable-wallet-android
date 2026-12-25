package io.horizontalsystems.walletkit.core.storage.migrations

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Verifies that [Migration_31_32], [Migration_40_41], and [Migration_45_46] close every SQLite
 * [Cursor] before running follow-up DML/DDL statements, when tables are empty, and when row
 * reading throws, while preserving migrated SQL writes.
 */
class RoomMigrationCursorCloseTest {

    @Test
    fun migration31To32ClosesAllThreeCursorsBeforeFollowUpMutations() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ZCASH_QUERY to listOf(mapOf("id" to "acc-1", "birthdayHeight" to "123456")),
                SETTINGS_QUERY to listOf(
                    mapOf("coinType" to "bitcoin", "key" to "derivation", "value" to "bip84"),
                ),
                FIRST_ACCOUNT_QUERY to listOf(mapOf("id" to "acc-1")),
            ),
        )

        Migration_31_32.migrate(db.asSupportSQLiteDatabase())

        assertEquals(3, db.openedCursors.size)
        assertTrue(db.openedCursors.all { it.closed })
        db.assertExecuted(
            "INSERT INTO `RestoreSettingRecord`(`accountId`, `coinId`, `key`, `value`) VALUES('acc-1', 'zcash', 'birthdayHeight', '123456')",
        )
        db.assertExecuted(
            "UPDATE `EnabledWallet` SET `coinSettingsId` = 'derivation:bip84' WHERE `coinId` = 'bitcoin'",
        )
        db.assertExecuted(
            "INSERT INTO `ActiveAccount`(`accountId`, `primaryKey`) VALUES('acc-1', 'active_account')",
        )
        db.assertClosedBefore(
            ZCASH_QUERY,
            "UPDATE `AccountRecord` SET `type` = 'mnemonic' WHERE `type` = 'zcash'",
        )
        db.assertClosedBefore(
            SETTINGS_QUERY,
            "DELETE FROM `BlockchainSetting` WHERE `key` IN('derivation', 'network_coin_type')",
        )
        db.assertClosedBefore(
            FIRST_ACCOUNT_QUERY,
            "UPDATE `AccountRecord` SET `name` = 'Wallet ' || `rowid`",
        )
    }

    @Test
    fun migration31To32ClosesCursorWhenRowReadFails() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ZCASH_QUERY to listOf(mapOf("id" to "acc-1", "birthdayHeight" to "123456")),
            ),
            failOnReadQuery = ZCASH_QUERY,
        )

        assertThrows(IllegalStateException::class.java) {
            Migration_31_32.migrate(db.asSupportSQLiteDatabase())
        }

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
    }

    @Test
    fun migration31To32ClosesAllThreeCursorsWhenTablesAreEmpty() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ZCASH_QUERY to emptyList(),
                SETTINGS_QUERY to emptyList(),
                FIRST_ACCOUNT_QUERY to emptyList(),
            ),
        )

        Migration_31_32.migrate(db.asSupportSQLiteDatabase())

        assertEquals(3, db.openedCursors.size)
        assertTrue(db.openedCursors.all { it.closed })
    }

    @Test
    fun migration40To41ClosesCursorBeforeDroppingLegacyTables() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ALL_SETTINGS_QUERY to listOf(
                    mapOf("coinType" to "bitcoin", "key" to "sync_mode", "value" to "Slow"),
                    mapOf("coinType" to "litecoin", "key" to "sync_mode", "value" to "Fast"),
                ),
            ),
        )

        Migration_40_41.migrate(db.asSupportSQLiteDatabase())

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
        db.assertExecuted(
            """
                INSERT INTO BlockchainSettingRecord (`blockchainUid`,`key`,`value`) 
                VALUES ('bitcoin', 'btc-restore', 'blockchain')
                """.trimIndent(),
        )
        db.assertExecuted(
            """
                INSERT INTO BlockchainSettingRecord (`blockchainUid`,`key`,`value`) 
                VALUES ('litecoin', 'btc-restore', 'hybrid')
                """.trimIndent(),
        )
        db.assertClosedBefore(ALL_SETTINGS_QUERY, "DROP TABLE BlockchainSetting")
        db.assertClosedBefore(ALL_SETTINGS_QUERY, "DROP TABLE AccountSettingRecord")
    }

    @Test
    fun migration40To41ClosesCursorWhenRowReadFails() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ALL_SETTINGS_QUERY to listOf(
                    mapOf("coinType" to "bitcoin", "key" to "sync_mode", "value" to "Slow"),
                ),
            ),
            failOnReadQuery = ALL_SETTINGS_QUERY,
        )

        assertThrows(IllegalStateException::class.java) {
            Migration_40_41.migrate(db.asSupportSQLiteDatabase())
        }

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
    }

    @Test
    fun migration40To41ClosesCursorWhenTableIsEmpty() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(ALL_SETTINGS_QUERY to emptyList()),
        )

        Migration_40_41.migrate(db.asSupportSQLiteDatabase())

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
    }

    @Test
    fun migration45To46ClosesWalletsCursorBeforeUpdatingAndRenamingTable() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ENABLED_WALLET_QUERY to listOf(mapOf("coinId" to "bitcoin")),
            ),
        )

        Migration_45_46.migrate(db.asSupportSQLiteDatabase())

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
        db.assertExecuted(
            "UPDATE EnabledWallet SET `coinId` = 'bitcoin|native' WHERE `coinId` = 'bitcoin'",
        )
        db.assertClosedBefore(
            ENABLED_WALLET_QUERY,
            "UPDATE EnabledWallet SET `coinId` = 'bitcoin|native' WHERE `coinId` = 'bitcoin'",
        )
        db.assertClosedBefore(
            ENABLED_WALLET_QUERY,
            "ALTER TABLE EnabledWallet RENAME TO TempEnabledWallet",
        )
    }

    @Test
    fun migration45To46ClosesWalletsCursorWhenRowReadFails() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(
                ENABLED_WALLET_QUERY to listOf(mapOf("coinId" to "bitcoin")),
            ),
            failOnReadQuery = ENABLED_WALLET_QUERY,
        )

        assertThrows(IllegalStateException::class.java) {
            Migration_45_46.migrate(db.asSupportSQLiteDatabase())
        }

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
    }

    @Test
    fun migration45To46ClosesWalletsCursorWhenTableIsEmpty() {
        val db = MigrationTestDatabase(
            rowsByQuery = mapOf(ENABLED_WALLET_QUERY to emptyList()),
        )

        Migration_45_46.migrate(db.asSupportSQLiteDatabase())

        assertEquals(1, db.openedCursors.size)
        assertTrue(db.openedCursors.single().closed)
    }

    private sealed interface Event {
        data class Query(val sql: String) : Event
        data class ExecSql(val sql: String) : Event
        data class Close(val sql: String) : Event
    }

    private class TrackedCursor(
        private val sql: String,
        private val columnNames: List<String>,
        private val rows: List<Map<String, String>>,
        private val events: MutableList<Event>,
        private val failOnRead: Boolean,
    ) {
        var closed: Boolean = false
            private set

        private var position: Int = -1

        fun asCursor(): Cursor = Proxy.newProxyInstance(
            Cursor::class.java.classLoader,
            arrayOf(Cursor::class.java),
        ) { proxy, method, args ->
            handleCursorCall(proxy, method.name, args)
        } as Cursor

        private fun handleCursorCall(proxy: Any, methodName: String, args: Array<Any?>?): Any? = when (methodName) {
            "moveToNext" -> {
                position += 1
                position < rows.size
            }
            "getColumnIndex" -> columnNames.indexOf(args?.get(0) as String)
            "getString" -> readStringColumn(args?.get(0) as Int)
            "close" -> {
                closed = true
                events.add(Event.Close(sql))
                Unit
            }
            "isClosed" -> closed
            "toString" -> "TrackedCursor($sql)"
            "hashCode" -> System.identityHashCode(proxy)
            "equals" -> proxy === args?.firstOrNull()
            else -> throw UnsupportedOperationException("Unexpected Cursor call: $methodName")
        }

        private fun readStringColumn(columnIndex: Int): String? {
            check(!failOnRead) { "Simulated cursor read failure for $sql" }
            check(position in rows.indices) { "Cursor read out of bounds at position $position for $sql" }
            return rows[position][columnNames[columnIndex]]
        }
    }

    private class MigrationTestDatabase(
        private val rowsByQuery: Map<String, List<Map<String, String>>>,
        private val columnsByQuery: Map<String, List<String>> = DEFAULT_COLUMNS_BY_QUERY,
        private val failOnReadQuery: String? = null,
    ) {
        val openedCursors = mutableListOf<TrackedCursor>()
        val events = mutableListOf<Event>()

        fun assertExecuted(execSql: String) {
            assertTrue("Expected SQL execution: $execSql", events.contains(Event.ExecSql(execSql)))
        }

        fun assertClosedBefore(querySql: String, execSql: String) {
            val closeIndex = events.indexOf(Event.Close(querySql))
            val execIndex = events.indexOf(Event.ExecSql(execSql))
            assertTrue("Expected $querySql to close before $execSql", closeIndex >= 0 && closeIndex < execIndex)
        }

        fun asSupportSQLiteDatabase(): SupportSQLiteDatabase = Proxy.newProxyInstance(
            SupportSQLiteDatabase::class.java.classLoader,
            arrayOf(SupportSQLiteDatabase::class.java),
        ) { proxy, method, args ->
            when (method.name) {
                "query" -> handleQuery(args[0] as String)
                "execSQL" -> {
                    events.add(Event.ExecSql(args[0] as String))
                    Unit
                }
                "toString" -> "MigrationTestDatabase"
                "hashCode" -> System.identityHashCode(proxy)
                "equals" -> proxy === args?.firstOrNull()
                else -> throw UnsupportedOperationException("Unexpected SupportSQLiteDatabase call: ${method.name}")
            }
        } as SupportSQLiteDatabase

        private fun handleQuery(sql: String): Cursor {
            val rows = rowsByQuery[sql] ?: error("Unexpected SQL query: $sql")
            val columnNames = columnsByQuery[sql] ?: error("Missing schema columns for SQL query: $sql")
            events.add(Event.Query(sql))
            val tracked = TrackedCursor(sql, columnNames, rows, events, failOnRead = sql == failOnReadQuery)
            openedCursors.add(tracked)
            return tracked.asCursor()
        }
    }

    private companion object {
        const val ZCASH_QUERY = "SELECT * FROM AccountRecord WHERE type = 'zcash'"
        const val SETTINGS_QUERY = "SELECT * FROM BlockchainSetting WHERE key IN('derivation', 'network_coin_type')"
        const val FIRST_ACCOUNT_QUERY = "SELECT id FROM AccountRecord ORDER BY rowid LIMIT 1"
        const val ALL_SETTINGS_QUERY = "SELECT * FROM BlockchainSetting"
        const val ENABLED_WALLET_QUERY = "SELECT * FROM EnabledWallet"

        val DEFAULT_COLUMNS_BY_QUERY = mapOf(
            ZCASH_QUERY to listOf("id", "birthdayHeight"),
            SETTINGS_QUERY to listOf("coinType", "key", "value"),
            FIRST_ACCOUNT_QUERY to listOf("id"),
            ALL_SETTINGS_QUERY to listOf("coinType", "key", "value"),
            ENABLED_WALLET_QUERY to listOf("coinId"),
        )
    }
}
