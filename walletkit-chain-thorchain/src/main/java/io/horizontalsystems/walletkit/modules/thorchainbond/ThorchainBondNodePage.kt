package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.shorten
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.coin.overview.ui.Loading
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.HsImageCircle
import io.horizontalsystems.walletkit.ui.compose.components.ListErrorView
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.ui.helpers.LinkHelper
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import kotlinx.serialization.Serializable

/**
 * A RUNEBond node's terms and state, and the step this wallet can take with it: ask the operator
 * for a whitelist, or bond once whitelisted.
 */
@Serializable
data class ThorchainBondNodePage(
    val wallet: Wallet,
    val nodeAddress: String,
    /** False when opened straight from the Bonding page, with no node list underneath. */
    val fromList: Boolean = true,
) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<ThorchainBondNodeViewModel>(
            factory = ThorchainBondModule.NodeFactory(wallet, nodeAddress)
        )
        val uiState = viewModel.uiState
        val context = LocalContext.current
        val view = LocalView.current
        val loaded = uiState.viewState == ViewState.Success

        LifecycleResumeEffect(Unit) {
            viewModel.onShown()
            onPauseOrDispose { }
        }

        HSScaffold(
            title = if (loaded) uiState.name ?: nodeAddress.shorten() else stringResource(R.string.Thorchain_Bond_Node),
            onBack = navigation::removeLastOrNull,
            bottomBar = if (loaded && uiState.action != NodeAction.None) {
                {
                    ButtonsGroupVertical {
                        when (uiState.action) {
                            NodeAction.Bond -> HSButton(
                                modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BOND_NODE_BOND),
                                title = stringResource(R.string.Transactions_Bond),
                                onClick = {
                                    navigation.slideFromRight(
                                        ThorchainBondFormPage(
                                            ThorchainBondFormPage.Input(
                                                wallet = wallet,
                                                action = BondAction.Bond,
                                                nodeAddress = nodeAddress,
                                                amount = uiState.intendedBond,
                                            )
                                        )
                                    )
                                }
                            )

                            NodeAction.RequestPending -> HSButton(
                                modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BOND_NODE_REQUEST_PENDING),
                                title = stringResource(R.string.Thorchain_Bond_RequestPending),
                                enabled = false,
                                onClick = {}
                            )

                            NodeAction.RequestWhitelist -> HSButton(
                                modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BOND_NODE_REQUEST),
                                title = stringResource(R.string.Thorchain_Bond_RequestWhitelist),
                                onClick = {
                                    navigation.slideFromRight(
                                        ThorchainWhitelistRequestPage(
                                            ThorchainWhitelistRequestPage.Input(wallet, nodeAddress, fromList)
                                        )
                                    )
                                }
                            )

                            NodeAction.None -> Unit
                        }
                    }
                }
            } else {
                null
            },
        ) {
            when (uiState.viewState) {
                ViewState.Loading -> Loading()

                is ViewState.Error -> ListErrorView(
                    errorText = stringResource(R.string.Thorchain_Bond_Node_Error),
                    onClick = viewModel::onRetry,
                )

                ViewState.Success -> Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    BoxBordered(bottom = true) {
                        CellPrimary(
                            left = {
                                HsImageCircle(
                                    modifier = Modifier.size(32.dp),
                                    url = uiState.logoUrl,
                                )
                            },
                            middle = {
                                // The address in full: it is what identifies the node, and what
                                // the user compares with the operator's own pages before bonding.
                                CellMiddleInfo(
                                    title = (uiState.name ?: stringResource(R.string.Thorchain_Bond_Node)).hs,
                                    subtitle = nodeAddress.hs,
                                )
                            },
                            right = {
                                HSIconButton(
                                    modifier = Modifier.testTag(TestTags.THORCHAIN_BOND_NODE_COPY_ADDRESS),
                                    variant = ButtonVariant.Secondary,
                                    size = ButtonSize.Small,
                                    icon = painterResource(R.drawable.copy_24),
                                    onClick = {
                                        TextHelper.copyText(nodeAddress)
                                        HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)
                                    }
                                )
                            },
                            backgroundColor = ComposeAppTheme.colors.lawrence,
                        )
                    }
                    uiState.description?.let {
                        TextBlock(text = it)
                    }

                    InfoRow(R.string.Thorchain_Bond_Node_Status, uiState.status, TestTags.THORCHAIN_BOND_NODE_STATUS, top = true)
                    InfoRow(R.string.Thorchain_Bond_Node_OperatorFee, uiState.feePercent?.let { "$it%" }, TestTags.THORCHAIN_BOND_NODE_OPERATOR_FEE)
                    InfoRow(R.string.Thorchain_Bond_Node_MinBond, uiState.minBond, TestTags.THORCHAIN_BOND_NODE_MIN_BOND)
                    InfoRow(R.string.Thorchain_Bond_Node_TotalBond, uiState.totalBond, TestTags.THORCHAIN_BOND_NODE_TOTAL_BOND)
                    InfoRow(R.string.Thorchain_Bond_Node_TargetBond, uiState.targetTotalBond, TestTags.THORCHAIN_BOND_NODE_TARGET_BOND)

                    uiState.profileUrl?.let { url ->
                        BoxBordered(bottom = true) {
                            CellPrimary(
                                middle = {
                                    CellMiddleInfo(title = stringResource(R.string.Thorchain_Bond_Node_Profile).hs)
                                },
                                right = { CellRightNavigation() },
                                modifier = Modifier.testTag(TestTags.THORCHAIN_BOND_NODE_PROFILE),
                                backgroundColor = ComposeAppTheme.colors.lawrence,
                                onClick = { LinkHelper.openLinkInAppBrowser(context, url) },
                            )
                        }
                    }

                    AlertCard(
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp),
                        format = AlertFormat.Inline,
                        type = AlertType.Caution,
                        text = stringResource(R.string.Thorchain_Bond_Node_ExitCaution),
                    )
                    TextBlock(text = stringResource(R.string.Thorchain_Bond_Node_ListingNote))
                    VSpacer(32.dp)
                }
            }
        }
    }
}

/** A label and its value; nothing when the value is not known. Shared with the bond form. */
@Composable
internal fun InfoRow(title: Int, value: String?, valueTestTag: String, top: Boolean = false) {
    if (value == null) return

    BoxBordered(top = top, bottom = true) {
        CellPrimary(
            middle = {
                CellMiddleInfo(eyebrow = stringResource(title).hs)
            },
            right = {
                CellRightInfo(title = value.hs, modifier = Modifier.testTag(valueTestTag))
            },
            backgroundColor = ComposeAppTheme.colors.lawrence,
        )
    }
}
