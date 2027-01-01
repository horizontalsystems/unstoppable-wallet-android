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
 * The record of a transaction in the wallet of [token] under a filter, or null when it does not belong there. Without a
 * token it is the record in the list of all wallets, which has every transaction once.
 */
internal fun BitcoinCashAdapter.record(
    transaction: TransactionInfo,
    token: Token?,
    transactionType: FilterTransactionType = FilterTransactionType.All,
): BitcoinTransactionRecord? = records(transaction, token).find { it.matches(transactionType) }

/** What the transaction moved in the wallet of [token], or in all wallets with the tokens before the coins. */
private fun BitcoinCashAdapter.records(transaction: TransactionInfo, token: Token?): List<BitcoinTransactionRecord> {
    if (token?.type is TokenType.CashToken) return listOfNotNull(tokenRecord(transaction, token))

    val addedTokens = transaction.cashTokenCategories.mapNotNull(addedToken)
    val tokenRecords = if (token == null) addedTokens.mapNotNull { tokenRecord(transaction, it) } else listOf()
    val movesCoins = addedTokens.isEmpty() || transaction.movesCoins

    return if (movesCoins) tokenRecords + transactionRecord(transaction) else tokenRecords
}

private fun BitcoinCashAdapter.tokenRecord(transaction: TransactionInfo, token: Token): BitcoinTransactionRecord? {
    val category = (token.type as? TokenType.CashToken)?.category ?: return null

    return transaction.cashTokenTransfer(category)?.let {
        val to = it.to?.let { address -> BitcoinCashAdapter.tokenAware(address) }
        transactionRecord(transaction, token, it.type, BigDecimal(it.amount).movePointLeft(token.decimals), to)
    }
}

internal fun BitcoinTransactionRecord.matches(transactionType: FilterTransactionType) = when (transactionType) {
    FilterTransactionType.All -> true
    FilterTransactionType.Incoming -> this is BitcoinIncomingTransactionRecord || this is BitcoinOutgoingTransactionRecord && sentToSelf
    FilterTransactionType.Outgoing -> this is BitcoinOutgoingTransactionRecord
    FilterTransactionType.Swap,
    FilterTransactionType.Approve -> false
}
