package io.horizontalsystems.walletkit.core.storage

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

/**
 * A public key, an extended public key or the fingerprint of an account, none of which may be
 * logged. An extended public key reveals every address of its account. The fingerprint is an
 * unsalted SHA-512 of the secret, the same value as the id of a backup: it does not reveal the
 * secret, but whoever holds the words and this database can guess a passphrase against it
 * fast.
 *
 * @param keyRef the encoded `KeyRef`, or the fingerprint's own key.
 */
@Entity(primaryKeys = ["accountId", "keyRef", "kind"])
class AccountPublicKeyRecord(
    val accountId: String,
    val keyRef: String,
    val kind: String,
    val value: ByteArray,
)

@Dao
interface AccountPublicKeysDao {

    @Query("SELECT value FROM AccountPublicKeyRecord WHERE accountId = :accountId AND keyRef = :keyRef AND kind = :kind")
    fun value(accountId: String, keyRef: String, kind: String): ByteArray?

    @Query("SELECT * FROM AccountPublicKeyRecord WHERE accountId = :accountId")
    fun records(accountId: String): List<AccountPublicKeyRecord>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(records: List<AccountPublicKeyRecord>)

    @Query("SELECT COUNT(*) FROM AccountRecord WHERE id = :accountId AND deleted = 0")
    fun accountCount(accountId: String): Int

    @Query("DELETE FROM AccountPublicKeyRecord WHERE accountId = :accountId")
    fun delete(accountId: String)

    /** Deletes the rows of the accounts that have no record, or a deleted one. */
    @Query("DELETE FROM AccountPublicKeyRecord WHERE accountId NOT IN (SELECT id FROM AccountRecord WHERE deleted = 0)")
    fun deleteOrphans()

    @Query("DELETE FROM AccountPublicKeyRecord")
    fun clear()
}
