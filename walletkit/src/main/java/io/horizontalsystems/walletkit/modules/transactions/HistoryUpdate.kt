package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord

/**
 * What an update of the history does to a list of transactions.
 *
 * @param items the rows of the list from now on
 * @param recordUids the records of this update, for the next one to tell which are new
 * @param loadNext whether to ask for the next page: the update brought only suspicious transfers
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
 * @param knownUids the records of the update before, [HistoryUpdate.recordUids]
 * @param records the history as loaded so far
 * @param hideSpam whether suspicious transfers are left out
 * @param newItem makes the row of a record that has none yet
 */
internal fun historyUpdate(
    shownItems: List<TransactionItem>,
    knownUids: Set<String>,
    records: List<TransactionRecord>,
    hideSpam: Boolean,
    newItem: (TransactionRecord) -> TransactionItem,
): HistoryUpdate {
    val items = mutableListOf<TransactionItem>()
    val newRecords = mutableListOf<TransactionRecord>()

    records.forEach { record ->
        // Not by having a row: a hidden suspicious transfer never gets one, and would count as
        // new in every update
        if (record.uid !in knownUids) {
            newRecords.add(record)
        }

        val shownItem = shownItems.find { it.record == record }

        if (record.spam && hideSpam) return@forEach

        items.add(shownItem?.copy(record = record) ?: newItem(record))
    }

    val onlySpamIsNew = newRecords.isNotEmpty() && newRecords.all { it.spam }

    return HistoryUpdate(
        items = items,
        recordUids = records.mapTo(HashSet()) { it.uid },
        loadNext = onlySpamIsNew,
        // An update that adds no row may still change one, such as a send that got confirmed,
        // so only a list that was empty and stays empty waits
        nothingToShowYet = onlySpamIsNew && items.isEmpty() && shownItems.isEmpty(),
    )
}
