package io.horizontalsystems.walletkit.modules.balance.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.balance.BalanceViewItem2
import io.horizontalsystems.walletkit.ui.compose.components.diffColor
import io.horizontalsystems.walletkit.ui.compose.components.diffText
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftCoinIcon
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.HSString
import io.horizontalsystems.walletkit.uiv3.components.cell.hs

@Composable
fun BalanceCardInner2(
    viewItem: BalanceViewItem2,
    balanceHidden: Boolean,
    type: BalanceCardSubtitleType,
    onClickSyncError: (() -> Unit)? = null,
    onClick: (() -> Unit)?
) {
    CellPrimary(
        modifier = Modifier.testTag(TestTags.balanceItem(viewItem.wallet.coin.code)),
        left = {
            WalletIcon2(viewItem, onClickSyncError)
        },
        middle = {
            val subtitle: HSString?
            var subtitle2: HSString? = null

            if (viewItem.failedIconVisible) {
                subtitle = stringResource(R.string.BalanceSyncError_Text).hs
            } else if (viewItem.syncingTextValue != null) {
                subtitle = viewItem.syncingTextValue.hs
            } else {
                when (type) {
                    BalanceCardSubtitleType.Rate -> {
                        subtitle = viewItem.exchangeValue?.let {
                            it.value.hs(dimmed = it.dimmed)
                        }
                        subtitle2 = viewItem.diff?.let { diff ->
                            HSString(
                                diffText(diff.value),
                                diffColor(diff.value),
                                diff.dimmed
                            )
                        }
                    }

                    BalanceCardSubtitleType.CoinName -> {
                        subtitle = viewItem.wallet.coin.name.hs
                    }
                }
            }

            CellMiddleInfo(
                title = viewItem.wallet.coin.code.hs,
                badge = viewItem.badge?.hs,
                subtitle = subtitle ?: stringResource(R.string.NotAvailable).hs,
                subtitle2 = subtitle2
            )
        },
        right = {
            val title = if (viewItem.notActivated) {
                null
            } else if (balanceHidden || viewItem.primaryValue == null) {
                "* * *".hs
            } else {
                viewItem.primaryValue.value.hs
            }

            val subtitle = when {
                viewItem.syncedUntilTextValue != null -> viewItem.syncedUntilTextValue.hs
                viewItem.notActivated -> stringResource(R.string.Tron_TokenPage_AddressNotActivated).hs(color = ComposeAppTheme.colors.jacob)
                balanceHidden || viewItem.secondaryValue == null -> null
                else -> viewItem.secondaryValue.value.hs
            }

            CellRightInfo(
                title = title,
                subtitle = subtitle,
                modifier = Modifier.testTag(TestTags.balanceItemAmount(viewItem.wallet.coin.code)),
            )
        },
        onClick = onClick,
    )
}


@Composable
private fun WalletIcon2(
    viewItem: BalanceViewItem2,
    onClickSyncError: (() -> Unit)?
) {
    val syncState = when {
        viewItem.syncing -> "syncing"
        viewItem.failedIconVisible -> "failed"
        else -> "synced"
    }

    Box(
        modifier = Modifier.testTag(TestTags.balanceItemSync(viewItem.wallet.coin.code, syncState)),
    ) {
        CellLeftCoinIcon(
            token = viewItem.wallet.token,
            syncing = viewItem.syncing,
            syncingPercent = viewItem.syncingPercent,
            syncFailed = viewItem.failedIconVisible,
            onClickSyncError = onClickSyncError,
        )
    }
}
