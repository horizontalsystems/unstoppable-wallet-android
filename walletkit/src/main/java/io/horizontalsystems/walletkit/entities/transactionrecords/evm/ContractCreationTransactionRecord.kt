package io.horizontalsystems.walletkit.entities.transactionrecords.evm

import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource

class ContractCreationTransactionRecord(
    transaction: EvmTransactionInfo,
    baseToken: Token,
    source: TransactionSource,
    protected: Boolean
) : EvmTransactionRecord(transaction, baseToken, source, protected)
