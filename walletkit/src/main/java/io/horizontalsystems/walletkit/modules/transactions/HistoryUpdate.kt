package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord

/**
 * What an update of the history does to a list of transactions.
 *
 * @param items the rows of the list from now on
 * @param recordUids the records of this update, for the next one to tell which are new
 * @param loadNext whether to ask for the next page: the update brought only suspicious
 * transfers, or every transfer loaded so far is hidden
 * @param nothingToShowYet whether the list is empty and waits for that next page. Shown empty,
 * it would say that there are no transactions.
 */
internal class HistoryUpdate(
    val items: List<TransactionItem>,
    val recordUids: Set<String>,
    val loadNext: Boolean,
    val nothingToShowYet: Boolean,
)

/**
 * @param shownItems the rows of the list now
 * @param knownUids the records of the update before, [HistoryUpdate.recordUids]. An update
 * with fewer records than that is a history that started over from its first page, after a
 * reload or another filter: nothing is known in it. This is read from the update itself and
 * not left to whoever restarts the history, because an update of the old history can still
 * arrive after the restart and before the new first page.
 * @param records the history as loaded so far
 * @param hideSpam whether suspicious transfers are left out
 * @param lastBlockInfo the chain's height now, for a row whose record is replaced. A row
 * keeps the height it was made at while its record does not change with the height, as a
 * pending one does not. When that record then gets its block, the old height would show it
 * as not yet confirmed until the next block comes, which on Bitcoin is ten minutes.
 * @param newItem makes the row of a record that has none yet
 */
internal fun historyUpdate(
    shownItems: List<TransactionItem>,
    knownUids: Set<String>,
    records: List<TransactionRecord>,
    hideSpam: Boolean,
    lastBlockInfo: (TransactionRecord) -> LastBlockInfo? = { null },
    newItem: (TransactionRecord) -> TransactionItem,
): HistoryUpdate {
    val items = mutableListOf<TransactionItem>()
    val newRecords = mutableListOf<TransactionRecord>()
    val known = if (records.size < knownUids.size) emptySet() else knownUids

    records.forEach { record ->
        // Not by having a row: a hidden suspicious transfer never gets one, and would count as
        // new in every update
        if (record.uid !in known) {
            newRecords.add(record)
        }

        // A record that is in another coin now gets a new row: the value in the currency was of the old one
        val shownItem = shownItems.find { it.record == record && it.record.mainValue?.coin == record.mainValue?.coin }

        if (record.spam && hideSpam) return@forEach

        val row = shownItem?.copy(record = record, lastBlockInfo = lastBlockInfo(record) ?: shownItem.lastBlockInfo)
        items.add(row ?: newItem(record))
    }

    val onlySpamIsNew = newRecords.isNotEmpty() && newRecords.all { it.spam }
    // Nothing to show, and transfers that are hidden: there may be rows further on, and a
    // list without rows cannot be scrolled to ask for them. This does not go by what was
    // known, so it holds for a history that started over in whatever order its updates come.
    val allIsHidden = items.isEmpty() && records.isNotEmpty()
    val loadNext = onlySpamIsNew || allIsHidden

    return HistoryUpdate(
        items = items,
        recordUids = records.mapTo(HashSet()) { it.uid },
        loadNext = loadNext,
        // An update that adds no row may still change one, such as a send that got confirmed,
        // so only a list that was empty and stays empty waits
        nothingToShowYet = loadNext && items.isEmpty() && shownItems.isEmpty(),
    )
}
