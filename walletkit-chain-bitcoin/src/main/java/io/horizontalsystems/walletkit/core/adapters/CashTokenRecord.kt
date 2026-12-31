package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.bitcoincore.models.TransactionInfo
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinIncomingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinOutgoingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.bitcoin.BitcoinTransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import java.math.BigDecimal

/**
 * The record of a transaction in the wallet of [token], or null when it does not belong there. Without a token it is
 * the record in the list of all wallets, which has every transaction once.
 */
internal fun BitcoinCashAdapter.record(transaction: TransactionInfo, token: Token?): BitcoinTransactionRecord? {
    val category = (token?.type as? TokenType.CashToken)?.category
    if (category != null) {
        return transaction.cashTokenTransfer(category)?.let {
            val to = it.to?.let { address -> BitcoinCashAdapter.tokenAware(address) }
            transactionRecord(transaction, token, it.type, BigDecimal(it.amount).movePointLeft(token.decimals), to)
        }
    }

    val knownToken = transaction.cashTokenCategories.firstNotNullOfOrNull(addedToken)
    return when {
        knownToken == null -> transactionRecord(transaction)
        token == null -> record(transaction, knownToken)
        transaction.movesCoins -> transactionRecord(transaction)
        else -> null
    }
}

internal fun BitcoinTransactionRecord.matches(transactionType: FilterTransactionType) = when (transactionType) {
    FilterTransactionType.All -> true
    FilterTransactionType.Incoming -> this is BitcoinIncomingTransactionRecord || this is BitcoinOutgoingTransactionRecord && sentToSelf
    FilterTransactionType.Outgoing -> this is BitcoinOutgoingTransactionRecord
    FilterTransactionType.Swap,
    FilterTransactionType.Approve -> false
}
