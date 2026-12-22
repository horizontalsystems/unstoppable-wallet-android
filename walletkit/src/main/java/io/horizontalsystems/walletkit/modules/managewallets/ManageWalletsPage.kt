package io.horizontalsystems.walletkit.modules.managewallets

import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.walletkit.uiv3.TestTags
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.testTag
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.modules.addtoken.AddTokenPage
import io.horizontalsystems.walletkit.modules.configuredtoken.ConfiguredTokenInfoSheet
import io.horizontalsystems.walletkit.modules.enablecoin.restoresettings.AccountPickerResult
import io.horizontalsystems.walletkit.modules.enablecoin.restoresettings.RestoreSettingsViewModel
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.nav3.observeResult
import io.horizontalsystems.walletkit.modules.restoreaccount.restoreblockchains.CoinViewItem
import io.horizontalsystems.walletkit.modules.restoreconfig.BirthdayHeightConfigPage
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.ListEmptyView
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottom.BottomSearchBar
import io.horizontalsystems.walletkit.uiv3.components.bottom.BottomSearchBarSpace
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftImage
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightControlsSwitcher
import io.horizontalsystems.walletkit.uiv3.components.cell.ImageType
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.marketkit.models.Token
import kotlinx.serialization.Serializable

@Serializable
data object ManageWalletsPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val vmFactory = remember { ManageWalletsModule.Factory() }
        val viewModel = viewModel<ManageWalletsViewModel>(factory = vmFactory)
        val restoreSettingsViewModel = viewModel<RestoreSettingsViewModel>(factory = vmFactory)

        ManageWalletsScreen(
            navigation,
            viewModel,
            restoreSettingsViewModel
        )
    }

}

@OptIn(ExperimentalAnimationApi::class)
@Composable
private fun ManageWalletsScreen(
    navigation: HSNavigation,
    viewModel: ManageWalletsViewModel,
    restoreSettingsViewModel: RestoreSettingsViewModel
) {
    val uiState = viewModel.uiState
    var searchQuery by remember { mutableStateOf(uiState.searchQuery) }
    var isSearchActive by remember { mutableStateOf(false) }

    val tabs = uiState.tabs
    val selectedIndex = tabs.indexOf(uiState.selectedTab)

    val resultKey = observeResult<BirthdayHeightConfigPage.Result> {
        if (it.config != null) {
            restoreSettingsViewModel.onEnter(it.config)
        } else {
            restoreSettingsViewModel.onCancelEnterBirthdayHeight()
        }
    }

    restoreSettingsViewModel.openBirthdayHeightConfig?.let { token ->
        restoreSettingsViewModel.birthdayHeightConfigOpened()

        navigation.slideFromRightForResult(BirthdayHeightConfigPage(token.blockchainType), resultKey)

        stat(page = StatPage.CoinManager, event = StatEvent.Open(StatPage.BirthdayInput))
    }

    val accountPickerKey = observeResult<AccountPickerResult> {
        restoreSettingsViewModel.onAccountPickerResult(it)
    }

    restoreSettingsViewModel.openAccountPicker?.let { page ->
        restoreSettingsViewModel.accountPickerOpened()
        navigation.slideFromRightForResult(page, accountPickerKey)
    }

    HSScaffold(
        title = stringResource(id = R.string.ManageCoins_title),
        onBack = { navigation.removeLastOrNull() },
        menuItems = if (viewModel.addTokenEnabled) {
            listOf(
                MenuItem(
                    title = TranslatableString.ResString(R.string.ManageCoins_AddToken),
                    icon = R.drawable.plus_24,
                    testTag = TestTags.MANAGE_COINS_ADD_TOKEN,
                    onClick = {
                        navigation.slideFromRight(AddTokenPage)

                        stat(
                            page = StatPage.CoinManager,
                            event = StatEvent.Open(StatPage.AddToken)
                        )
                    }
                ))
        } else {
            listOf()
        },
    ) {
        Column {
            // The tabs follow the wallet's blockchains. Keyed by them, the folder starts on
            // the selected tab when they change; only a tab the user picks animates.
            key(tabs) {
                if (tabs.isNotEmpty()) {
                    HSTabsFolder(
                        tabs = tabs.map {
                            HSFolderTab(
                                title = it.title,
                                modifier = Modifier.testTag(TestTags.manageTab(it.testTagSuffix)),
                            )
                        },
                        selectedIndex = selectedIndex,
                        onSelect = { viewModel.onTabSelected(tabs[it]) },
                    )
                }
            }
            Box(
                modifier = Modifier.fillMaxSize()
            ) {
                key(tabs) {
                    HSTabsFolderContent(
                        selectedTab = selectedIndex,
                        modifier = Modifier.fillMaxSize(),
                    ) { tabIndex ->
                        // The tab being left stays on screen until it has faded out. Each tab keeps
                        // the last tokens the view model had for it, so it never draws the next tab's.
                        val ownItems = remember { Ref<List<CoinViewItem<Token>>>() }
                        if (tabIndex == selectedIndex) {
                            ownItems.value = uiState.items
                        }
                        val tabItems = ownItems.value ?: return@HSTabsFolderContent

                        if (tabItems.isEmpty()) {
                            ListEmptyView(
                                text = stringResource(R.string.Search_NotFounded),
                                icon = R.drawable.warning_filled_24
                            )
                        } else {
                            val lazyListState = rememberSaveable(
                                tabItems.size,
                                saver = LazyListState.Saver
                            ) {
                                LazyListState()
                            }

                            LaunchedEffect(lazyListState.isScrollInProgress) {
                                if (lazyListState.isScrollInProgress) {
                                    if (isSearchActive) {
                                        isSearchActive = false
                                    }
                                }
                            }

                            LazyColumn(
                                state = lazyListState
                            ) {
                                items(tabItems) { viewItem ->
                                    CoinCell(
                                        viewItem = viewItem,
                                        onItemClick = {
                                            if (viewItem.enabled) {
                                                viewModel.disable(viewItem.item)

                                                stat(
                                                    page = StatPage.CoinManager,
                                                    event = StatEvent.DisableToken(viewItem.item)
                                                )
                                            } else {
                                                viewModel.enable(viewItem.item)

                                                stat(
                                                    page = StatPage.CoinManager,
                                                    event = StatEvent.EnableToken(viewItem.item)
                                                )
                                            }
                                        },
                                        onInfoClick = {
                                            navigation.slideFromBottom(
                                                ConfiguredTokenInfoSheet(viewItem.item)
                                            )

                                            stat(
                                                page = StatPage.CoinManager,
                                                event = StatEvent.OpenTokenInfo(viewItem.item)
                                            )
                                        }
                                    )
                                    HsDivider()
                                }
                                item { BottomSearchBarSpace() }
                            }
                        }
                    }
                }
                BottomSearchBar(
                    searchQuery = searchQuery,
                    isSearchActive = isSearchActive,
                    onActiveChange = { active ->
                        isSearchActive = active
                    },
                    onSearchQueryChange = { query ->
                        viewModel.updateFilter(query)
                        searchQuery = query
                    }
                )
            }
        }
    }
}

@Composable
private fun CoinCell(
    viewItem: CoinViewItem<Token>,
    onItemClick: () -> Unit,
    onInfoClick: () -> Unit
) {
    CellPrimary(
        left = {
            CellLeftImage(
                painter = viewItem.imageSource.painter(),
                type = ImageType.Ellipse,
                size = 32
            )
        },
        middle = {
            CellMiddleInfo(
                title = viewItem.title.hs,
                badge = viewItem.label?.hs,
                subtitle = viewItem.subtitle.hs,
            )
        },
        right = {
            CellRightControlsSwitcher(
                checked = viewItem.enabled,
                modifier = Modifier.testTag(
                    TestTags.manageCoin(viewItem.item.coin.code, viewItem.item.blockchainType.uid)
                ),
                infoModifier = Modifier.testTag(
                    TestTags.manageCoinsInfo(viewItem.item.coin.code, viewItem.item.blockchainType.uid)
                ),
                onInfoClick = if (viewItem.hasInfo) onInfoClick else null,
                onCheckedChange = { onItemClick.invoke() }
            )
        },
        onClick = onItemClick,
    )
}
