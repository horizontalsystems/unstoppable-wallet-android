package io.horizontalsystems.walletkit.modules.balance.token

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.ICoinManager
import io.horizontalsystems.walletkit.core.ILocalStorage
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.badge
import io.horizontalsystems.walletkit.core.managers.BalanceHiddenManager
import io.horizontalsystems.walletkit.core.managers.ConnectivityManager
import io.horizontalsystems.walletkit.core.managers.RestoreSettingsManager
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.balance.AttentionIcon
import io.horizontalsystems.walletkit.modules.balance.AttentionIconType
import io.horizontalsystems.walletkit.modules.balance.BalanceModule
import io.horizontalsystems.walletkit.modules.balance.BalanceViewItem
import io.horizontalsystems.walletkit.modules.balance.BalanceViewItemFactory
import io.horizontalsystems.walletkit.modules.balance.BalanceViewType
import io.horizontalsystems.walletkit.modules.balance.token.TokenBalanceModule.TokenBalanceUiState
import io.horizontalsystems.walletkit.modules.transactions.TransactionItem
import io.horizontalsystems.walletkit.modules.transactions.TransactionViewItem
import io.horizontalsystems.walletkit.modules.transactions.TransactionViewItemFactory
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenQuery
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.math.BigDecimal

class TokenBalanceViewModel(
    val wallet: Wallet,
    private val balanceService: TokenBalanceService,
    private val balanceViewItemFactory: BalanceViewItemFactory,
    private val transactionsService: TokenTransactionsService,
    private val transactionViewItem2Factory: TransactionViewItemFactory,
    private val balanceHiddenManager: BalanceHiddenManager,
    private val adapterManager: IAdapterManager,
    private val connectivityManager: ConnectivityManager,
    private val localStorage: ILocalStorage,
    private val coinManager: ICoinManager,
    private val restoreSettingsManager: RestoreSettingsManager,
) : ViewModelUiState<TokenBalanceUiState>() {

    private val title = wallet.token.coin.code + wallet.token.badge?.let { " ($it)" }.orEmpty()

    private var balanceViewItem: BalanceViewItem? = null
    private var transactions: Map<String, List<TransactionViewItem>>? = null
    private var addressForAccount: String? = null
    private var error: TokenBalanceModule.TokenBalanceError? = null
    private var failedErrorMessage: String? = null
    private var waringMessage: String? = null
    private var loadingTransactions = true
    private var alertUnshieldedBalance: BigDecimal? = null
    private var attentionIcon: AttentionIcon? = null
    private var showTronNotActiveAlert: Boolean? = null
    private var showSyncErrorAlert: Boolean? = null
    private var zcashMigrationRequiredAmount: String? = null
    private var chartButtonEnabled = localStorage.chartButtonEnabledFlow.value

    init {
        viewModelScope.launch {
            localStorage.chartButtonEnabledFlow.collect {
                chartButtonEnabled = it
                emitState()
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            balanceService.balanceItemFlow.collect { balanceItem ->
                balanceItem?.let {
                    updateBalanceViewItem(it)
                }
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            balanceHiddenManager.balanceHiddenFlow.collect {
                balanceService.balanceItem?.let {
                    updateBalanceViewItem(it)
                    transactionViewItem2Factory.updateCache()
                    transactionsService.refreshList()
                }
            }
        }

        // Off the main thread: making the rows of a page takes long enough to drop frames
        viewModelScope.launch(Dispatchers.Default) {
            transactionsService.itemsFlow.collect {
                updateTransactions(it)
            }
        }

        viewModelScope.launch(Dispatchers.IO) {
            balanceService.start()
            transactionsService.start()
        }

        viewModelScope.launch {
            restoreSettingsManager.settingsUpdatedFlow.collect { blockchainType ->
                if (blockchainType == wallet.token.blockchainType) {
                    balanceService.balanceItem?.let {
                        updateBalanceViewItem(it)
                    }
                }
            }
        }

        if (wallet.account.type is AccountType.MoneroWatchAccount) {
            waringMessage = Translator.getString(R.string.Watch_Monero_Warning)
        }
    }

    override fun createState() = TokenBalanceUiState(
        title = title,
        balanceViewItem = balanceViewItem,
        transactions = transactions,
        receiveAddress = addressForAccount,
        failedErrorMessage = failedErrorMessage,
        error = error,
        warningMessage = waringMessage,
        alertUnshieldedBalance = alertUnshieldedBalance,
        attentionIcon = attentionIcon,
        showTronNotActiveAlert = showTronNotActiveAlert ?: false,
        showSyncErrorAlert = showSyncErrorAlert ?: false,
        zcashMigrationRequiredAmount = zcashMigrationRequiredAmount,
        chartButtonEnabled = chartButtonEnabled,
    )

    private fun setReceiveAddressForWatchAccount() {
        addressForAccount = adapterManager.getReceiveAdapterForWallet(wallet)?.receiveAddress
        emitState()
    }

    private fun updateTransactions(items: List<TransactionItem>) {
        transactions = items
            .map { transactionViewItem2Factory.convertToViewItemCached(it) }
            .groupBy { it.formattedDate }

        loadingTransactions = false
        updateErrorState()
        emitState()
    }

    private fun updateBalanceViewItem(balanceItem: BalanceModule.BalanceItem) {

        val balanceViewItem = balanceViewItemFactory.viewItem(
            balanceItem,
            balanceService.baseCurrency,
            balanceHiddenManager.balanceHidden,
            wallet.account.isWatchAccount,
            BalanceViewType.CoinThenFiat,
            connectivityManager.isConnected
        )

        attentionIcon = balanceViewItem.attentionIcon
        failedErrorMessage = balanceViewItem.errorMessage

        if (wallet.account.isWatchAccount) {
            setReceiveAddressForWatchAccount()
        }

        if (wallet.token.blockchainType == BlockchainType.Zcash) {
            handleZcashBalanceUpdate(balanceItem)
        }

        val birthdayHeight = getBirthdayHeight()

        this.balanceViewItem = balanceViewItem.copy(
            primaryValue = balanceViewItem.primaryValue?.let {
                it.copy(value = it.value + " " + balanceViewItem.wallet.coin.code)
            },
            birthdayHeight = birthdayHeight
        )

        if (balanceViewItem.attentionIcon?.type == AttentionIconType.TronNotActive && showTronNotActiveAlert == null) {
            showTronNotActiveAlert = true
        }

        showSyncErrorAlert = syncErrorAlert(
            alert = showSyncErrorAlert,
            syncFailed = balanceViewItem.attentionIcon?.type == AttentionIconType.SyncError,
        )

        updateErrorState()
        emitState()
    }

    private fun handleZcashBalanceUpdate(balanceItem: BalanceModule.BalanceItem) {
        zcashMigrationRequiredAmount = ChainRegistry[wallet.token.blockchainType]
            ?.migrationRequiredBalance(wallet)
            ?.let { App.numberFormatter.formatCoinShort(it, wallet.coin.code, wallet.decimal) }

        // A viewing key cannot shield, so its transparent funds are not worth an alert.
        if (wallet.account.isWatchAccount) return
        val threshold = ChainRegistry[wallet.token.blockchainType]?.unshieldedBalanceThreshold() ?: return
        if (balanceItem.state == AdapterState.Synced && balanceItem.balanceData.unshielded > threshold) {
            val unshielded = balanceItem.balanceData.unshielded
            val lastAlertedUnshieldedBalance = getLastAlertedUnshieldedBalance(wallet)

            if (lastAlertedUnshieldedBalance == null || lastAlertedUnshieldedBalance.compareTo(unshielded) != 0) {
                alertUnshieldedBalance = unshielded
            }
        }
    }

    private fun getLastAlertedUnshieldedBalance(wallet: Wallet): BigDecimal? {
        return localStorage.zcashUnshieldedBalanceAlerts.get(wallet.account.id)
    }

    private fun setLastAlertedUnshieldedBalance(
        wallet: Wallet,
        unshielded: BigDecimal
    ) {
        localStorage.zcashUnshieldedBalanceAlerts = localStorage.zcashUnshieldedBalanceAlerts + mapOf(wallet.account.id to unshielded)
    }

    private fun updateErrorState() {
        if (!loadingTransactions && transactions.isNullOrEmpty()) {
            error = if (balanceViewItem?.syncing == true) {
                TokenBalanceModule.TokenBalanceError(
                    message = Translator.getString(R.string.Transactions_WaitForSync),
                )
            } else if (balanceViewItem?.warning != null) {
                balanceViewItem?.warning?.let {
                    TokenBalanceModule.TokenBalanceError(
                        message = it.text.toString(),
                        errorTitle = it.title?.toString(),
                        icon = it.icon ?: R.drawable.warning_filled_24
                    )
                }
            } else {
                TokenBalanceModule.TokenBalanceError(
                    message = Translator.getString(R.string.Transactions_EmptyList)
                )
            }
        } else {
            error = null
        }
    }

    @Throws(IllegalStateException::class)
    fun getWalletForTronReceive(): Wallet {
        val tronToken =
            coinManager.getToken(TokenQuery(BlockchainType.Tron, TokenType.Native)) ?: throw IllegalStateException("Tron token not found")
        val tronWallet = wallet.copy(token = tronToken)
        return tronWallet
    }

    fun onBottomReached() {
        transactionsService.loadNext()
    }

    fun willShow(viewItem: TransactionViewItem) {
        transactionsService.fetchRateIfNeeded(viewItem.uid)
    }

    fun getTransactionItem(viewItem: TransactionViewItem) =
        transactionsService.getTransactionItem(viewItem.uid)

    fun toggleBalanceVisibility() {
        balanceHiddenManager.toggleBalanceHidden()
    }

    fun transparentZecAmountWarningShown(alertUnshieldedBalance: BigDecimal) {
        setLastAlertedUnshieldedBalance(wallet, alertUnshieldedBalance)
        this.alertUnshieldedBalance = null

        emitState()
    }

    fun hideTronNotActiveAlert() {
        showTronNotActiveAlert = false
        emitState()
    }

    fun hideSyncErrorAlert() {
        showSyncErrorAlert = false
        emitState()
    }

    private fun getBirthdayHeight(): Long? {
        val blockchainType = wallet.token.blockchainType
        return restoreSettingsManager.settings(wallet.account, blockchainType).birthdayHeight
    }

    override fun onCleared() {
        super.onCleared()

        balanceService.clear()
        transactionsService.clear()
    }

}

/**
 * Whether the sync error is to be shown by itself: once, the first time the sync fails. The
 * page shows it only while it is on screen, so a failure that came and went behind another
 * page is dropped; shown then, it would report an error that is no longer there.
 *
 * @param alert null while nothing was asked for, true while the alert waits to be shown, false
 * once it was shown.
 * @param syncFailed whether the sync is failed now.
 */
internal fun syncErrorAlert(alert: Boolean?, syncFailed: Boolean): Boolean? = when {
    syncFailed && alert == null -> true
    !syncFailed && alert == true -> null
    else -> alert
}
