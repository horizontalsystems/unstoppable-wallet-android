package io.horizontalsystems.walletkit.modules.transactions

import io.horizontalsystems.walletkit.core.Clearable
import io.horizontalsystems.walletkit.core.ITransactionsAdapter
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.contacts.model.Contact
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList

class TransactionAdapterWrapper(
    private val transactionsAdapter: ITransactionsAdapter,
    private val transactionWallet: TransactionWallet,
    private var transactionType: FilterTransactionType,
    private var contact: Contact?
) : Clearable {
    private val _updatedFlow = MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val updatedFlow: Flow<Unit> get() = _updatedFlow

    private val transactionRecords = CopyOnWriteArrayList<TransactionRecord>()
    private var allLoaded = false

    // Counts the changes of the history, so that a read can tell whether one happened under it
    private var historyVersion = 0

    private val coroutineScope = CoroutineScope(Dispatchers.Default)
    private var updatesJob: Job? = null

    val address: String?
        get() = contact
            ?.addresses
            ?.find { it.blockchain == transactionWallet.source.blockchain }
            ?.address

    init {
        subscribeForUpdates()
    }

    fun reload() {
        dropRecords()
        subscribeForUpdates()
    }

    fun setTransactionType(transactionType: FilterTransactionType) {
        this.transactionType = transactionType
        dropRecords()
        subscribeForUpdates()
    }

    fun setContact(contact: Contact?) {
        this.contact = contact
        dropRecords()
        subscribeForUpdates()
    }

    private fun subscribeForUpdates() {
        updatesJob?.cancel()

        if (contact != null && address == null) return

        updatesJob = coroutineScope.launch {
            transactionsAdapter
                .getTransactionRecordsFlow(transactionWallet.token, transactionType, address)
                .collect {
                    dropRecords()
                    _updatedFlow.tryEmit(Unit)
                }
        }
    }

    suspend fun get(limit: Int): List<TransactionRecord> {
        val (records, complete, version) = kept()

        return when {
            records.size >= limit || complete -> records.take(limit)
            contact != null && address == null -> listOf()
            else -> {
                val numberOfRecordsToRequest = limit - records.size
                val result = transactionsAdapter.getTransactions(
                    records.lastOrNull(),
                    transactionWallet.token,
                    numberOfRecordsToRequest,
                    transactionType,
                    address
                )
                keep(result, numberOfRecordsToRequest, version)
                records + result
            }
        }
    }

    @Synchronized
    private fun kept() = Triple(transactionRecords.toList(), allLoaded, historyVersion)

    // What was read while the history changed may be from before the change. Kept, it would be
    // given again to the load that the change asks for, and a transaction that got confirmed
    // in between would stay pending.
    @Synchronized
    private fun keep(result: List<TransactionRecord>, requested: Int, version: Int) {
        if (version != historyVersion) return

        allLoaded = result.size < requested
        transactionRecords.addAll(result)
    }

    @Synchronized
    private fun dropRecords() {
        historyVersion++
        transactionRecords.clear()
        allLoaded = false
    }

    override fun clear() {
        coroutineScope.cancel()
    }
}
