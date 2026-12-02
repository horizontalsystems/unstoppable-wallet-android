package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.testutil.FakeTransactionRecord
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TransactionItemTest {

    private val pending = FakeTransactionRecord("sent", 1, blockHeight = null)
    private val confirmed = FakeTransactionRecord("sent", 1, blockHeight = 101)
    private val item = TransactionItem(pending, null, LastBlockInfo(100))

    // TransactionsService hands its list to the screen through a state flow, which keeps the
    // list it has when the new one equals it
    @Test
    fun `a state flow takes the list in which a send got confirmed`() {
        val itemsFlow = MutableStateFlow(listOf(item))

        itemsFlow.value = listOf(item.copy(record = confirmed))

        val shown = itemsFlow.value.single()
        assertSame(confirmed, shown.record)
        assertNotEquals(TransactionStatus.Pending, shown.record.status(shown.lastBlockInfo?.height))
    }

    @Test
    fun `an item differs from the one of an earlier state of its transaction`() {
        assertEquals(pending, confirmed)

        assertNotEquals(item, item.copy(record = confirmed))
    }

    @Test
    fun `items of one record, rate and block height are equal`() {
        val same = TransactionItem(pending, null, LastBlockInfo(100))

        assertEquals(item, same)
        assertEquals(item.hashCode(), same.hashCode())
        assertNotEquals(item, item.copy(lastBlockInfo = LastBlockInfo(101)))
    }
}
