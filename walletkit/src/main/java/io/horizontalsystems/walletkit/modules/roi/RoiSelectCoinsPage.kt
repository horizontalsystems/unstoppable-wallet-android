package io.horizontalsystems.walletkit.modules.roi

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.ExperimentalMaterialApi
import androidx.compose.material.LocalMinimumInteractiveComponentEnforcement
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSDropdownButton
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.Select
import io.horizontalsystems.walletkit.ui.compose.components.HFillSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HsCheckbox
import io.horizontalsystems.walletkit.ui.compose.components.HsImage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.body_leah
import io.horizontalsystems.walletkit.ui.compose.components.cell.CellUniversal
import io.horizontalsystems.walletkit.ui.compose.components.cell.SectionUniversalLawrence
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_grey
import io.horizontalsystems.walletkit.uiv3.components.menu.MenuGroup
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottom.BottomSearchBar
import kotlinx.serialization.Serializable

@Serializable
data object RoiSelectCoinsPage : HSPage(accessibleWhileLocked = true) {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        RoiSelectCoinsScreen(navigation)
    }

}

@OptIn(ExperimentalMaterialApi::class)
@Composable
fun RoiSelectCoinsScreen(navigation: HSNavigation) {
    val viewModel = viewModel<RoiSelectCoinsViewModel>(factory = RoiSelectCoinsViewModel.Factory())

    val uiState = viewModel.uiState

    var searchQuery by rememberSaveable { mutableStateOf("") }
    var isSearchActive by remember { mutableStateOf(false) }
    val lazyListState = rememberLazyListState()

    // The query outlives the view model when the process is recreated; a new view model starts
    // unfiltered, so give it the restored query.
    LaunchedEffect(viewModel) {
        viewModel.onFilter(searchQuery)
    }

    LaunchedEffect(lazyListState.isScrollInProgress) {
        if (lazyListState.isScrollInProgress && isSearchActive) {
            isSearchActive = false
        }
    }

    HSScaffold(
        title = stringResource(R.string.ROI_SelectCoin_Title),
        onBack = { navigation.removeLastOrNull() },
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Apply),
                enabled = uiState.isSaveable,
                onClick = {
                    viewModel.onApply()
                    navigation.removeLastOrNull()
                }
            )
        ),
    ) {
        // remember, not rememberSaveable: PeriodSelectorDialog is not Bundleable, so saving it
        // threw IllegalStateException on every backgrounding while the picker was open. The state
        // is a transient picker that is cleared on select or dismiss and read nowhere else, so
        // letting it close when the process goes away is the behaviour we want anyway.
        var dialog: PeriodSelectorDialog? by remember { mutableStateOf(null) }

        Column {
            VSpacer(12.dp)
            SectionUniversalLawrence {
                uiState.selectedPeriods.forEachIndexed { i, period ->
                    val text = stringResource(R.string.ROI_Period_N, i + 1)
                    CellUniversal(borderTop = i != 0) {
                        body_leah(text = text)
                        HFillSpacer(16.dp)
                        CompositionLocalProvider(LocalMinimumInteractiveComponentEnforcement provides false) {
                            HSDropdownButton(
                                variant = ButtonVariant.Secondary,
                                title = period.title.getString(),
                                onClick = {
                                    dialog = PeriodSelectorDialog(text, period, i)
                                }
                            )
                        }
                    }
                }
            }

            VSpacer(24.dp)
            CellUniversal {
                body_leah(text = stringResource(R.string.ROI_SelectCoin_SelectAssets))
                HFillSpacer(minWidth = 8.dp)
                body_leah(text = "${uiState.selectedCoins.size}/3")
            }

            LazyColumn(
                modifier = Modifier.imePadding(),
                state = lazyListState,
            ) {
                items(uiState.coinItems) { item ->
                    val checked = uiState.selectedCoins.contains(item.performanceCoin)
                    val view = LocalView.current
                    val onClick = {
                        try {
                            viewModel.onToggle(item, !checked)
                        } catch (e: Throwable) {
                            HudHelper.showWarningMessage(
                                view,
                                text = e.message ?: e.javaClass.simpleName
                            )
                        }
                    }
                    CellUniversal(
                        onClick = { onClick.invoke() }
                    ) {
                        HsImage(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape),
                            url = item.imageUrl,
                            alternativeUrl = item.alternativeImageUrl,
                            placeholder = item.localImage,
                        )
                        HSpacer(16.dp)

                        Column(
                            modifier = Modifier.weight(1f)
                        ) {
                            body_leah(text = item.code)
                            VSpacer(1.dp)
                            subhead1_grey(text = item.name)
                        }
                        HsCheckbox(
                            checked = checked,
                            onCheckedChange = { onClick.invoke() }
                        )
                    }
                }
                item {
                    // room for the search bar, which floats over the end of the list
                    VSpacer(88.dp)
                }
            }
        }

        BottomSearchBar(
            searchQuery = searchQuery,
            isSearchActive = isSearchActive,
            onActiveChange = { isSearchActive = it },
            onSearchQueryChange = { query ->
                searchQuery = query
                viewModel.onFilter(query)
            },
        )

        dialog?.let {
            MenuGroup(
                title = it.title,
                select = Select(it.period, uiState.periods),
                onSelect = { selected ->
                    viewModel.onSelectPeriod(it.index, selected)
                    dialog = null
                },
                onDismiss = {
                    dialog = null
                }
            )
        }

    }
}

data class PeriodSelectorDialog(
    val title: String,
    val period: HsTimePeriodTranslatable,
    val index: Int,
)