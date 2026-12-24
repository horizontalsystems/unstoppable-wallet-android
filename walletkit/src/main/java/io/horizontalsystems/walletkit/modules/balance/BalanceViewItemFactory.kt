package io.horizontalsystems.walletkit.modules.balance

import androidx.compose.runtime.Immutable
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.AdapterState
import io.horizontalsystems.walletkit.core.BalanceData
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.Caution
import io.horizontalsystems.walletkit.core.diff
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.helpers.DateHelper
import io.horizontalsystems.walletkit.modules.balance.BalanceModule.warningText
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import java.math.BigDecimal

@Immutable
data class BalanceViewItem(
    val wallet: Wallet,
    val primaryValue: DeemedValue<String>?,
    val exchangeValue: DeemedValue<String>?,
    val secondaryValue: DeemedValue<String>?,
    val lockedValues: List<LockedValue>,
    val syncing: Boolean,
    val syncingTextValue: String?,
    val syncedUntilTextValue: String?,
    val coinIconVisible: Boolean,
    val badge: String?,
    val swapVisible: Boolean,
    val swapEnabled: Boolean = false,
    val errorMessage: String?,
    val isWatchAccount: Boolean,
    val warning: WarningText?,
    val balanceHidden: Boolean,
    val attentionIcon: AttentionIcon?,
    val birthdayHeight: Long? = null
)

data class WarningText(
    val title: TranslatableString? = null,
    val text: TranslatableString,
    val icon: Int? = null,
)

open class LockedValue(
    val title: TranslatableString,
    val info: TranslatableString,
    val coinValue: DeemedValue<String>,
    val testTag: String? = null,
)

data class AttentionIcon(
    val caution: Caution,
    val type: AttentionIconType,
)

enum class AttentionIconType {
    SyncError, TronNotActive
}

class ZcashLockedValue(
    title: TranslatableString,
    info: TranslatableString,
    coinValue: DeemedValue<String>
) : LockedValue(title, info, coinValue)

/** Reserve-style minimum balance (Stellar, XRP Ledger) with its per-item breakdown. */
class ReserveLockedValue(
    title: TranslatableString,
    info: TranslatableString,
    coinValue: DeemedValue<String>,
    val lockedValues: List<ReserveLockedItem>
) : LockedValue(title, info, coinValue)

data class ReserveLockedItem(val title: String, val value: String)


@Immutable
data class BalanceViewItem2(
    val wallet: Wallet,
    // The raw balance the formatted values were derived from, for callers that filter or
    // compute rather than display.
    val balanceData: BalanceData,
    val primaryValue: DeemedValue<String>?,
    val exchangeValue: DeemedValue<String>?,
    val diff: DeemedValue<BigDecimal>?,
    val secondaryValue: DeemedValue<String>?,
    val syncing: Boolean,
    val syncingPercent: Int?,
    val syncingTextValue: String?,
    val syncedUntilTextValue: String?,
    val failedIconVisible: Boolean,
    val badge: String?,
    val errorMessage: String?,
    val isWatchAccount: Boolean,
    val notActivated: Boolean,
    val loading: Boolean
)

data class DeemedValue<T>(val value: T, val dimmed: Boolean = false)

/** Whether the adapter is still working towards a synced state, whatever the stage. */
internal fun isSyncing(state: AdapterState?) = when (state) {
    is AdapterState.Syncing,
    is AdapterState.Downloading,
    is AdapterState.Connecting,
    is AdapterState.SearchingTxs -> true

    else -> false
}

/**
 * The share of the sync that is done, for the chains that report one worth showing: those that
 * scan blocks, where a sync takes long enough to be followed. Null when there is no figure.
 */
internal fun syncingPercent(state: AdapterState?, blockchainType: BlockchainType): Int? = when (state) {
    is AdapterState.Syncing -> state.progress.takeIf { blockchainType.reportsSyncProgress() }
    is AdapterState.Downloading -> state.progress
    else -> null
}

private fun BlockchainType.reportsSyncProgress() = when (this) {
    BlockchainType.Bitcoin,
    BlockchainType.BitcoinCash,
    BlockchainType.ECash,
    BlockchainType.Litecoin,
    BlockchainType.Dash,
    BlockchainType.Zcash,
    BlockchainType.Monero,
    BlockchainType.Zano -> true

    else -> false
}

class BalanceViewItemFactory {

    private fun getSyncingText(state: AdapterState?, syncedUntil: String?, withDetails: Boolean = false): String? {
        if (state == null) {
            return null
        }

        val text = when (state) {
            is AdapterState.Syncing -> {
                if (withDetails) {
                    when {
                        state.blocksRemained != null -> Translator.getString(R.string.Balance_BlocksRemaining, state.blocksRemained)
                        state.progress != null && state.progress > 0 -> {
                            val text = Translator.getString(R.string.Balance_Syncing)
                            if (syncedUntil != null) {
                                "$text - $syncedUntil"
                            } else {
                                text
                            }
                        }

                        else -> Translator.getString(R.string.Balance_Syncing)
                    }
                } else {
                    Translator.getString(R.string.Balance_Syncing)
                }
            }

            is AdapterState.Downloading -> {
                if (withDetails) {
                    val progressValue = state.progress ?: 10
                    Translator.getString(R.string.Balance_Downloading) + " " + progressValue.toString() + "%"
                } else {
                    Translator.getString(R.string.Balance_Downloading)
                }
            }

            is AdapterState.Connecting -> Translator.getString(R.string.WalletConnect_Status_Connecting)
            is AdapterState.SearchingTxs -> Translator.getString(R.string.Balance_SearchingTransactions)
            else -> null
        }

        return text
    }

    private fun getSyncedUntilText(state: AdapterState?): String? {
        if (state == null) {
            return null
        }

        val text = when (state) {
            is AdapterState.Syncing -> {
                if (state.lastBlockDate != null && state.blocksRemained == null) {
                    Translator.getString(R.string.Balance_SyncedUntil, DateHelper.formatDate(state.lastBlockDate, "MMM d, yyyy"))
                } else {
                    null
                }
            }

            is AdapterState.SearchingTxs -> {
                if (state.count > 0) {
                    Translator.getString(R.string.Balance_FoundTx, state.count.toString())
                } else {
                    null
                }
            }

            else -> null
        }

        return text
    }

    private fun lockedCoinValue(
        state: AdapterState?,
        balance: BigDecimal,
        coinDecimals: Int,
        token: Token
    ): DeemedValue<String>? {
        if (balance <= BigDecimal.ZERO) {
            return null
        }

        val deemed = state !is AdapterState.Synced

        val value = App.numberFormatter.formatCoinFull(balance, token.coin.code, coinDecimals)

        return DeemedValue(value, deemed)
    }

    private fun lockedValues(item: BalanceModule.BalanceItem): List<LockedValue> {
        val wallet = item.wallet
        val state = item.state

        return buildList {
            lockedCoinValue(
                state,
                item.balanceData.timeLocked,
                wallet.decimal,
                wallet.token
            )?.let {
                add(
                    LockedValue(
                        title = TranslatableString.ResString(R.string.Info_LockTime_Title),
                        info = TranslatableString.ResString(R.string.Info_LockTime_NoDateDescription),
                        coinValue = it
                    )
                )
            }

            if (wallet.token.blockchainType != BlockchainType.Zcash) {
                lockedCoinValue(
                    state,
                    item.balanceData.pending,
                    wallet.decimal,
                    wallet.token
                )?.let {
                    add(
                        LockedValue(
                            title = TranslatableString.ResString(R.string.Info_ProcessingBalance_Title),
                            info = TranslatableString.ResString(R.string.Info_ProcessingBalance_Description),
                            coinValue = it
                        )
                    )
                }
            }

            lockedCoinValue(
                state,
                item.balanceData.minimumBalance,
                wallet.decimal,
                wallet.token
            )?.let {
                // the adapter knows its chain's reserve rules; core only renders them
                val reserve = item.balanceData.reserve
                val locked = reserve?.items?.map { ReserveLockedItem(it.title, it.value) } ?: emptyList()
                val info = reserve?.description ?: Translator.getString(R.string.Info_Reserved_Description)

                add(
                    ReserveLockedValue(
                        title = TranslatableString.ResString(R.string.Info_Reserved_Title),
                        info = TranslatableString.PlainString(info),
                        coinValue = it,
                        lockedValues = locked
                    )
                )
            }

            addAll(zcashValues(item))
        }
    }

    /** Zcash: transparent funds waiting to be shielded, and the post-quantum breakdown. */
    private fun zcashValues(item: BalanceModule.BalanceItem): List<LockedValue> {
        val wallet = item.wallet
        val state = item.state

        return buildList {
            lockedCoinValue(
                state,
                item.balanceData.unshielded,
                wallet.decimal,
                wallet.token
            )?.let {
                add(
                    ZcashLockedValue(
                        title = TranslatableString.ResString(R.string.Balance_Zcash_UnshieldedBalance_Info_Title),
                        info = TranslatableString.ResString(R.string.Balance_Zcash_UnshieldedBalance_Info_Description),
                        coinValue = it
                    )
                )
            }

            // a breakdown of the balance, not a locked part: these funds are spendable
            lockedCoinValue(
                state,
                item.balanceData.postQuantum,
                wallet.decimal,
                wallet.token
            )?.let {
                add(
                    LockedValue(
                        title = TranslatableString.ResString(R.string.Balance_Zcash_PostQuantum),
                        info = TranslatableString.ResString(R.string.Balance_Zcash_PostQuantum_Info_Description),
                        coinValue = it,
                        testTag = TestTags.TOKEN_POST_QUANTUM,
                    )
                )
            }
        }
    }

    fun viewItem(
        item: BalanceModule.BalanceItem,
        currency: Currency,
        hideBalance: Boolean,
        watchAccount: Boolean,
        balanceViewType: BalanceViewType,
        networkAvailable: Boolean
    ): BalanceViewItem {
        val wallet = item.wallet
        val state = item.state
        val latestRate = item.coinPrice

        val (primaryValue, secondaryValue) = BalanceViewHelper.getPrimaryAndSecondaryValues(
            balance = item.balanceData.total,
            fullFormat = true,
            coinDecimals = wallet.decimal,
            dimmed = networkAvailable && state !is AdapterState.Synced,
            coinPrice = latestRate,
            currency = currency,
            balanceViewType = balanceViewType
        )

        val lockedValues = lockedValues(item)

        val errorMessage = if (networkAvailable) {
            (state as? AdapterState.NotSynced)?.error?.message
        } else {
            Translator.getString(R.string.Hud_Text_NoInternet)
        }

        val syncedUntil = getSyncedUntilText(state)

        val attentionIcon = if (networkAvailable && state is AdapterState.NotSynced) {
            AttentionIcon(
                caution = Caution(
                    text = Translator.getString(R.string.SyncError),
                    type = Caution.Type.Error
                ),
                type = AttentionIconType.SyncError
            )
        } else if (item.warning is BalanceModule.BalanceWarning.TronInactiveAccountWarning) {
            AttentionIcon(
                caution = Caution(
                    text = Translator.getString(R.string.Tron_TokenPage_AddressNotActivated),
                    type = Caution.Type.Warning
                ),
                type = AttentionIconType.TronNotActive
            )
        } else {
            null
        }

        return BalanceViewItem(
            wallet = item.wallet,
            primaryValue = primaryValue,
            secondaryValue = secondaryValue,
            lockedValues = lockedValues,
            exchangeValue = latestRate?.let { BalanceViewHelper.rateValue(it, currency) },
            syncing = isSyncing(state),
            syncingTextValue = getSyncingText(state, syncedUntil, true),
            syncedUntilTextValue = syncedUntil,
            coinIconVisible = state !is AdapterState.NotSynced,
            badge = wallet.badge,
            swapVisible = App.instance.isSwapEnabled,
            errorMessage = errorMessage,
            isWatchAccount = watchAccount,
            warning = item.warning?.warningText,
            balanceHidden = hideBalance,
            attentionIcon = attentionIcon
        )
    }

    fun viewItem2(
        item: BalanceModule.BalanceItem,
        currency: Currency,
        watchAccount: Boolean,
        balanceViewType: BalanceViewType,
        networkAvailable: Boolean,
        amountRoundingEnabled: Boolean
    ): BalanceViewItem2 {
        val wallet = item.wallet
        val state = item.state
        val latestRate = item.coinPrice

        val (primaryValue, secondaryValue) = BalanceViewHelper.getPrimaryAndSecondaryValues(
            balance = item.balanceData.total,
            fullFormat = !amountRoundingEnabled,
            coinDecimals = wallet.decimal,
            dimmed = networkAvailable && state !is AdapterState.Synced,
            coinPrice = latestRate,
            currency = currency,
            balanceViewType = balanceViewType
        )

        val errorMessage = if (networkAvailable) {
            (state as? AdapterState.NotSynced)?.error?.message
        } else {
            Translator.getString(R.string.Hud_Text_NoInternet)
        }

        val syncedUntil = getSyncedUntilText(state)

        return BalanceViewItem2(
            wallet = item.wallet,
            balanceData = item.balanceData,
            primaryValue = primaryValue,
            secondaryValue = secondaryValue,
            exchangeValue = latestRate?.let { BalanceViewHelper.rateValue(it, currency) },
            diff = latestRate?.diff?.let { DeemedValue(it, latestRate.expired) },
            syncing = isSyncing(state),
            syncingPercent = syncingPercent(state, wallet.token.blockchainType),
            syncingTextValue = getSyncingText(state, syncedUntil),
            syncedUntilTextValue = null,
            failedIconVisible = networkAvailable && state is AdapterState.NotSynced,
            badge = wallet.badge,
            errorMessage = errorMessage,
            isWatchAccount = watchAccount,
            notActivated = item.warning is BalanceModule.BalanceWarning.TronInactiveAccountWarning ||
                    item.warning is BalanceModule.BalanceWarning.XrpInactiveAccountWarning,
            loading = state is AdapterState.Syncing || state is AdapterState.SearchingTxs
        )
    }
}
