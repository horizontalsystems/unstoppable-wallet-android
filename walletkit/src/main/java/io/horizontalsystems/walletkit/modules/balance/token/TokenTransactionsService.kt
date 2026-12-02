package io.horizontalsystems.walletkit.modules.balance.token

import io.horizontalsystems.walletkit.core.Clearable
import io.horizontalsystems.walletkit.core.managers.SpamManager
import io.horizontalsystems.walletkit.core.managers.TransactionAdapterManager
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.entities.LastBlockInfo
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.contacts.ContactsRepository
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import io.horizontalsystems.walletkit.modules.transactions.HistoricalRateKey
import io.horizontalsystems.walletkit.modules.transactions.ITransactionRecordRepository
import io.horizontalsystems.walletkit.modules.transactions.TransactionItem
import io.horizontalsystems.walletkit.modules.transactions.TransactionSource
import io.horizontalsystems.walletkit.modules.transactions.TransactionSyncStateRepository
import io.horizontalsystems.walletkit.modules.transactions.TransactionWallet
import io.horizontalsystems.walletkit.modules.transactions.TransactionsRateRepository
import io.horizontalsystems.walletkit.modules.transactions.historyUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

class TokenTransactionsService(
    private val wallet: Wallet,
    private val transactionRecordRepository: ITransactionRecordRepository,
    private val rateRepository: TransactionsRateRepository,
    private val transactionSyncStateRepository: TransactionSyncStateRepository,
    private val contactsRepository: ContactsRepository,
    private val spamManager: SpamManager,
    private val transactionAdapterManager: TransactionAdapterManager,
) : Clearable {
    private val transactionItems = CopyOnWriteArrayList<TransactionItem>()
    private var knownRecordUids = setOf<String>()
    private val coroutineScope = CoroutineScope(Dispatchers.IO)

    private val _itemsFlow = MutableSharedFlow<List<TransactionItem>>(replay = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    val itemsFlow: Flow<List<TransactionItem>> get() = _itemsFlow

    fun start() {
        coroutineScope.launch {
            transactionRecordRepository.itemsFlow.collect {
                handleUpdatedRecords(it)
            }
        }
        coroutineScope.launch {
            rateRepository.dataExpiredObservable.collect {
                handleUpdatedHistoricalRates()
            }
        }
        coroutineScope.launch {
            rateRepository.historicalRateObservable.collect {
                handleUpdatedHistoricalRate(it.first, it.second)
            }
        }
        coroutineScope.launch {
            transactionSyncStateRepository.lastBlockInfoFlow
                .collect { (source, lastBlockInfo) ->
                    handleLastBlockInfo(source, lastBlockInfo)
                }
        }
        coroutineScope.launch {
            contactsRepository.contactsFlow.drop(1).collect {
                handleContactsUpdate()
            }
        }

        val transactionWallet = TransactionWallet(wallet.token, wallet.transactionSource, wallet.badge)

        transactionSyncStateRepository.setTransactionWallets(listOf(transactionWallet))
        transactionRecordRepository.set(
            listOf(transactionWallet),
            transactionWallet,
            FilterTransactionType.All,
            null,
            null
        )

        coroutineScope.launch {
            transactionAdapterManager.adaptersReadyFlow.drop(1).collect { adaptersMap ->
                if (!adaptersMap.containsKey(wallet.transactionSource)) return@collect

                transactionRecordRepository.invalidateAdapters()
                historyStartsOver()
                transactionRecordRepository.set(
                    listOf(transactionWallet),
                    transactionWallet,
                    FilterTransactionType.All,
                    null,
                    null
                )
            }
        }
    }

    // The history is loaded from its first page again. Records that were known count as new
    // there: a first page of hidden suspicious transfers must ask for the next one again
    @Synchronized
    private fun historyStartsOver() {
        knownRecordUids = setOf()
    }

    @Synchronized
    private fun handleContactsUpdate() {
        val tmpList = mutableListOf<TransactionItem>()
        transactionItems.forEach {
            tmpList.add(it.copy())
        }

        transactionItems.clear()
        transactionItems.addAll(tmpList)

        _itemsFlow.tryEmit(transactionItems)
    }

    @Synchronized
    private fun handleLastBlockInfo(source: TransactionSource, lastBlockInfo: LastBlockInfo) {
        var updated = false
        transactionItems.forEachIndexed { index, item ->
            if (item.record.source == source && item.record.changedBy(item.lastBlockInfo, lastBlockInfo)) {
                transactionItems[index] = item.copy(lastBlockInfo = lastBlockInfo)
                updated = true
            }
        }

        if (updated) {
            _itemsFlow.tryEmit(transactionItems)
        }
    }

    @Synchronized
    private fun handleUpdatedHistoricalRate(key: HistoricalRateKey, rate: CurrencyValue) {
        var updated = false
        for (i in 0 until transactionItems.size) {
            val item = transactionItems[i]

            item.record.mainValue?.let { mainValue ->
                mainValue.decimalValue?.let { decimalValue ->
                    if (mainValue.coin?.uid == key.coinUid && item.record.timestamp == key.timestamp) {
                        val currencyValue = CurrencyValue(rate.currency, decimalValue * rate.value)

                        transactionItems[i] = item.copy(currencyValue = currencyValue)
                        updated = true
                    }
                }
            }
        }

        if (updated) {
            _itemsFlow.tryEmit(transactionItems)
        }
    }

    @Synchronized
    private fun handleUpdatedHistoricalRates() {
        for (i in 0 until transactionItems.size) {
            val item = transactionItems[i]
            val currencyValue = getCurrencyValue(item.record)

            transactionItems[i] = item.copy(currencyValue = currencyValue)
        }

        _itemsFlow.tryEmit(transactionItems)
    }

    @Synchronized
    private fun handleUpdatedRecords(transactionRecords: List<TransactionRecord>) {
        val update = historyUpdate(
            shownItems = transactionItems,
            knownUids = knownRecordUids,
            records = transactionRecords,
            hideSpam = spamManager.hideSuspiciousTx,
            lastBlockInfo = { transactionSyncStateRepository.getLastBlockInfo(it.source) },
        ) { record ->
            val lastBlockInfo = transactionSyncStateRepository.getLastBlockInfo(record.source)
            val currencyValue = getCurrencyValue(record)

            TransactionItem(record, currencyValue, lastBlockInfo)
        }
        knownRecordUids = update.recordUids

        if (update.loadNext) {
            loadNext()
        }

        if (!update.nothingToShowYet) {
            transactionItems.clear()
            transactionItems.addAll(update.items)
            _itemsFlow.tryEmit(transactionItems)
        }
    }

    private fun getCurrencyValue(record: TransactionRecord): CurrencyValue? {
        val decimalValue = record.mainValue?.decimalValue ?: return null
        val coinUid = record.mainValue?.coin?.uid ?: return null

        return rateRepository.getHistoricalRate(HistoricalRateKey(coinUid, record.timestamp))
            ?.let { rate -> CurrencyValue(rate.currency, decimalValue * rate.value) }
    }

    private val executorService = Executors.newCachedThreadPool()

    fun refreshList() {
        _itemsFlow.tryEmit(transactionItems)
    }

    fun loadNext() {
        executorService.submit {
            transactionRecordRepository.loadNext()
        }
    }

    fun fetchRateIfNeeded(recordUid: String) {
        executorService.submit {
            transactionItems.find { it.record.uid == recordUid }?.let { transactionItem ->
                if (transactionItem.currencyValue == null) {
                    transactionItem.record.mainValue?.coin?.uid?.let { coinUid ->
                        rateRepository.fetchHistoricalRate(HistoricalRateKey(coinUid, transactionItem.record.timestamp))
                    }
                }
            }
        }
    }

    fun getTransactionItem(recordUid: String): TransactionItem? {
        return transactionItems.find { it.record.uid == recordUid }
    }


    override fun clear() {
        transactionRecordRepository.clear()
        rateRepository.clear()
        transactionSyncStateRepository.clear()
        coroutineScope.cancel()
        executorService.shutdown()
    }
}
