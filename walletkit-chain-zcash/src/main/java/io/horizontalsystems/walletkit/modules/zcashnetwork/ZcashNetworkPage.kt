package io.horizontalsystems.walletkit.modules.zcashnetwork

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.LocalNetworkPermissionEffect
import io.horizontalsystems.walletkit.core.managers.ZcashLightWalletEndpointManager.ZcashEndpoint
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.walletconnect.list.ui.getShape
import io.horizontalsystems.walletkit.modules.walletconnect.list.ui.showDivider
import io.horizontalsystems.walletkit.uiv3.components.ConcealOnScroll
import io.horizontalsystems.walletkit.uiv3.components.HSSwipeToReveal
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.CellUniversalLawrenceSection
import io.horizontalsystems.walletkit.ui.compose.components.HeaderText
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.HsIconButton
import io.horizontalsystems.walletkit.ui.compose.components.HsSwitch
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.uiv3.components.PingBadge
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.body_leah
import io.horizontalsystems.walletkit.ui.compose.components.headline2_leah
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_grey
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bars.TopBarBlockchainIcon
import io.horizontalsystems.walletkit.core.imageUrl
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.serialization.Serializable

@Serializable
data object ZcashNetworkPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        ZcashNetworkScreen(
            navigation = navigation,
            onBackPress = { navigation.removeLastOrNull() }
        )
    }

}

@Composable
private fun ZcashNetworkScreen(
    navigation: HSNavigation,
    onBackPress: () -> Unit,
) {
    val viewModel = viewModel<ZcashNetworkViewModel>(factory = ZcashNetworkModule.Factory())
    var revealedCardId by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()
    ConcealOnScroll(listState) { revealedCardId = null }
    val view = LocalView.current

    LocalNetworkPermissionEffect(
        needed = viewModel.uiState.hasLocalNetworkEndpoint,
        onGranted = viewModel::onLocalNetworkAccessGranted,
    )

    HSScaffold(
        title = viewModel.title,
        leadingIcon = { TopBarBlockchainIcon(BlockchainType.Zcash.imageUrl) },
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Refresh),
                icon = R.drawable.reset_24,
                onClick = { viewModel.refresh() }
            ),
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Close),
                icon = R.drawable.close_24,
                onClick = onBackPress
            )
        ),
    ) {
        LazyColumn(modifier = Modifier.fillMaxWidth(), state = listState) {

            val autoSelect = viewModel.uiState.autoSelectEnabled

            item {
                VSpacer(12.dp)
                subhead2_grey(
                    modifier = Modifier.padding(horizontal = 32.dp),
                    text = stringResource(R.string.ZcashEndpointSettings_Description)
                )
                VSpacer(24.dp)
                AutoSelectCell(
                    enabled = autoSelect,
                    onCheckedChange = { viewModel.onToggleAutoSelect(it) }
                )
                VSpacer(24.dp)
            }

            item {
                CellUniversalLawrenceSection(viewModel.uiState.defaultItems) { item ->
                    ZcashEndpointRow(item, enabled = !autoSelect) {
                        viewModel.onSelectEndpoint(item.endpoint)
                    }
                }
            }

            if (viewModel.uiState.customItems.isNotEmpty()) {
                customEndpointListSection(
                    items = viewModel.uiState.customItems,
                    revealedCardId = revealedCardId,
                    onClick = { if (!autoSelect) viewModel.onSelectEndpoint(it) },
                    onReveal = { id -> if (revealedCardId != id) revealedCardId = id },
                    onConceal = { revealedCardId = null },
                    onDelete = {
                        viewModel.onRemoveCustomEndpoint(it)
                        HudHelper.showErrorMessage(view, R.string.Hud_Removed)
                    }
                )
            }

            item {
                Spacer(Modifier.height(32.dp))
                AddButton { navigation.add(ZcashAddEndpointPage) }
                Spacer(Modifier.height(60.dp))
            }
        }
    }
}

private fun LazyListScope.customEndpointListSection(
    items: List<ZcashNetworkViewModel.ViewItem>,
    revealedCardId: String?,
    onClick: (ZcashEndpoint) -> Unit,
    onReveal: (String) -> Unit,
    onConceal: () -> Unit,
    onDelete: (ZcashEndpoint) -> Unit,
) {
    item {
        Spacer(Modifier.height(32.dp))
        HeaderText(stringResource(R.string.EvmNetwork_Added))
    }
    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
        val showDivider = showDivider(items.size, index)
        val shape = getShape(items.size, index)
        HSSwipeToReveal(
            revealed = revealedCardId == item.id,
            onReveal = { onReveal(item.id) },
            onConceal = onConceal,
            actions = {
                HsIconButton(
                    modifier = Modifier.fillMaxHeight().width(88.dp),
                    onClick = { onDelete(item.endpoint) },
                    content = {
                        Icon(
                            painter = painterResource(R.drawable.minus_e_24),
                            tint = ComposeAppTheme.colors.grey,
                            contentDescription = "delete",
                        )
                    }
                )
            },
            content = {
                ZcashEndpointCell(shape, showDivider, item) { onClick(item.endpoint) }
            }
        )
    }
}

@Composable
private fun ZcashEndpointCell(
    shape: Shape,
    showDivider: Boolean,
    item: ZcashNetworkViewModel.ViewItem,
    onItemClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(ComposeAppTheme.colors.lawrence)
            .clickable { onItemClick() },
        contentAlignment = Alignment.Center
    ) {
        if (showDivider) HsDivider(modifier = Modifier.align(Alignment.TopCenter))
        Row(
            modifier = Modifier.padding(vertical = 12.dp, horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                headline2_leah(
                    text = item.name.ifBlank { stringResource(R.string.WalletConnect_Unnamed) },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                subhead2_grey(text = item.url)
            }
            PingBadge(item.ping)
            if (item.selected) {
                Spacer(Modifier.width(16.dp))
                Icon(
                    modifier = Modifier.size(20.dp),
                    painter = painterResource(R.drawable.check_24),
                    tint = ComposeAppTheme.colors.jacob,
                    contentDescription = null
                )
            }
        }
    }
}

@Composable
private fun AutoSelectCell(
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    CellUniversalLawrenceSection(
        listOf {
            RowUniversal(modifier = Modifier.padding(horizontal = 16.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    body_leah(text = stringResource(R.string.NetworkSettings_AutoSelect))
                    Spacer(Modifier.height(1.dp))
                    subhead2_grey(text = stringResource(R.string.ZcashEndpointSettings_AutoSelectDescription))
                }
                Spacer(Modifier.width(12.dp))
                HsSwitch(
                    checked = enabled,
                    onCheckedChange = onCheckedChange,
                )
            }
        }
    )
}

@Composable
private fun ZcashEndpointRow(
    item: ZcashNetworkViewModel.ViewItem,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    RowUniversal(
        onClick = if (enabled) onClick else null,
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            body_leah(
                text = item.name.ifBlank { stringResource(R.string.WalletConnect_Unnamed) },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(1.dp))
            subhead2_grey(
                text = item.url,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        PingBadge(item.ping)
        if (item.selected) {
            Spacer(Modifier.width(16.dp))
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(R.drawable.check_24),
                tint = ComposeAppTheme.colors.jacob,
                contentDescription = null
            )
        }
    }
}

@Composable
private fun AddButton(onClick: () -> Unit) {
    CellUniversalLawrenceSection(listOf {
        RowUniversal(onClick = onClick, modifier = Modifier.padding(horizontal = 16.dp)) {
            Icon(
                painter = painterResource(R.drawable.plus_24),
                modifier = Modifier.size(24.dp),
                tint = ComposeAppTheme.colors.grey,
                contentDescription = null
            )
            Spacer(Modifier.width(16.dp))
            body_leah(text = stringResource(R.string.EvmNetwork_AddNew))
        }
    })
}
