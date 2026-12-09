package io.horizontalsystems.walletkit.modules.market.etf

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSDropdownButton
import io.horizontalsystems.designkit.components.HSLoader
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.core.stats.statSortType
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.helpers.DateHelper
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.coin.overview.ui.ChartTab
import io.horizontalsystems.walletkit.modules.coin.overview.ui.GraphicLine
import io.horizontalsystems.walletkit.modules.coin.overview.ui.Loading
import io.horizontalsystems.walletkit.modules.market.ImageSource
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.HSSwipeRefresh
import io.horizontalsystems.walletkit.ui.compose.Select
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.DescriptionCard
import io.horizontalsystems.walletkit.ui.compose.components.GraphicBarsWithNegative
import io.horizontalsystems.walletkit.ui.compose.components.HFillSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HeaderSorting
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.ListErrorView
import io.horizontalsystems.walletkit.ui.compose.components.MarketCoin
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.cell.CellUniversalFixedHeight
import io.horizontalsystems.walletkit.ui.compose.components.headline2_leah
import io.horizontalsystems.walletkit.ui.compose.components.micro_grey
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_leah
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_lucian
import io.horizontalsystems.walletkit.ui.compose.components.subhead1_remus
import io.horizontalsystems.walletkit.ui.compose.components.subhead2_grey
import io.horizontalsystems.walletkit.ui.compose.components.title3_leah
import io.horizontalsystems.walletkit.ui.compose.hsRememberLazyListState
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.menu.MenuGroup
import io.horizontalsystems.walletkit.uiv3.components.tabs.TabItem
import io.horizontalsystems.marketkit.models.EtfPoint
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import kotlin.math.abs
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.walletkit.uiv3.TestTags
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.saveable.rememberSaveableStateHolder

@Serializable
data object EtfPage : HSPage(accessibleWhileLocked = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val factory = remember { EtfModule.Factory() }
        val viewModel = viewModel<EtfViewModel>(factory = factory)
        EtfPage(viewModel, navigation)
    }
}

@Composable
fun EtfPage(
    viewModel: EtfViewModel,
    navigation: HSNavigation
) {
    val tabs = EtfModule.EtfTab.entries
    var selectedTab by remember { mutableStateOf(EtfModule.EtfTab.BtcTab) }
    val tabStates = rememberSaveableStateHolder()

    // The view model holds one tab's data. It loads for the selected tab, not from each
    // tab's content: a tab picked again while it fades out is reused and would not reload.
    LaunchedEffect(selectedTab) {
        viewModel.loadData(selectedTab.key)
    }

    HSScaffold(
        title = "",
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Close),
                icon = R.drawable.close_24,
                onClick = {
                    navigation.removeLastOrNull()
                }
            )
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
        ) {
            HSTabsFolder(
                tabs = tabs.map {
                    HSFolderTab(
                        title = stringResource(id = it.titleResId),
                        modifier = Modifier.testTag(TestTags.etfTab(it.key)),
                    )
                },
                selectedIndex = selectedTab.ordinal,
                onSelect = { selectedTab = tabs[it] },
            )
            HSTabsFolderContent(
                selectedTab = selectedTab.ordinal,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                tabStates.SaveableStateProvider(page) {
                    EtfByChain(tabs[page], viewModel)
                }
            }
        }
    }
}

@Composable
fun EtfByChain(
    tab: EtfModule.EtfTab,
    viewModel: EtfViewModel,
) {
    val uiState = viewModel.uiState
    val description = stringResource(id = R.string.MarketEtf_EtfDescription, tab.chainName)
    var openPeriodSelector by rememberSaveable { mutableStateOf(false) }
    var openSortingSelector by rememberSaveable { mutableStateOf(false) }

    HSSwipeRefresh(
        refreshing = uiState.isRefreshing,
        onRefresh = {
            viewModel.refresh()
        }
    ) {
        Crossfade(uiState.viewState, label = "") { viewState ->
            when (viewState) {
                ViewState.Loading -> {
                    Loading()
                }

                is ViewState.Error -> {
                    ListErrorView(
                        stringResource(R.string.SyncError),
                        viewModel::onErrorClick
                    )
                }

                ViewState.Success -> {
                    val listState = hsRememberLazyListState(
                        2,
                        uiState.sortBy,
                        uiState.listTimePeriod
                    )
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(ComposeAppTheme.colors.lawrence),
                        state = listState,
                        contentPadding = PaddingValues(bottom = 32.dp),
                    ) {
                        item {
                            DescriptionCard(
                                null,
                                description,
                                ImageSource.Remote(tab.headerImage)
                            )
                        }
                        item {
                            Column(
                                modifier = Modifier.background(ComposeAppTheme.colors.tyler)
                            ) {
                                ChartEtf(
                                    uiState.chartDataLoading,
                                    uiState.etfPoints,
                                    uiState.currency
                                )
                                VSpacer(height = 8.dp)
                                ChartTab(
                                    tabItems = uiState.chartTabs,
                                    onSelect = { tab ->
                                        viewModel.onSelectChartInterval(tab)
                                    }
                                )
                            }
                        }
                        stickyHeader {
                            HeaderSorting(
                                borderBottom = true,
                                borderTop = true,
                                backgroundColor = ComposeAppTheme.colors.lawrence
                            ) {
                                HSpacer(width = 16.dp)
                                HSDropdownButton(
                                    variant = ButtonVariant.Secondary,
                                    title = stringResource(uiState.sortBy.titleResId),
                                    onClick = {
                                        openSortingSelector = true
                                    },
                                )
                                HSpacer(width = 8.dp)
                                HSDropdownButton(
                                    variant = ButtonVariant.Secondary,
                                    title = stringResource(uiState.listTimePeriod.titleResId),
                                    onClick = {
                                        openPeriodSelector = true
                                    },
                                )
                                HSpacer(width = 16.dp)
                            }
                        }
                        items(uiState.viewItems) { viewItem ->
                            MarketCoin(
                                title = viewItem.title,
                                subtitle = viewItem.subtitle,
                                coinIconUrl = viewItem.iconUrl,
                                coinIconPlaceholder = R.drawable.ic_platform_placeholder_24,
                                value = viewItem.value,
                                marketDataValue = viewItem.subvalue,
                                label = viewItem.rank,
                            )
                            HsDivider()
                        }
                    }
                }
            }
        }
    }
    if (openPeriodSelector) {
        MenuGroup(
            title = stringResource(R.string.CoinPage_Period),
            select = Select(uiState.listTimePeriod, EtfListTimePeriod.entries),
            onSelect = { selected ->
                viewModel.onSelectTimeDuration(selected)
                openPeriodSelector = false

                stat(
                    page = StatPage.GlobalMetricsEtf,
                    event = StatEvent.SwitchPeriod(selected.statPeriod)
                )
            },
            onDismiss = {
                openPeriodSelector = false
            }
        )
    }
    if (openSortingSelector) {
        MenuGroup(
            title = stringResource(R.string.Market_Sort_PopupTitle),
            select = Select(uiState.sortBy, viewModel.sortByOptions),
            onSelect = { selected ->
                viewModel.onSelectSortBy(selected)
                openSortingSelector = false

                stat(
                    page = StatPage.GlobalMetricsEtf,
                    event = StatEvent.SwitchSortType(selected.statSortType)
                )
            },
            onDismiss = {
                openSortingSelector = false
            }
        )
    }
}

@Composable
fun ChartEtf(loading: Boolean, etfPoints: List<EtfPoint>, currency: Currency) {
    val keys = mutableListOf<Long>()
    val dataDailyInflow = linkedMapOf<Long, Float>()
    val dataTotalInflow = linkedMapOf<Long, Float>()

    etfPoints.forEach { point ->
        val timestamp = point.date.time / 1000

        keys.add(timestamp)
        dataDailyInflow[timestamp] = point.dailyInflow.toFloat()
        dataTotalInflow[timestamp] = point.totalInflow.toFloat()
    }

    var selectedKey by remember {
        mutableStateOf<Long?>(null)
    }

    val isSelected by remember {
        derivedStateOf {
            selectedKey != null
        }
    }

    val context = LocalContext.current
    LaunchedEffect(selectedKey) {
        if (isSelected) {
            HudHelper.vibrate(context)
        }
    }

    val etfPoint = if (isSelected) {
        etfPoints.firstOrNull { it.date.time / 1000 == selectedKey }
    } else {
        etfPoints.lastOrNull()
    }

    val dailyInflow = etfPoint?.dailyInflow
    val totalAssets = etfPoint?.totalAssets
    val dateStr = if (isSelected) {
        etfPoint?.date?.let { DateHelper.getFullDate(it) }
    } else {
        null
    }

    val dailyInflowStr = dailyInflow?.let {
        val sign = when {
            it == BigDecimal.ZERO -> ""
            it < BigDecimal.ZERO -> "-"
            else -> "+"
        }
        sign + App.numberFormatter.formatFiatShort(it.abs(), currency.symbol, currency.decimal)
    }
    val dailyInflowPositive = dailyInflow != null && dailyInflow > BigDecimal.ZERO

    val totalAssetsStr = totalAssets?.let {
        App.numberFormatter.formatFiatShort(it, currency.symbol, currency.decimal)
    }

    val labelTop = etfPoints.maxOfOrNull { it.dailyInflow }?.let {
        App.numberFormatter.formatFiatShort(it, currency.symbol, currency.decimal)
    } ?: ""

    val labelBottom = etfPoints.minOfOrNull { it.dailyInflow }?.let {
        val sign = when {
            it < BigDecimal.ZERO -> "-"
            else -> ""
        }

        sign + App.numberFormatter.formatFiatShort(it.abs(), currency.symbol, currency.decimal)
    } ?: ""

    Column {
        ChartHeader(
            mainValue = totalAssetsStr,
            mainValueStyleLarge = !isSelected,
            mainSubvalue = dateStr,
            secondaryValue = dailyInflowStr,
            secondaryValuePositive = dailyInflowPositive,
            tertiaryTitle = "",
            tertiaryValue = null
        )

        val loadingModifier = if (loading) Modifier.alpha(0.5f) else Modifier
        Box(
            modifier = loadingModifier
                .fillMaxWidth()
                .height(160.dp)
        ) {
            Column(modifier = Modifier.matchParentSize()) {
                if (dataDailyInflow.isNotEmpty()) {
                    ChartLabelTop(labelTop)

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp)
                    ) {
                        val color = if (isSelected) {
                            ComposeAppTheme.colors.andy
                        } else {
                            ComposeAppTheme.colors.remus
                        }
                        val colorNegative = if (isSelected) {
                            ComposeAppTheme.colors.andy
                        } else {
                            ComposeAppTheme.colors.lucian
                        }

                        GraphicBarsWithNegative(
                            modifier = Modifier.matchParentSize(),
                            data = dataDailyInflow,
                            color = color,
                            colorNegative = colorNegative,
                        )
                        GraphicLine(
                            modifier = Modifier.matchParentSize(),
                            data = dataTotalInflow,
                            color = ComposeAppTheme.colors.andy,
                            selectedItemKey = selectedKey
                        )
                        GraphicPointer(
                            modifier = Modifier.matchParentSize(),
                            keys = keys,
                            onSelect = {
                                selectedKey = it
                            }
                        )
                    }

                    ChartLabelBottom(labelBottom)
                }
            }

            if (loading) {
                HSLoader(modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun GraphicPointer(
    modifier: Modifier = Modifier,
    keys: List<Long>,
    onSelect: (Long?) -> Unit
) {
    var selectedX by remember {
        mutableStateOf<Float?>(null)
    }
    val lineColor = ComposeAppTheme.colors.leah
    Canvas(
        modifier = modifier
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { offset ->
                        selectedX = offset.x
                    },
                    onTap = {
                        selectedX = null
                    }
                )
            }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDrag = { change: PointerInputChange, _: Offset ->
                        selectedX = change.position.x
                    },
                    onDragEnd = {
                        selectedX = null
                    }
                )
            },
        onDraw = {
            val canvasWidth = size.width
            val pointedXPercentage = selectedX?.div(canvasWidth)

            val minKey = keys.min()
            val maxKey = keys.max()

            val interval = maxKey - minKey

            val nearestKey = pointedXPercentage?.let {
                val pointedKeyCalculatedValue = interval * it + minKey
                keys.minBy {
                    abs(it - pointedKeyCalculatedValue)
                }
            }

            nearestKey?.let {
                val percentage = (nearestKey - minKey) / interval.toFloat()

                val x = percentage * canvasWidth

                drawLine(lineColor, Offset(x, 0f), Offset(x, size.height))
            }

            onSelect.invoke(nearestKey)
        }
    )
}

@Composable
private fun ChartLabelBottom(labelBottom: String) {
    val colors = ComposeAppTheme.colors
    Row(
        modifier = Modifier
            .height(20.dp)
            .fillMaxWidth()
            .drawBehind {
                val pathEffect =
                    PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                drawLine(
                    color = colors.blade,
                    start = Offset(0f, 0f),
                    end = Offset(size.width, 0f),
                    pathEffect = pathEffect
                )
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        micro_grey(text = labelBottom)
    }
}

@Composable
private fun ChartLabelTop(
    labelTop: String,
) {
    val colors = ComposeAppTheme.colors

    Row(
        modifier = Modifier
            .height(20.dp)
            .fillMaxWidth()
            .drawBehind {
                val pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f), 0f)
                drawLine(
                    color = colors.blade,
                    start = Offset(0f, size.height),
                    end = Offset(size.width, size.height),
                    pathEffect = pathEffect
                )
            }
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        micro_grey(text = labelTop)
    }
}

@Composable
private fun ChartHeader(
    mainValue: String?,
    mainValueStyleLarge: Boolean,
    mainSubvalue: String?,
    secondaryValue: String?,
    secondaryValuePositive: Boolean,
    tertiaryTitle: String,
    tertiaryValue: String?,
) {
    CellUniversalFixedHeight(
        borderTop = false,
        height = 64.dp
    ) {
        Column {
            Row {
                mainValue?.let {
                    if (mainValueStyleLarge) {
                        title3_leah(
                            modifier = Modifier.alignByBaseline(),
                            text = it
                        )
                    } else {
                        headline2_leah(
                            modifier = Modifier.alignByBaseline(),
                            text = it
                        )
                    }
                    HSpacer(width = 4.dp)
                }
                secondaryValue?.let {
                    if (secondaryValuePositive) {
                        subhead1_remus(
                            modifier = Modifier.alignByBaseline(),
                            text = it
                        )
                    } else {
                        subhead1_lucian(
                            modifier = Modifier.alignByBaseline(),
                            text = it
                        )
                    }
                }
            }
            mainSubvalue?.let {
                VSpacer(height = 1.dp)
                subhead2_grey(text = it)
            }
        }
        HFillSpacer(minWidth = 8.dp)
        Column(horizontalAlignment = Alignment.End) {
            subhead2_grey(text = tertiaryTitle)
            tertiaryValue?.let {
                subhead1_leah(text = it)
            }
        }
    }
}
