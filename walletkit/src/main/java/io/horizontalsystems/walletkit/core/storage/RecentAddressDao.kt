package io.horizontalsystems.walletkit.core.storage

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import io.horizontalsystems.walletkit.entities.RecentAddress
import io.horizontalsystems.marketkit.models.BlockchainType

@Dao
interface RecentAddressDao {

    @Query("SELECT * FROM RecentAddress WHERE accountId = :accountId AND blockchainType = :blockchainType ORDER BY timestamp DESC, rowid DESC")
    fun getAll(accountId: String, blockchainType: BlockchainType): List<RecentAddress>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insert(recentAddress: RecentAddress)

    @Query("DELETE FROM RecentAddress WHERE accountId = :accountId AND blockchainType = :blockchainType AND address IN (:addresses)")
    fun delete(accountId: String, blockchainType: BlockchainType, addresses: List<String>)

    /** Puts [recentAddress] first and drops [obsolete], the rows it replaces or pushes out. */
    @Transaction
    fun replace(recentAddress: RecentAddress, obsolete: List<String>) {
        if (obsolete.isNotEmpty()) {
            delete(recentAddress.accountId, recentAddress.blockchainType, obsolete)
        }
        insert(recentAddress)
    }

}
