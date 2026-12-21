package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalView
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoPage
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoPayload
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Opens the wallet's own page for the transaction [find] returns, which shows its live status, or says
 * it is not in this wallet's history. A tap while a search runs is ignored.
 */
@Composable
internal fun rememberTransactionOpener(navigation: HSNavigation): (suspend () -> TransactionRecord?) -> Unit {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var opening by remember { mutableStateOf(false) }
    return open@{ find ->
        if (opening) return@open
        opening = true
        scope.launch {
            try {
                val record = attempt { withContext(Dispatchers.IO) { find() } }
                    .onFailure { Timber.w("Prepaid link transaction lookup failed: %s", it::class.java.simpleName) }
                    .getOrNull()
                if (record != null) {
                    TransactionInfoPayload.record = record
                    navigation.slideFromBottom(TransactionInfoPage)
                } else {
                    HudHelper.showErrorMessage(view, R.string.PrepaidLinkReceipt_TxNotInWallet)
                }
            } finally {
                opening = false
            }
        }
    }
}

/** The active account's transaction [txId] on [blockchainType], searched newest first through a bounded history. */
internal suspend fun findWalletTransaction(txId: String, blockchainType: BlockchainType): TransactionRecord? {
    val wallet = App.walletManager.activeWallets.firstOrNull { it.token.blockchainType == blockchainType }
    val adapter = wallet?.let { App.transactionAdapterManager.getAdapter(it.transactionSource) }
    var from: TransactionRecord? = null
    var found: TransactionRecord? = null
    var pages = 0
    while (adapter != null && found == null && pages < HISTORY_PAGES) {
        val page = adapter.getTransactions(from, null, HISTORY_PAGE_SIZE, FilterTransactionType.All, null)
        found = page.firstOrNull { it.transactionHash.equals(txId, ignoreCase = isHex(txId)) }
        pages = if (page.size < HISTORY_PAGE_SIZE) HISTORY_PAGES else pages + 1
        from = page.lastOrNull()
    }
    return found
}

// Hex hashes may differ in case between sources; other encodings, such as base58, are case-sensitive.
private fun isHex(hash: String): Boolean = hash.removePrefix("0x").all { it in '0'..'9' || it.lowercaseChar() in 'a'..'f' }

private const val HISTORY_PAGE_SIZE = 50
private const val HISTORY_PAGES = 10
