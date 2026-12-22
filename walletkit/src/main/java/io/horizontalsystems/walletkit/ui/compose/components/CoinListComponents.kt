package io.horizontalsystems.walletkit.ui.compose.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter
import io.horizontalsystems.designkit.components.HSErrorMessage
import io.horizontalsystems.designkit.components.HSErrorMessageButton
import io.horizontalsystems.designkit.components.HSCellButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.alternativeImageUrl
import io.horizontalsystems.walletkit.core.iconPlaceholder
import io.horizontalsystems.walletkit.core.imageUrl
import io.horizontalsystems.walletkit.modules.market.ImageSource
import io.horizontalsystems.walletkit.modules.market.MarketViewItem
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.ConcealOnScroll
import io.horizontalsystems.walletkit.uiv3.components.HSSwipeToReveal
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftImage
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.ImageType
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CoinListSlidable(
    listState: LazyListState = rememberLazyListState(),
    items: List<MarketViewItem>,
    scrollToTop: Boolean,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onCoinClick: (String) -> Unit,
    userScrollEnabled: Boolean = true,
    bottomPadding: Dp = 16.dp,
    preItems: LazyListScope.() -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    var revealedCardId by remember { mutableStateOf<String?>(null) }
    ConcealOnScroll(listState) { revealedCardId = null }

    LazyColumn(
        state = listState,
        userScrollEnabled = userScrollEnabled
    ) {
        preItems.invoke(this)
        itemsIndexed(items, key = { _, item -> item.coinUid }) { _, item ->
            val toggleFavorite = {
                if (item.favorited) {
                    onRemoveFavorite(item.coinUid)
                } else {
                    onAddFavorite(item.coinUid)
                }
            }
            Box {
                HSSwipeToReveal(
                    revealed = revealedCardId == item.coinUid,
                    onReveal = {
                        if (revealedCardId != item.coinUid) {
                            revealedCardId = item.coinUid
                        }
                    },
                    onConceal = {
                        revealedCardId = null
                    },
                    onFullSwipe = toggleFavorite,
                    actions = {
                        HSCellButton(
                            icon = painterResource(if (item.favorited) R.drawable.heart_off_24 else R.drawable.heart_24),
                            contentDescription = stringResource(if (item.favorited) R.string.CoinPage_Unfavorite else R.string.CoinPage_Favorite),
                            iconTint = ComposeAppTheme.colors.blade,
                            backgroundColor = if (item.favorited) ComposeAppTheme.colors.lucian else ComposeAppTheme.colors.orange
                        ) {
                            toggleFavorite()
                            coroutineScope.launch {
                                delay(200)
                                revealedCardId = null
                            }
                        }
                    },
                    content = {
                        MarketCoin(
                            title = item.fullCoin.coin.code,
                            subtitle = item.subtitle,
                            coinIconUrl = item.fullCoin.coin.imageUrl,
                            alternativeCoinIconUrl = item.fullCoin.coin.alternativeImageUrl,
                            coinIconPlaceholder = item.fullCoin.iconPlaceholder,
                            value = item.value,
                            marketDataValue = item.marketDataValue,
                            label = item.rank,
                            advice = item.signal,
                            onClick = { onCoinClick.invoke(item.fullCoin.coin.uid) }
                        )
                    }
                )
                HsDivider(modifier = Modifier.align(Alignment.BottomCenter))
            }
        }
        item {
            VSpacer(bottomPadding)
        }
        if (scrollToTop) {
            coroutineScope.launch {
                listState.scrollToItem(0)
            }
        }
    }
}

@Composable
fun CoinList(
    listState: LazyListState = rememberLazyListState(),
    items: List<MarketViewItem>,
    scrollToTop: Boolean,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onCoinClick: (String) -> Unit,
    userScrollEnabled: Boolean = true,
    itemModifier: (MarketViewItem) -> Modifier = { Modifier },
    favoriteModifier: (MarketViewItem) -> Modifier = { Modifier },
    preItems: LazyListScope.() -> Unit
) {
    val coroutineScope = rememberCoroutineScope()

    LazyColumn(state = listState, userScrollEnabled = userScrollEnabled) {
        preItems.invoke(this)
        itemsIndexed(items, key = { _, item -> item.coinUid }) { _, item ->
            BoxBordered(bottom = true) {
                Row(
                    modifier = itemModifier(item)
                        .fillMaxWidth()
                        .clickable { onCoinClick.invoke(item.fullCoin.coin.uid) },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        CellPrimary(
                            left = {
                                CellLeftImage(
                                    type = ImageType.Ellipse,
                                    size = 32,
                                    painter = rememberAsyncImagePainter(
                                        model = item.fullCoin.coin.imageUrl,
                                        error = item.fullCoin.coin.alternativeImageUrl?.let { alternativeUrl ->
                                            rememberAsyncImagePainter(
                                                model = alternativeUrl,
                                                error = painterResource(item.fullCoin.iconPlaceholder)
                                            )
                                        } ?: painterResource(item.fullCoin.iconPlaceholder)
                                    ),
                                )
                            },
                            middle = {
                                CellMiddleInfo(
                                    title = item.fullCoin.coin.code.hs,
                                    badge = item.signal?.name?.hs,
                                    subtitle = item.subtitle.hs,
                                    subtitleBadge = item.rank?.hs,
                                )
                            },
                            right = {
                                CellRightInfo(
                                    title = item.value.hs,
                                    subtitle = marketDataValueComponent(item.marketDataValue)
                                )
                            },
                        )
                    }
                    if (item.favorited) {
                        HsIconButton(
                            modifier = favoriteModifier(item)
                                .padding(end = 16.dp)
                                .size(20.dp),
                            onClick = {
                                onRemoveFavorite(item.coinUid)
                            }
                        ) {
                            Icon(
                                modifier = Modifier.size(20.dp),
                                painter = painterResource(id = R.drawable.heart_filled_24),
                                contentDescription = "heart icon button",
                                tint = ComposeAppTheme.colors.orange
                            )
                        }
                    } else {
                        HsIconButton(
                            modifier = favoriteModifier(item)
                                .padding(end = 16.dp)
                                .size(20.dp),
                            onClick = {
                                onAddFavorite(item.coinUid)
                            }
                        ) {
                            Icon(
                                modifier = Modifier.size(20.dp),
                                painter = painterResource(id = R.drawable.heart_24),
                                contentDescription = "heart icon button",
                                tint = ComposeAppTheme.colors.grey
                            )
                        }
                    }
                }
            }
        }
        item {
            Spacer(modifier = Modifier.height(32.dp))
        }
        if (scrollToTop) {
            coroutineScope.launch {
                listState.scrollToItem(0)
            }
        }
    }
}

@Composable
fun ListErrorView(
    errorText: String,
    onClick: () -> Unit
) {
    ListErrorView(
        errorText = errorText,
        icon = R.drawable.warning_filled_24,
        onClick = onClick,
    )
}

@Composable
fun ListErrorView(
    errorText: String,
    @DrawableRes icon: Int = R.drawable.warning_filled_24,
    onClick: () -> Unit
) {
    ScreenMessageWithAction(
        text = errorText,
        icon = icon,
    ) {
        HSErrorMessageButton(
            title = stringResource(R.string.Button_Retry),
            onClick = onClick
        )
    }
}

@Composable
fun ListEmptyView(
    modifier: Modifier = Modifier,
    paddingValues: PaddingValues = PaddingValues(),
    text: String,
    @DrawableRes icon: Int
) {
    ScreenMessageWithAction(
        modifier = modifier,
        paddingValues = paddingValues,
        text = text,
        icon = icon
    )
}

@Composable
fun ScreenMessageWithAction(
    text: String,
    @DrawableRes icon: Int,
    modifier: Modifier = Modifier,
    paddingValues: PaddingValues = PaddingValues(),
    actionsComposable: (@Composable () -> Unit)? = null
) {
    Column(
        modifier = modifier
            .padding(paddingValues)
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        HSErrorMessage(
            icon = painterResource(icon),
            subtitle = text,
            iconContentDescription = text,
            buttons = actionsComposable?.let { actions -> { actions() } },
        )
        VSpacer(62.dp)
    }
}

@Composable
fun DescriptionCard(title: String?, description: String, image: ImageSource) {
    Column {
        Row(
            modifier = Modifier
                .height(108.dp)
                .background(ComposeAppTheme.colors.tyler),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier
                    .padding(start = 16.dp, end = 8.dp)
                    .weight(1f)
            ) {
                title?.let {
                    Text(
                        text = it,
                        style = ComposeAppTheme.typography.headline1,
                        color = ComposeAppTheme.colors.leah,
                    )
                    VSpacer(6.dp)
                }
                subhead2_grey(
                    text = description,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Image(
                painter = image.painter(),
                contentDescription = "category image",
                modifier = Modifier
                    .fillMaxHeight()
                    .width(76.dp),
            )
        }
    }
}

@Preview
@Composable
fun PreviewScreenMessageWithAction() {
    ComposeAppTheme {
        ScreenMessageWithAction(
            text = "Sync error. Try again",
            icon = R.drawable.warning_filled_24
        )
    }
}

@Preview
@Composable
fun PreviewListErrorView() {
    ComposeAppTheme {
        ListErrorView(errorText = "Sync error. Try again") {
        }
    }
}
