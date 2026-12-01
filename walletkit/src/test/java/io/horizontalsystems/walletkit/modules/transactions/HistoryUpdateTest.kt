package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.testutil.FakeTransactionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryUpdateTest {

    // The height the wallet was at when the rows were made
    private val lastBlockInfo = LastBlockInfo(100)

    private fun record(uid: String, timestamp: Long, blockHeight: Int? = 90, spam: Boolean = false) =
        FakeTransactionRecord(uid, timestamp, blockHeight, spam)

    private fun item(record: TransactionRecord) = TransactionItem(record, null, lastBlockInfo)

    private fun first(records: List<TransactionRecord>, hideSpam: Boolean = true) =
        historyUpdate(listOf(), setOf(), records, hideSpam, ::item)

    private fun HistoryUpdate.next(records: List<TransactionRecord>, hideSpam: Boolean = true) =
        historyUpdate(items, recordUids, records, hideSpam, ::item)

    private fun HistoryUpdate.uids() = items.map { it.record.uid }

    private fun HistoryUpdate.status(uid: String): TransactionStatus? =
        items.find { it.record.uid == uid }?.let { it.record.status(it.lastBlockInfo?.height) }

    @Test
    fun `a confirmed send is no longer pending next to a hidden suspicious transfer`() {
        val received = record("received", 1)
        val dust = record("dust", 2, spam = true)
        val pending = record("sent", 3, blockHeight = null)

        // The list as it is after the send: the suspicious transfer has no row
        val shown = first(listOf(pending, dust, received))
        assertEquals(listOf("sent", "received"), shown.uids())
        assertEquals(TransactionStatus.Pending, shown.status("sent"))

        // The send gets into a block above the height the rows were made at
        val confirmed = record("sent", 3, blockHeight = 101)
        val result = shown.next(listOf(confirmed, dust, received))

        assertFalse(result.nothingToShowYet)
        assertEquals(listOf("sent", "received"), result.uids())
        assertNotEquals(TransactionStatus.Pending, result.status("sent"))
        assertSame(confirmed, result.items.first().record)
    }

    @Test
    fun `a confirmed send is no longer pending when a suspicious transfer arrives with it`() {
        val received = record("received", 1)
        val pending = record("sent", 3, blockHeight = null)
        val shown = first(listOf(pending, received))

        val confirmed = record("sent", 3, blockHeight = 101)
        val dust = record("dust", 4, blockHeight = 101, spam = true)

        listOf(true, false).forEach { hideSpam ->
            val result = shown.next(listOf(dust, confirmed, received), hideSpam)

            assertFalse(result.nothingToShowYet)
            assertNotEquals(TransactionStatus.Pending, result.status("sent"))
            assertEquals(!hideSpam, "dust" in result.uids())
        }
    }

    @Test
    fun `the next page is asked for when only suspicious transfers are new`() {
        val received = record("received", 1)

        val result = first(listOf(received)).next(listOf(record("dust", 2, spam = true), received))

        assertTrue(result.loadNext)
    }

    // A wallet announces its latest transaction again with every sync. With a hidden suspicious
    // transfer in the history, each time used to count as a new one and load another page.
    @Test
    fun `the next page is not asked for when the same history is announced again`() {
        val history = listOf(record("sent", 3), record("dust", 2, spam = true), record("received", 1))

        listOf(true, false).forEach { hideSpam ->
            val shown = first(history, hideSpam)
            assertFalse(shown.loadNext)

            val again = shown.next(history, hideSpam)

            assertFalse(again.loadNext)
            assertEquals(shown.uids(), again.uids())
        }
    }

    @Test
    fun `a suspicious transfer asks for the next page once`() {
        val received = record("received", 1)
        val withDust = listOf(record("dust", 2, spam = true), received)

        val arrived = first(listOf(received)).next(withDust)
        assertTrue(arrived.loadNext)

        assertFalse(arrived.next(withDust).loadNext)
    }

    @Test
    fun `a page of hidden suspicious transfers alone is not shown as an empty history`() {
        val dust = listOf(record("dust2", 2, spam = true), record("dust1", 1, spam = true))

        val firstPage = first(dust)
        assertTrue(firstPage.nothingToShowYet)
        assertTrue(firstPage.loadNext)

        // The next page has a transfer to show
        val secondPage = firstPage.next(dust + record("received", 0))
        assertFalse(secondPage.nothingToShowYet)
        assertEquals(listOf("received"), secondPage.uids())
    }

    @Test
    fun `rows leave the list when only hidden suspicious transfers are left`() {
        val result = first(listOf(record("received", 1))).next(listOf(record("dust", 2, spam = true)))

        assertFalse(result.nothingToShowYet)
        assertEquals(listOf<String>(), result.uids())
    }

    // A reload or another filter loads the history from its first page again. If that page
    // holds only hidden suspicious transfers, the next one has to be asked for as it was the
    // first time: the services forget what was known when the history starts over
    @Test
    fun `a first page of hidden suspicious transfers asks for the next page after a restart`() {
        val firstPage = listOf(record("dust-2", 3, spam = true), record("dust-1", 2, spam = true))
        val received = record("received", 1)
        val shown = first(firstPage).next(firstPage + received)
        assertEquals(listOf("received"), shown.uids())

        // The history starts over. With what was known kept, nothing would be new
        val stuck = shown.next(firstPage)
        assertFalse(stuck.loadNext)
        assertEquals(listOf<String>(), stuck.uids())

        // With it forgotten, the first page asks for the next one
        val restarted = historyUpdate(shown.items, setOf(), firstPage, true, ::item)
        assertTrue(restarted.loadNext)
    }

    @Test
    fun `a new transfer is shown without asking for the next page`() {
        val received = record("received", 1)

        val result = first(listOf(received)).next(listOf(record("sent", 2, blockHeight = null), received))

        assertEquals(listOf("sent", "received"), result.uids())
        assertFalse(result.loadNext)
    }

    @Test
    fun `a row keeps its rate and block height when its record is replaced`() {
        val pending = record("sent", 1, blockHeight = null)
        val shown = listOf(TransactionItem(pending, null, LastBlockInfo(7)))

        val result = historyUpdate(shown, setOf("sent"), listOf(record("sent", 1, blockHeight = 101)), true, ::item)

        assertEquals(LastBlockInfo(7), result.items.single().lastBlockInfo)
    }
}
