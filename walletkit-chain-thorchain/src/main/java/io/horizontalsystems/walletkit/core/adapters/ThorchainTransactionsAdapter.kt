package io.horizontalsystems.walletkit.core.adapters

import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.core.managers.ThorchainKitWrapper
import io.horizontalsystems.walletkit.core.managers.toAdapterState
import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainBondTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainIncomingTransactionRecord
import io.horizontalsystems.walletkit.entities.transactionrecords.thorchain.ThorchainOutgoingTransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.thorchainkit.network.Network
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class ThorchainTransactionsAdapter(
    thorchainKitWrapper: ThorchainKitWrapper,
    private val transactionConverter: ThorchainTransactionConverter,
) : ITransactionsAdapter {
    private val thorchainKit = thorchainKitWrapper.thorchainKit

    private val isMaya = thorchainKit.network == Network.MayaMainnet

    override val explorerTitle = if (isMaya) "MayaScan" else "RuneScan"

    override val transactionsState: AdapterState
        get() = thorchainKit.transactionsSyncState.toAdapterState()

    override val transactionsStateUpdatedFlow: Flow<Unit>
        get() = thorchainKit.transactionsSyncStateFlow.map {}

    override val lastBlockInfo: LastBlockInfo?
        get() = thorchainKit.lastBlockHeight.takeIf { it > 0 }?.let { LastBlockInfo(it.toInt()) }

    override val lastBlockUpdatedFlow: Flow<Unit>
        get() = thorchainKit.lastBlockHeightFlow.map {}

    override suspend fun getTransactions(
        from: TransactionRecord?,
        token: Token?,
        limit: Int,
        transactionType: FilterTransactionType,
        address: String?,
    ): List<TransactionRecord> {
        return thorchainKit.getTransactions(fromTimestamp = from?.timestamp)
            .flatMap { transactionConverter.convert(it) }
            .filter { matches(it, token, transactionType, address) }
            .take(limit)
    }

    override fun getTransactionRecordsFlow(
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Flow<List<TransactionRecord>> {
        return thorchainKit.transactionsFlow.map { transactions ->
            transactions
                .flatMap { transactionConverter.convert(it) }
                .filter { matches(it, token, transactionType, address) }
        }
    }

    private fun matches(
        record: TransactionRecord,
        token: Token?,
        transactionType: FilterTransactionType,
        address: String?,
    ): Boolean {
        val typeMatches = when (transactionType) {
            FilterTransactionType.All -> true
            FilterTransactionType.Incoming -> record is ThorchainIncomingTransactionRecord
            FilterTransactionType.Outgoing -> record is ThorchainOutgoingTransactionRecord
            FilterTransactionType.Swap,
            FilterTransactionType.Approve -> false
        }
        if (!typeMatches) return false

        if (token != null && record.mainValue?.let { it.coinUid == token.coin.uid } != true) {
            return false
        }

        return address == null || counterparty(record).equals(address, ignoreCase = true)
    }

    // the other side of the record: who paid, who was paid, or the node bonded to
    private fun counterparty(record: TransactionRecord): String? = when (record) {
        is ThorchainIncomingTransactionRecord -> record.from
        is ThorchainOutgoingTransactionRecord -> record.to
        is ThorchainBondTransactionRecord -> record.nodeAddress
        else -> null
    }

    override fun getTransactionUrl(transactionHash: String): String {
        return if (isMaya) {
            "https://www.mayascan.org/tx/$transactionHash"
        } else {
            "https://runescan.io/tx/$transactionHash"
        }
    }
}
