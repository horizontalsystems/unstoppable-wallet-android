package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.testutil.FakeTransactionRecord
import io.horizontalsystems.walletkit.testutil.fakeTransactionSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class TransactionAdapterWrapperTest {

    private class Adapter : ITransactionsAdapter {
        @Volatile
        var history = listOf<TransactionRecord>()
        val updates = MutableSharedFlow<List<TransactionRecord>>()

        // A read takes the history as it is when it starts and gives it once this is completed
        @Volatile
        var readEnd: CompletableDeferred<Unit>? = null
        val readStarted = CompletableDeferred<Unit>()

        override val explorerTitle = ""
        override val transactionsState: AdapterState = AdapterState.Synced
        override val transactionsStateUpdatedFlow: Flow<Unit> = emptyFlow()
        override val lastBlockInfo: LastBlockInfo? = null
        override val lastBlockUpdatedFlow: Flow<Unit> = emptyFlow()

        override suspend fun getTransactions(
            from: TransactionRecord?,
            token: Token?,
            limit: Int,
            transactionType: FilterTransactionType,
            address: String?,
        ): List<TransactionRecord> {
            val read = history
            readStarted.complete(Unit)
            readEnd?.await()

            return read.drop(read.indexOf(from) + 1).take(limit)
        }

        override fun getTransactionRecordsFlow(
            token: Token?,
            transactionType: FilterTransactionType,
            address: String?,
        ): Flow<List<TransactionRecord>> = updates

        override fun getTransactionUrl(transactionHash: String) = ""
    }

    private val received = FakeTransactionRecord("received", 1)
    private val pending = FakeTransactionRecord("sent", 2, blockHeight = null)
    private val confirmed = FakeTransactionRecord("sent", 2, blockHeight = 101)

    private fun wrapper(adapter: Adapter) = TransactionAdapterWrapper(
        adapter,
        TransactionWallet(null, fakeTransactionSource, null),
        FilterTransactionType.All,
        null
    )

    // Changes the history and waits until the wrapper has announced it
    private suspend fun Adapter.update(wrapper: TransactionAdapterWrapper, history: List<TransactionRecord>) = coroutineScope {
        updates.subscriptionCount.first { it > 0 }
        val announced = async(start = CoroutineStart.UNDISPATCHED) { wrapper.updatedFlow.first() }

        this@update.history = history
        updates.emit(history)
        announced.await()
    }

    @Test
    fun `a confirmation that arrives while the history is read is not lost`() = runBlocking {
        withTimeout(10_000) {
            val adapter = Adapter().apply { history = listOf(pending, received) }
            val wrapper = wrapper(adapter)

            // The read sees the pending send, then the send gets confirmed before the read ends
            val readEnd = CompletableDeferred<Unit>().also { adapter.readEnd = it }
            val read = async(Dispatchers.Default) { wrapper.get(20) }
            adapter.readStarted.await()
            adapter.update(wrapper, listOf(confirmed, received))
            readEnd.complete(Unit)
            read.await()
            adapter.readEnd = null

            // The update asks for the history again
            assertSame(confirmed, wrapper.get(20).first())

            wrapper.clear()
        }
    }

    @Test
    fun `the history is read once while it does not change`() = runBlocking {
        withTimeout(10_000) {
            val adapter = Adapter().apply { history = listOf(pending, received) }
            val wrapper = wrapper(adapter)

            assertEquals(listOf(pending, received), wrapper.get(20))

            // Not announced by an update, so not looked at
            adapter.history = listOf(confirmed, received)
            assertSame(pending, wrapper.get(20).first())

            adapter.update(wrapper, listOf(confirmed, received))
            assertSame(confirmed, wrapper.get(20).first())

            wrapper.clear()
        }
    }
}
