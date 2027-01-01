package io.horizontalsystems.walletkit.testutil

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.TransactionValue
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource

internal val fakeTransactionSource = TransactionSource(
    Blockchain(BlockchainType.Tron, "Tron", null),
    Account("id", "name", AccountType.Mnemonic(listOf("word"), ""), AccountOrigin.Created, 0),
    null
)

// Pending while it has no block height, as a record of any chain is
internal class FakeTransactionRecord(
    uid: String,
    timestamp: Long,
    blockHeight: Int? = 90,
    spam: Boolean = false,
    override val mainValue: TransactionValue? = null,
) : TransactionRecord(
    uid = uid,
    transactionHash = uid,
    transactionIndex = 0,
    blockHeight = blockHeight,
    confirmationsThreshold = 1,
    timestamp = timestamp,
    spam = spam,
    source = fakeTransactionSource,
)
