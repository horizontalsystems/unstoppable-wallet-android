package io.horizontalsystems.walletkit.entities.transactionrecords.thorchain

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.entities.TransactionValue
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource

// RUNE added to (Bond) or returned from (Unbond) a node's bond
class ThorchainBondTransactionRecord(
    uid: String,
    transactionHash: String,
    blockHeight: Int?,
    timestamp: Long,
    fee: TransactionValue?,
    failed: Boolean,
    val value: TransactionValue,
    val nodeAddress: String,
    val direction: Direction,
    // An unbond a node operator made for another bond provider: the address the RUNE was
    // returned to. Null when the wallet acted on its own bond.
    val recipient: String? = null,
    memo: String?,
    source: TransactionSource
) : ThorchainTransactionRecord(
    uid = uid,
    transactionHash = transactionHash,
    blockHeight = blockHeight,
    timestamp = timestamp,
    fee = fee,
    failed = failed,
    memo = memo,
    source = source
) {
    override val mainValue = value

    enum class Direction(val title: Int, val icon: Int) {
        Bond(R.string.Transactions_Bond, R.drawable.lock_24),
        Unbond(R.string.Transactions_Unbond, R.drawable.unlock_24),
    }
}
