package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import androidx.compose.runtime.rememberUpdatedState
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

@Composable
private fun ThorchainBondsScreen(
    navigation: HSNavigation,
    viewModel: ThorchainBondsViewModel,
) {
    val uiState = viewModel.uiState
    val wallet = viewModel.wallet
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
            BondsButtons(
                canAct = uiState.canAct,
                onFindNode = { navigation.slideFromRight(ThorchainBondNodesPage(wallet)) },
                onEnterNode = { open(BondAction.Bond, null) },
            )
        },
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth(), state = listState) {
            item {
                TextBlock(text = stringResource(R.string.Thorchain_Bond_Description))
            }
            totals(uiState)
            nodes(
                uiState = uiState,
                revealed = revealed,
                onReveal = { revealed = it },
                onHide = {
                    revealed = null
                    viewModel.onHide(it)
                },
                // with nothing bonded there is one thing to do, so no sheet to choose from
                onClick = { if (it.hasBond) selected = it.nodeAddress else open(BondAction.Bond, it.nodeAddress) },
            )
            hiddenNodes(uiState.hiddenCount, viewModel::onShowHidden)
            requests(uiState.requests) { request ->
                // an approved request is waiting for its bond; any other is read, or made
                // again, on the node's page
                if (request.status == WhitelistRequest.Status.Approved) {
                    open(BondAction.Bond, request.nodeAddress, request.intendedBond)
                } else {
                    navigation.slideFromRight(ThorchainBondNodePage(wallet, request.nodeAddress, fromList = false))
                }
            }
            footer(uiState.runebondUnavailable)
        }
    }

    SelectedNodeSheet(
        bond = selected?.let { nodeAddress -> uiState.bonds.firstOrNull { it.nodeAddress == nodeAddress } },
        selected = selected,
        onDismiss = { selected = null },
        onAction = { action, nodeAddress -> open(action, nodeAddress) },
    )
}

// The sheet of the node picked by [selected], while that node is in the list. When it has left
// the list the pick is dropped: nothing to show, and nothing to reopen later.
@Composable
private fun SelectedNodeSheet(
    bond: ThorchainBondViewItem?,
    selected: String?,
    onDismiss: () -> Unit,
    onAction: (BondAction, String) -> Unit,
) {
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    LaunchedEffect(selected, bond == null) {
        if (bond == null && selected != null) currentOnDismiss()
    }

    if (bond != null) {
        NodeSheet(
            bond = bond,
            onDismiss = onDismiss,
            onAction = { onAction(it, bond.nodeAddress) },
        )
    }
}

// Bonding needs a node that has whitelisted this address. The list is where to find one and
// ask; the address entry is for a node arranged elsewhere.
@Composable
private fun BondsButtons(canAct: Boolean, onFindNode: () -> Unit, onEnterNode: () -> Unit) {
    ButtonsGroupVertical {
        HSButton(
            modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_FIND_NODE),
            title = stringResource(R.string.Thorchain_Bond_FindNode),
            onClick = onFindNode,
        )
        if (canAct) {
            VSpacer(12.dp)
            HSButton(
                modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_ENTER_NODE),
                title = stringResource(R.string.Thorchain_Bond_EnterNode),
                variant = ButtonVariant.Secondary,
                onClick = onEnterNode,
            )
        }
    }
}

// All four are always there, so nothing below them moves when RUNEBond answers or the first
// bond arrives.
private fun LazyListScope.totals(uiState: ThorchainBondsUiState) {
    item {
        InfoRow(R.string.Transactions_Bonded, uiState.total, TestTags.THORCHAIN_BONDS_TOTAL, top = true)
    }
    item {
        InfoRow(R.string.Thorchain_Bond_Earned, uiState.earned, TestTags.THORCHAIN_BONDS_EARNED)
    }
    item {
        InfoRow(R.string.Thorchain_Bond_NextReward, uiState.nextReward, TestTags.THORCHAIN_BONDS_NEXT_REWARD)
    }
    item {
        InfoRow(R.string.Thorchain_Bond_NetApr, uiState.netApr, TestTags.THORCHAIN_BONDS_NET_APR)
    }
}

private fun LazyListScope.nodes(
    uiState: ThorchainBondsUiState,
    revealed: String?,
    onReveal: (String?) -> Unit,
    onHide: (String) -> Unit,
    onClick: (ThorchainBondViewItem) -> Unit,
) {
    // not while the nodes have never been read: the page would say there is no bond when it does not know
    if (uiState.bonds.isEmpty() && uiState.bondsKnown) {
        item {
            TextBlock(text = stringResource(R.string.Thorchain_Bond_Empty))
        }
    }
    items(uiState.bonds, key = { it.nodeAddress }) { bond ->
        // A node stays here for as long as it lists the wallet, which only its operator can
        // end. Swiping one that holds no bond lets the user put it away.
        HSSwipeToReveal(
            modifier = Modifier.background(ComposeAppTheme.colors.tyler),
            revealed = revealed == bond.nodeAddress,
            enabled = !bond.hasBond,
            onReveal = { onReveal(bond.nodeAddress) },
            onConceal = { if (revealed == bond.nodeAddress) onReveal(null) },
            actions = {
                HSCellButton(
                    modifier = Modifier.testTag(TestTags.thorchainBondsNodeHide(bond.nodeAddress)),
                    icon = painterResource(R.drawable.eye_off_24),
                    contentDescription = stringResource(R.string.Button_Hide),
                    onClick = { onHide(bond.nodeAddress) },
                )
            },
            content = {
                NodeRow(bond, uiState.canAct) { onClick(bond) }
            }
        )
    }
}

@Composable
private fun NodeRow(bond: ThorchainBondViewItem, canAct: Boolean, onClick: () -> Unit) {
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
                if (canAct) {
                    CellRightNavigation(subtitle = bond.amount.hs(color = ComposeAppTheme.colors.leah))
                } else {
                    CellRightInfo(title = bond.amount.hs)
                }
            },
            modifier = Modifier.testTag(TestTags.thorchainBondsNode(bond.nodeAddress)),
            backgroundColor = ComposeAppTheme.colors.lawrence,
            // a watch account can look, but has nothing to do with a node
            onClick = onClick.takeIf { canAct },
        )
    }
}

// says when RUNEBond did not answer, so that missing requests and earnings are not read as none
private fun LazyListScope.footer(runebondUnavailable: Boolean) {
    if (runebondUnavailable) {
        item {
            TextBlock(text = stringResource(R.string.Thorchain_Bond_RunebondUnavailable))
        }
    }
    item {
        VSpacer(32.dp)
    }
}

private fun LazyListScope.hiddenNodes(hiddenCount: Int, onShow: () -> Unit) {
    if (hiddenCount == 0) return

    item {
        BoxBordered(bottom = true) {
            CellPrimary(
                middle = {
                    CellMiddleInfo(
                        subtitle = stringResource(R.string.Thorchain_Bond_HiddenNodes, hiddenCount).hs,
                    )
                },
                right = {
                    CellRightInfo(
                        titleSubheadSb = stringResource(R.string.Button_Show).hs(color = ComposeAppTheme.colors.jacob),
                    )
                },
                modifier = Modifier.testTag(TestTags.THORCHAIN_BONDS_SHOW_HIDDEN),
                backgroundColor = ComposeAppTheme.colors.lawrence,
                onClick = onShow,
            )
        }
    }
}

private fun LazyListScope.requests(
    requests: List<ThorchainBondRequestViewItem>,
    onClick: (ThorchainBondRequestViewItem) -> Unit,
) {
    if (requests.isEmpty()) return

    item {
        SectionHeader(title = stringResource(R.string.Thorchain_Bond_Requests))
    }
    items(requests, key = { "request-${it.nodeAddress}" }) { request ->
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
                onClick = { onClick(request) },
            )
        }
    }
}

// what can be done with a node that holds a bond; [onAction] runs once the sheet has closed
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NodeSheet(bond: ThorchainBondViewItem, onDismiss: () -> Unit, onAction: (BondAction) -> Unit) {
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun close(action: BondAction) {
        coroutineScope.launch {
            sheetState.hide()
            onDismiss()
            onAction(action)
        }
    }

    BottomSheetContent(
        onDismissRequest = onDismiss,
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
                onClick = { close(BondAction.Bond) }
            )
            HSButton(
                modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BONDS_SHEET_UNBOND),
                title = stringResource(R.string.Transactions_Unbond),
                variant = ButtonVariant.Secondary,
                onClick = { close(BondAction.Unbond) }
            )
        }
    }
}
