package io.horizontalsystems.walletkit.chain.thorchain

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondAmounts
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondsPage
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs

/**
 * RUNE bonded to nodes, on the RUNE token page. Shown at zero too: it is the way into bonding.
 */
@Composable
internal fun ThorchainBondedCell(
    wallet: Wallet,
    navigation: HSNavigation
) {
    // The page can be drawn before the wallet's adapter exists. Looked up once, a missing
    // adapter would hide this row, the only way into bonding, until the page is reopened.
    val adapter = produceState(App.adapterManager.getAdapterForWallet<ThorchainAdapter>(wallet), wallet) {
        // The flow replays nothing. Subscribed first and looked up again after, an adapter made
        // ready between the first look and the subscription is not missed.
        launch(start = CoroutineStart.UNDISPATCHED) {
            App.adapterManager.adaptersReadyFlow.collect {
                value = App.adapterManager.getAdapterForWallet<ThorchainAdapter>(wallet)
            }
        }
        value = App.adapterManager.getAdapterForWallet<ThorchainAdapter>(wallet)
    }.value ?: return
    if (!adapter.bondingSupported) return

    val bonds by adapter.bondsFlow.collectAsState(initial = adapter.bonds)
    val bondsKnown by adapter.bondsKnownFlow.collectAsState(initial = adapter.bondsKnown)
    val balanceHidden by App.balanceHiddenManager.balanceHiddenFlow.collectAsState()

    // no figure while the wallet's nodes have never been read: zero would say nothing is bonded
    val bonded = ThorchainBondAmounts.total(bonds, bondsKnown)
    val amount = when {
        balanceHidden -> "*****"
        bonded == null -> "---"
        else -> App.numberFormatter.formatCoinFull(bonded, wallet.coin.code, wallet.decimal)
    }

    BoxBordered(bottom = true) {
        CellPrimary(
            middle = {
                CellMiddleInfo(eyebrow = stringResource(R.string.Transactions_Bonded).hs)
            },
            right = {
                CellRightNavigation(
                    subtitle = amount.hs(color = ComposeAppTheme.colors.leah)
                )
            },
            modifier = Modifier.testTag(TestTags.TOKEN_BONDED),
            backgroundColor = ComposeAppTheme.colors.lawrence,
            onClick = {
                navigation.slideFromRight(ThorchainBondsPage(wallet))
            }
        )
    }
}
