package io.horizontalsystems.walletkit.entities

import androidx.room.Entity
import io.horizontalsystems.marketkit.models.BlockchainType

@Entity(primaryKeys = ["accountId", "blockchainType", "address"])
data class RecentAddress(
    val accountId: String,
    val blockchainType: BlockchainType,
    val address: String,
    /** When the address was last sent to, in milliseconds. */
    val timestamp: Long,
)
