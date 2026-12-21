package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSCellButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.providers.WhitelistRequest
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.ConcealOnScroll
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.HSSwipeToReveal
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetContent
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetHeaderV3
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.ButtonsStack
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import io.horizontalsystems.walletkit.uiv3.components.section.SectionHeader
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/** The wallet's bonded RUNE, per node, and the way into bonding and unbonding. */
@Serializable
data class ThorchainBondsPage(val wallet: Wallet) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<ThorchainBondsViewModel>(factory = ThorchainBondModule.BondsFactory(wallet))
        ThorchainBondsScreen(navigation, viewModel)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ThorchainBondsScreen(
    navigation: HSNavigation,
    viewModel: ThorchainBondsViewModel,
) {
    val uiState = viewModel.uiState
    val wallet = viewModel.wallet
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // The node whose sheet is open, by address. What the sheet shows is read from the current
    // state each time, not kept from the tap: amounts that are hidden while the sheet is up
    // (balance auto-hide) must be hidden in it too.
    var selected by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    // the node whose Hide action is swiped open, as on the balance page: one at a time
    var revealed by remember { mutableStateOf<String?>(null) }
    ConcealOnScroll(listState) { revealed = null }

    // refreshing tells RUNEBond the wallet's address: only while this page is in front
    LifecycleResumeEffect(Unit) {
        viewModel.onShown()
        onPauseOrDispose { viewModel.onHidden() }
    }

    fun open(action: BondAction, nodeAddress: String?, amount: BigDecimal? = null) {
        navigation.slideFromRight(
            ThorchainBondFormPage(ThorchainBondFormPage.Input(wallet, action, nodeAddress, amount))
        )
    }

    HSScaffold(
        title = stringResource(R.string.Thorchain_Bond_Title),
        onBack = navigation::removeLastOrNull,
        bottomBar = {
            ButtonsGroupVertical {
                // Bonding needs a node that has whitelisted this address. The list is where
                // to find one and ask; the address entry is for a node arranged elsewhere.
                HSButton(
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_FIND_NODE),
                    title = stringResource(R.string.Thorchain_Bond_FindNode),
                    onClick = { navigation.slideFromRight(ThorchainBondNodesPage(wallet)) }
                )
                if (uiState.canAct) {
                    VSpacer(12.dp)
                    HSButton(
                        modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_ENTER_NODE),
                        title = stringResource(R.string.Thorchain_Bond_EnterNode),
                        variant = ButtonVariant.Secondary,
                        onClick = { open(BondAction.Bond, null) }
                    )
                }
            }
        },
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth(), state = listState) {
            item {
                TextBlock(text = stringResource(R.string.Thorchain_Bond_Description))
            }

            // Both totals are always there, so nothing below them moves when RUNEBond answers
            // or the first bond arrives.
            item {
                BoxBordered(top = true, bottom = true) {
                    CellPrimary(
                        middle = {
                            CellMiddleInfo(eyebrow = stringResource(R.string.Transactions_Bonded).hs)
                        },
                        right = {
                            CellRightInfo(title = uiState.total.hs, modifier = Modifier.testTag(TestTags.THORCHAIN_BONDS_TOTAL))
                        },
                        backgroundColor = ComposeAppTheme.colors.lawrence,
                    )
                }
            }
            item {
                BoxBordered(bottom = true) {
                    CellPrimary(
                        middle = {
                            CellMiddleInfo(eyebrow = stringResource(R.string.Thorchain_Bond_Earned).hs)
                        },
                        right = {
                            CellRightInfo(title = uiState.earned.hs, modifier = Modifier.testTag(TestTags.THORCHAIN_BONDS_EARNED))
                        },
                        backgroundColor = ComposeAppTheme.colors.lawrence,
                    )
                }
            }
            item {
                BoxBordered(bottom = true) {
                    CellPrimary(
                        middle = {
                            CellMiddleInfo(eyebrow = stringResource(R.string.Thorchain_Bond_NextReward).hs)
                        },
                        right = {
                            CellRightInfo(title = uiState.nextReward.hs, modifier = Modifier.testTag(TestTags.THORCHAIN_BONDS_NEXT_REWARD))
                        },
                        backgroundColor = ComposeAppTheme.colors.lawrence,
                    )
                }
            }
            item {
                BoxBordered(bottom = true) {
                    CellPrimary(
                        middle = {
                            CellMiddleInfo(eyebrow = stringResource(R.string.Thorchain_Bond_NetApr).hs)
                        },
                        right = {
                            CellRightInfo(title = uiState.netApr.hs, modifier = Modifier.testTag(TestTags.THORCHAIN_BONDS_NET_APR))
                        },
                        backgroundColor = ComposeAppTheme.colors.lawrence,
                    )
                }
            }

            if (uiState.bonds.isEmpty()) {
                item {
                    TextBlock(text = stringResource(R.string.Thorchain_Bond_Empty))
                }
            } else {
                items(uiState.bonds, key = { it.nodeAddress }) { bond ->
                    // A node stays here for as long as it lists the wallet, which only its
                    // operator can end. Swiping one that holds no bond lets the user put it away.
                    HSSwipeToReveal(
                        modifier = Modifier.background(ComposeAppTheme.colors.tyler),
                        revealed = revealed == bond.nodeAddress,
                        enabled = !bond.hasBond,
                        onReveal = { revealed = bond.nodeAddress },
                        onConceal = { if (revealed == bond.nodeAddress) revealed = null },
                        actions = {
                            HSCellButton(
                                modifier = Modifier.testTag(TestTags.thorchainBondsNodeHide(bond.nodeAddress)),
                                icon = painterResource(R.drawable.eye_off_24),
                                contentDescription = stringResource(R.string.Button_Hide),
                                onClick = {
                                    revealed = null
                                    viewModel.onHide(bond.nodeAddress)
                                }
                            )
                        },
                        content = {
                            BoxBordered(bottom = true) {
                                CellPrimary(
                                    middle = {
                                        CellMiddleInfo(
                                            title = bond.title.hs,
                                            subtitle = (
                                                bond.netApr
                                                    ?.let { stringResource(R.string.Thorchain_Bond_NodeApr, bond.status, it) }
                                                    ?: bond.status
                                                ).hs,
                                        )
                                    },
                                    right = {
                                        if (uiState.canAct) {
                                            CellRightNavigation(subtitle = bond.amount.hs(color = ComposeAppTheme.colors.leah))
                                        } else {
                                            CellRightInfo(title = bond.amount.hs)
                                        }
                                    },
                                    modifier = Modifier.testTag(TestTags.thorchainBondsNode(bond.nodeAddress)),
                                    backgroundColor = ComposeAppTheme.colors.lawrence,
                                    onClick = if (uiState.canAct) {
                                        {
                                            // with nothing bonded there is one thing to do, so no sheet to choose from
                                            if (bond.hasBond) selected = bond.nodeAddress else open(BondAction.Bond, bond.nodeAddress)
                                        }
                                    } else {
                                        null
                                    },
                                )
                            }
                        }
                    )
                }
            }

            if (uiState.hiddenCount > 0) {
                item {
                    BoxBordered(bottom = true) {
                        CellPrimary(
                            middle = {
                                CellMiddleInfo(
                                    subtitle = stringResource(R.string.Thorchain_Bond_HiddenNodes, uiState.hiddenCount).hs,
                                )
                            },
                            right = {
                                CellRightInfo(
                                    titleSubheadSb = stringResource(R.string.Button_Show).hs(color = ComposeAppTheme.colors.jacob),
                                )
                            },
                            modifier = Modifier.testTag(TestTags.THORCHAIN_BONDS_SHOW_HIDDEN),
                            backgroundColor = ComposeAppTheme.colors.lawrence,
                            onClick = viewModel::onShowHidden,
                        )
                    }
                }
            }

            if (uiState.requests.isNotEmpty()) {
                item {
                    SectionHeader(title = stringResource(R.string.Thorchain_Bond_Requests))
                }
                items(uiState.requests, key = { "request-${it.nodeAddress}" }) { request ->
                    BoxBordered(bottom = true) {
                        CellPrimary(
                            middle = {
                                CellMiddleInfo(
                                    title = request.title.hs,
                                    subtitle = request.subtitle.hs,
                                )
                            },
                            right = {
                                CellRightNavigation(subtitle = request.amount.hs(color = ComposeAppTheme.colors.leah))
                            },
                            modifier = Modifier.testTag(TestTags.thorchainBondsRequest(request.nodeAddress)),
                            backgroundColor = ComposeAppTheme.colors.lawrence,
                            onClick = {
                                // an approved request is waiting for its bond; any other is
                                // read, or made again, on the node's page
                                if (request.status == WhitelistRequest.Status.Approved) {
                                    open(BondAction.Bond, request.nodeAddress, request.intendedBond)
                                } else {
                                    navigation.slideFromRight(ThorchainBondNodePage(wallet, request.nodeAddress, fromList = false))
                                }
                            },
                        )
                    }
                }
            }

            if (uiState.runebondUnavailable) {
                item {
                    TextBlock(text = stringResource(R.string.Thorchain_Bond_RunebondUnavailable))
                }
            }

            item {
                VSpacer(32.dp)
            }
        }
    }

    val selectedBond = selected?.let { nodeAddress -> uiState.bonds.firstOrNull { it.nodeAddress == nodeAddress } }
    // the node left the list while its sheet was open: nothing to show, and nothing to reopen later
    LaunchedEffect(selected, selectedBond == null) {
        if (selectedBond == null) selected = null
    }

    selectedBond?.let { bond ->
        fun close(then: () -> Unit = {}) {
            coroutineScope.launch {
                sheetState.hide()
                selected = null
                then()
            }
        }

        BottomSheetContent(
            onDismissRequest = { selected = null },
            sheetState = sheetState,
        ) {
            BottomSheetHeaderV3(
                image72 = painterResource(R.drawable.lock_24),
                title = bond.title,
            )
            // the row shows a name or a few characters; this is the node the buttons act on
            TextBlock(
                text = bond.nodeAddress,
                textAlign = TextAlign.Center,
            )
            TextBlock(
                text = "${bond.status} · ${bond.amount}",
                textAlign = TextAlign.Center,
            )
            bond.earned?.let {
                TextBlock(
                    text = stringResource(R.string.Thorchain_Bond_EarnedOnNode, it),
                    textAlign = TextAlign.Center,
                )
            }
            bond.nextReward?.let {
                TextBlock(
                    text = stringResource(R.string.Thorchain_Bond_NextRewardOnNode, it),
                    textAlign = TextAlign.Center,
                )
            }
            ButtonsStack {
                HSButton(
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_SHEET_BOND_MORE),
                    title = stringResource(R.string.Thorchain_Bond_BondMore),
                    onClick = { close { open(BondAction.Bond, bond.nodeAddress) } }
                )
                HSButton(
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_SHEET_UNBOND),
                    title = stringResource(R.string.Transactions_Unbond),
                    variant = ButtonVariant.Secondary,
                    onClick = { close { open(BondAction.Unbond, bond.nodeAddress) } }
                )
            }
        }
    }
}
