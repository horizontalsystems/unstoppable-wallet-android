package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.coin.overview.ui.Loading
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.HsImageCircle
import io.horizontalsystems.walletkit.ui.compose.components.ListErrorView
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import kotlinx.serialization.Serializable

/** The nodes listed on RUNEBond as open to bond providers; one opens in [ThorchainBondNodePage]. */
@Serializable
data class ThorchainBondNodesPage(val wallet: Wallet) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<ThorchainBondNodesViewModel>(factory = ThorchainBondModule.NodesFactory(wallet))
        val uiState = viewModel.uiState

        HSScaffold(
            title = stringResource(R.string.Thorchain_Bond_Nodes_Title),
            onBack = navigation::removeLastOrNull,
        ) {
            when (uiState.viewState) {
                ViewState.Loading -> Loading()

                is ViewState.Error -> ListErrorView(
                    errorText = stringResource(R.string.Thorchain_Bond_Nodes_Error),
                    onClick = viewModel::onRetry,
                )

                ViewState.Success -> LazyColumn(modifier = Modifier.fillMaxWidth()) {
                    item {
                        TextBlock(text = stringResource(R.string.Thorchain_Bond_Nodes_Description))
                    }
                    items(uiState.nodes, key = { it.nodeAddress }) { node ->
                        BoxBordered(bottom = true) {
                            CellPrimary(
                                left = {
                                    // with no logo, the plain circle the app shows for any missing image
                                    HsImageCircle(
                                        modifier = Modifier.size(32.dp),
                                        url = node.logoUrl,
                                    )
                                },
                                middle = {
                                    CellMiddleInfo(
                                        title = node.name.hs,
                                        subtitle = stringResource(
                                            R.string.Thorchain_Bond_Nodes_Item,
                                            node.feePercent,
                                            node.minBond
                                        ).hs,
                                    )
                                },
                                right = { CellRightNavigation() },
                                modifier = Modifier.testTag(TestTags.thorchainBondNodesItem(node.nodeAddress)),
                                backgroundColor = ComposeAppTheme.colors.lawrence,
                                onClick = {
                                    navigation.slideFromRight(ThorchainBondNodePage(wallet, node.nodeAddress))
                                },
                            )
                        }
                    }
                    item {
                        VSpacer(32.dp)
                    }
                }
            }
        }
    }
}
