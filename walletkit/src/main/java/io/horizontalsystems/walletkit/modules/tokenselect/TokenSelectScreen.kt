package io.horizontalsystems.walletkit.modules.tokenselect

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.node.Ref
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.balance.BalanceViewItem2
import io.horizontalsystems.walletkit.modules.balance.ui.BalanceCardInner2
import io.horizontalsystems.walletkit.modules.balance.ui.BalanceCardSubtitleType
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.ListEmptyView
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottom.BottomSearchBar
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun TokenSelectScreen(
    navigation: HSNavigation,
    title: String,
    onClickItem: (BalanceViewItem2) -> Unit,
    viewModel: TokenSelectViewModel,
    header: @Composable (() -> Unit)? = null
) {
    var searchQuery by remember { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()
    val uiState = viewModel.uiState

    val tabs = uiState.tabs
    val selectedIndex = tabs.indexOf(uiState.selectedTab)

    HSScaffold(
        title = title,
        onBack = { navigation.removeLastOrNull() },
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
                                modifier = Modifier.testTag(TestTags.tokenSelectTab(it.testTagSuffix)),
                            )
                        },
                        selectedIndex = selectedIndex,
                        onSelect = { viewModel.onTabSelected(tabs[it]) },
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
            ) {
                key(tabs) {
                    HSTabsFolderContent(
                        selectedTab = selectedIndex,
                        modifier = Modifier.fillMaxSize(),
                    ) { tabIndex ->
                        // The tab being left stays on screen until it has faded out. Each tab
                        // keeps the last state the view model had for it, so it never draws
                        // the next tab's tokens.
                        val ownState = remember { Ref<TokenSelectUiState>() }
                        if (tabIndex == selectedIndex) {
                            ownState.value = uiState
                        }
                        val tabState = ownState.value ?: return@HSTabsFolderContent

                        if (tabState.noItems) {
                            Column(modifier = Modifier.fillMaxSize()) {
                                header?.invoke()
                                ListEmptyView(
                                    text = stringResource(if (tabState.hasAssets) R.string.Search_NotFounded else R.string.Balance_NoAssetsToSend),
                                    icon = R.drawable.wallet_in_24
                                )
                            }
                        } else {
                            val lazyListState = rememberSaveable(
                                tabState.items.size,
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
                                modifier = Modifier
                                    .fillMaxSize()
                                    .imePadding(),
                                state = lazyListState
                            ) {
                                item {
                                    header?.invoke()
                                }
                                val balanceViewItems = tabState.items
                                items(balanceViewItems) { item ->
                                    BalanceCardInner2(
                                        viewItem = item,
                                        // Read live, so that a tab fading out hides its amounts
                                        // as soon as the balance is hidden.
                                        balanceHidden = uiState.balanceHidden,
                                        type = BalanceCardSubtitleType.CoinName,
                                        onClick = {
                                            isSearchActive = false
                                            coroutineScope.launch {
                                                delay(200)
                                                onClickItem.invoke(item)
                                            }
                                        }
                                    )
                                    HsDivider()
                                }
                                item {
                                    VSpacer(88.dp)
                                }
                            }
                        }
                    }
                }

                BottomSearchBar(
                    searchQuery = searchQuery,
                    isSearchActive = isSearchActive,
                    onActiveChange = { isSearchActive = it },
                    onSearchQueryChange = { query ->
                        searchQuery = query
                        viewModel.updateFilter(query)
                    },
                )
            }
        }
    }
}