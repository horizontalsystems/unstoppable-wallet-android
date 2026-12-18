package io.horizontalsystems.walletkit.entities.transactionrecords.thorchain

import io.horizontalsystems.walletkit.entities.TransactionValue
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource

class ThorchainOutgoingTransactionRecord(
    uid: String,
    transactionHash: String,
    blockHeight: Int?,
    timestamp: Long,
    fee: TransactionValue?,
    failed: Boolean,
    val value: TransactionValue,
    val to: String?,
    val sentToSelf: Boolean,
    memo: String?,
    source: TransactionSource,
    // a transfer to RUNEBond asking a node operator to whitelist this address as a bond provider
    val whitelistRequest: Boolean = false,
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
}
