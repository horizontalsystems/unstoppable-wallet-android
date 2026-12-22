package io.horizontalsystems.walletkit.ui.compose.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.Icon
import androidx.compose.material.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSCellButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.alternativeImageUrl
import io.horizontalsystems.walletkit.core.iconPlaceholder
import io.horizontalsystems.walletkit.core.imageUrl
import io.horizontalsystems.walletkit.modules.market.MarketViewItem
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.ConcealOnScroll
import io.horizontalsystems.walletkit.uiv3.components.HSSwipeToReveal
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun CoinListOrderable(
    items: List<MarketViewItem>,
    scrollToTop: Boolean,
    onAddFavorite: (String) -> Unit,
    onRemoveFavorite: (String) -> Unit,
    onCoinClick: (String) -> Unit,
    userScrollEnabled: Boolean = true,
    canReorder: Boolean = false,
    showReorderArrows: Boolean = false,
    preItems: LazyListScope.() -> Unit,
    enableManualOrder: () -> Unit,
    onReorder: (from: Int, to: Int) -> Unit
) {
    val coroutineScope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var revealedCardId by remember { mutableStateOf<String?>(null) }
    ConcealOnScroll(listState) { revealedCardId = null }

    LazyColumn(state = listState, userScrollEnabled = userScrollEnabled) {
        preItems.invoke(this)
        itemsIndexed(items, key = { _, item -> item.coinUid }) { index, item ->
            BoxBordered(bottom = true) {
                if (showReorderArrows) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            modifier = Modifier.testTag(TestTags.marketFavoritesMoveUp(item.coinUid)),
                            onClick = { onReorder.invoke(index, index - 1) }
                        ) {
                            Icon(
                                modifier = Modifier.size(20.dp),
                                painter = painterResource(id = R.drawable.arrow_b_up_24),
                                tint = ComposeAppTheme.colors.grey,
                                contentDescription = null
                            )
                        }
                        IconButton(
                            onClick = { onReorder.invoke(index, index + 1) }
                        ) {
                            Icon(
                                modifier = Modifier.size(20.dp),
                                painter = painterResource(id = R.drawable.arrow_b_down_24),
                                tint = ComposeAppTheme.colors.grey,
                                contentDescription = null
                            )
                        }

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
                        )
                    }
                } else {
                    val toggleFavorite = {
                        if (item.favorited) {
                            onRemoveFavorite(item.coinUid)
                        } else {
                            onAddFavorite(item.coinUid)
                        }
                    }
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
                                onClick = { onCoinClick.invoke(item.fullCoin.coin.uid) },
                                onLongClick = {
                                    if (canReorder) {
                                        enableManualOrder()
                                    }
                                }
                            )
                        }
                    )
                }
            }
        }
        item {
            VSpacer(70.dp)
        }
        if (scrollToTop) {
            coroutineScope.launch {
                listState.scrollToItem(0)
            }
        }
    }
}