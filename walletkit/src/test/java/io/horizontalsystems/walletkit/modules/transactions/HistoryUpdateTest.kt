package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.marketkit.models.Blockchain
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Coin
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.marketkit.models.TokenType
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.TransactionValue
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.testutil.FakeTransactionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class HistoryUpdateTest {

    // The height the wallet was at when the rows were made
    private val lastBlockInfo = LastBlockInfo(100)

    private fun record(uid: String, timestamp: Long, blockHeight: Int? = 90, spam: Boolean = false) =
        FakeTransactionRecord(uid, timestamp, blockHeight, spam)

    private fun fakeToken(uid: String) =
        Token(Coin(uid, uid, uid), Blockchain(BlockchainType.BitcoinCash, "Bitcoin Cash", null), TokenType.Native, 8)

    private fun item(record: TransactionRecord) = TransactionItem(record, null, lastBlockInfo)

    private fun first(records: List<TransactionRecord>, hideSpam: Boolean = true) =
        historyUpdate(listOf(), setOf(), records, hideSpam, newItem = ::item)

    private fun HistoryUpdate.next(records: List<TransactionRecord>, hideSpam: Boolean = true) =
        historyUpdate(items, recordUids, records, hideSpam, newItem = ::item)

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
    // first time
    @Test
    fun `a first page of hidden suspicious transfers asks for the next page after a restart`() {
        val firstPage = listOf(record("dust-2", 3, spam = true), record("dust-1", 2, spam = true))
        val received = record("received", 1)
        val shown = first(firstPage).next(firstPage + received)
        assertEquals(listOf("received"), shown.uids())

        val restarted = shown.next(firstPage)

        assertTrue(restarted.loadNext)
        assertEquals(listOf<String>(), restarted.uids())
    }

    // An update of the old history can still arrive after the restart, before the new first
    // page, and bring back everything that was known. The first page is told from it by
    // being shorter, whatever order the two come in
    @Test
    fun `a late update of the old history does not keep the restarted one from loading on`() {
        val firstPage = listOf(record("dust-2", 3, spam = true), record("dust-1", 2, spam = true))
        val received = record("received", 1)
        val oldHistory = firstPage + received

        // the services forget what was known, then the old history comes once more
        val lateUpdate = historyUpdate(listOf(), setOf(), oldHistory, true, newItem = ::item)
        val restarted = lateUpdate.next(firstPage)

        assertTrue(restarted.loadNext)
    }

    // The old history's last update and the new first page can hold the very same hidden
    // transfers, so nothing is new and nothing is shorter. The list is empty and hides
    // transfers, and that alone asks for the next page
    @Test
    fun `a first page of known hidden transfers still asks for the next page`() {
        val firstPage = listOf(record("dust-2", 3, spam = true), record("dust-1", 2, spam = true))

        val again = first(firstPage).next(firstPage)

        assertTrue(again.loadNext)
        assertTrue(again.nothingToShowYet)
    }

    @Test
    fun `an update of the same length with rows to show is not a restart`() {
        val page = listOf(record("received", 3), record("dust", 2, spam = true))

        assertFalse(first(page).next(page).loadNext)
    }

    @Test
    fun `a new transfer is shown without asking for the next page`() {
        val received = record("received", 1)

        val result = first(listOf(received)).next(listOf(record("sent", 2, blockHeight = null), received))

        assertEquals(listOf("sent", "received"), result.uids())
        assertFalse(result.loadNext)
    }

    @Test
    fun `a row keeps its block height when the chain's height is not known`() {
        val pending = record("sent", 1, blockHeight = null)
        val shown = listOf(TransactionItem(pending, null, LastBlockInfo(7)))

        val result = historyUpdate(shown, setOf("sent"), listOf(record("sent", 1, blockHeight = 101)), true, newItem = ::item)

        assertEquals(LastBlockInfo(7), result.items.single().lastBlockInfo)
    }

    // The new block was announced while the send was still pending, which changes nothing for
    // a pending row, so the row kept the height before it. Then the send's record comes with
    // that block. Shown at the old height it would count no confirmation until the next block
    @Test
    fun `a send that gets its block is completed at once when the chain is already there`() {
        val pending = record("sent", 1, blockHeight = null)
        val shown = listOf(TransactionItem(pending, null, LastBlockInfo(100)))
        val confirmed = record("sent", 1, blockHeight = 101)

        val stale = historyUpdate(shown, setOf("sent"), listOf(confirmed), true, newItem = ::item)
        assertNotEquals(TransactionStatus.Completed, stale.status("sent"))

        val result = historyUpdate(
            shown, setOf("sent"), listOf(confirmed), true, lastBlockInfo = { LastBlockInfo(101) }, newItem = ::item,
        )
        assertEquals(TransactionStatus.Completed, result.status("sent"))
    }

    // A payment in a token is in coins as long as the token has no wallet. When it gets one,
    // the same transaction comes as the token
    @Test
    fun `a row does not keep the value of the coin that its record was in`() {
        fun received(uid: String, amount: String) = FakeTransactionRecord(
            "received", 1, mainValue = TransactionValue.CoinValue(fakeToken(uid), BigDecimal(amount)),
        )
        val coinValue = CurrencyValue(Currency("USD", "$", 2, 0), BigDecimal("0.01"))
        val shown = listOf(TransactionItem(received("coin", "0.00001"), coinValue, lastBlockInfo))

        val sameCoin = historyUpdate(shown, setOf("received"), listOf(received("coin", "0.00001")), true, newItem = ::item)
        assertEquals(coinValue, sameCoin.items.single().currencyValue)

        val token = received("token", "25")
        val otherCoin = historyUpdate(shown, setOf("received"), listOf(token), true, newItem = ::item)
        assertSame(token, otherCoin.items.single().record)
        assertNull(otherCoin.items.single().currencyValue)
    }
}
