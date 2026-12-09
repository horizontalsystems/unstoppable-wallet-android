package io.horizontalsystems.walletkit.uiv3.components.controls

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.badge
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.modules.multiswap.AmountInput
import io.horizontalsystems.walletkit.modules.multiswap.FiatAmountInput
import io.horizontalsystems.walletkit.ui.compose.components.BadgeText
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftCoinIcon
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.headline1_leah
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import kotlinx.coroutines.delay
import java.math.BigDecimal

/** Space above the token amount and under the fiat amount; taps on it reach the field beside it. */
private val AmountTopPadding = 16.dp
private val AmountBottomPadding = 24.dp
private val AmountEndPadding = 16.dp

@Composable
fun TokenAmountInput(
    token: Token?,
    amount: BigDecimal?,
    fiatAmount: BigDecimal?,
    fiatAmountInputEnabled: Boolean,
    currency: Currency,
    focusRequester: FocusRequester,
    onValueChange: (BigDecimal?) -> Unit,
    onFiatValueChange: (BigDecimal?) -> Unit,
    amountExceedsBalance: Boolean,
    onTokenClick: (() -> Unit)?,
    amountInputModifier: Modifier = Modifier,
    fiatAmountInputModifier: Modifier = Modifier,
    tokenSelectorModifier: Modifier = Modifier,
    // While the fiat amount cannot be entered, says so in its place instead of showing the
    // last known amount
    showFiatUnavailable: Boolean = false,
) {
    // The fiat field leaves the block when its rate is lost. If the user was typing in it,
    // typing goes on in the token amount, which keeps the last calculated value.
    val fiatInputEnabled by rememberUpdatedState(fiatAmountInputEnabled)
    val fiatFocused = remember { mutableStateOf(false) }
    LaunchedEffect(fiatAmountInputEnabled) {
        if (!fiatAmountInputEnabled && fiatFocused.value) {
            fiatFocused.value = false
            focusRequester.requestFocus()
        }
    }

    BoxBordered(bottom = true) {
        Row(
            modifier = Modifier.padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TokenSelector(
                token = token,
                onClick = onTokenClick,
                modifier = tokenSelectorModifier.padding(top = AmountTopPadding, bottom = AmountBottomPadding),
                // The end padding of this row is inside the amount fields
                rowEndPadding = AmountEndPadding,
            )
            HSpacer(8.dp)
            // The paddings of the block belong to the fields, so the upper half of it focuses
            // the token amount and the lower half the fiat amount.
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                AmountInput(
                    value = amount,
                    onValueChange = onValueChange,
                    focusRequester = focusRequester,
                    error = amountExceedsBalance,
                    modifier = amountInputModifier,
                    contentPadding = PaddingValues(top = AmountTopPadding, end = AmountEndPadding),
                )
                val fiatPadding = PaddingValues(end = AmountEndPadding, bottom = AmountBottomPadding)
                if (!fiatAmountInputEnabled && showFiatUnavailable) {
                    FiatUnavailable(currency, fiatAmountInputModifier, fiatPadding)
                } else if (fiatAmountInputEnabled || fiatAmount != null) {
                    FiatAmountInput(
                        value = fiatAmount,
                        currency = currency,
                        onValueChange = onFiatValueChange,
                        enabled = fiatAmountInputEnabled,
                        // Losing focus because the field is being removed is not recorded:
                        // the effect above needs to know the field had it.
                        modifier = fiatAmountInputModifier.onFocusChanged {
                            if (it.isFocused) {
                                fiatFocused.value = true
                            } else if (fiatInputEnabled) {
                                fiatFocused.value = false
                            }
                        },
                        contentPadding = fiatPadding,
                    )
                } else {
                    FiatLinePlaceholder(currency, Modifier.padding(fiatPadding))
                }
            }
        }
    }
}

/**
 * The line above the amount: the balance that can be spent and the shortcuts that fill a share
 * of it, or Clear once an amount is entered. A shortcut is shown disabled while there is nothing
 * to take a share of, and for the shares listed in [disabledPercents]. With a [label] the row
 * names what the amount is instead of showing a balance, for an amount no balance limits.
 */
@Composable
fun AvailableBalanceRow(
    balanceToken: Token?,
    availableBalance: BigDecimal?,
    // Shows the row with a dash while the balance is unknown, instead of hiding it
    showPlaceholder: Boolean = false,
    onPercentClick: ((Int) -> Unit)? = null,
    disabledPercents: Set<Int> = emptySet(),
    percentTestTag: ((Int) -> String)? = null,
    onClearClick: (() -> Unit)? = null,
    showClear: Boolean = false,
    clearTestTag: String? = null,
    label: String? = null,
) {
    val showBalance = balanceToken != null && (availableBalance != null || showPlaceholder)
    if (label != null || showBalance) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (label != null) {
                BalanceRowLabel(label)
            } else if (balanceToken != null) {
                BalanceRowBalance(balanceToken, availableBalance)
            }
            HSpacer(16.dp)

            if (showClear) {
                BalanceRowButton(
                    text = stringResource(R.string.Action_Clear),
                    enabled = true,
                    testTag = clearTestTag,
                    onClick = { onClearClick?.invoke() },
                )
            } else if (onPercentClick != null) {
                val hasBalance = availableBalance != null && availableBalance > BigDecimal.ZERO
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    for (percent in listOf(25, 50, 75, 100)) {
                        BalanceRowButton(
                            text = if (percent == 100) stringResource(R.string.Send_Max) else "$percent%",
                            enabled = hasBalance && percent !in disabledPercents,
                            testTag = percentTestTag?.invoke(percent),
                            onClick = { onPercentClick(percent) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RowScope.BalanceRowLabel(label: String) {
    Text(
        modifier = Modifier
            .weight(1f)
            .heightIn(min = 20.dp)
            .wrapContentHeight(),
        text = label,
        style = ComposeAppTheme.typography.subhead,
        color = ComposeAppTheme.colors.grey,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun RowScope.BalanceRowBalance(token: Token, balance: BigDecimal?) {
    Icon(
        modifier = Modifier.size(20.dp),
        painter = painterResource(R.drawable.wallet_24),
        contentDescription = null,
        tint = ComposeAppTheme.colors.grey,
    )
    HSpacer(6.dp)
    Text(
        modifier = Modifier.weight(1f),
        text = balance?.let {
            App.numberFormatter.formatCoinFull(it, token.coin.code, token.decimals)
        } ?: "---",
        style = ComposeAppTheme.typography.captionSB,
        color = ComposeAppTheme.colors.grey,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun BalanceRowButton(
    text: String,
    enabled: Boolean,
    testTag: String?,
    onClick: () -> Unit,
) {
    Text(
        modifier = Modifier
            .then(testTag?.let { Modifier.testTag(it) } ?: Modifier)
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        text = text,
        style = ComposeAppTheme.typography.captionSB,
        color = if (enabled) ComposeAppTheme.colors.orange else ComposeAppTheme.colors.andy,
        maxLines = 1,
    )
}

/**
 * The token half of [TokenAmountInput]: icon, code, and chain badge. With an [onClick] it
 * is a selector with a drop-down arrow. An unchosen token shows a prompt in the code's place
 * and an invisible badge, so the block already has its final height. It takes at most half of
 * its row, and a code too long for that is ellipsized. [rowEndPadding] is the part of the offered
 * width that the row pads at its end by other means than its own padding.
 */
@Composable
fun TokenSelector(
    token: Token?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    rowEndPadding: Dp = 0.dp,
) {
    val selectorModifier = modifier.widthAtMostHalf(rowEndPadding)
    Row(
        modifier = if (onClick != null) {
            selectorModifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
        } else {
            selectorModifier
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CellLeftCoinIcon(token = token)
        HSpacer(16.dp)
        Column(modifier = Modifier.weight(1f, fill = false)) {
            headline1_leah(
                text = token?.coin?.code ?: stringResource(R.string.CrossPay_ChooseCoin),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            VSpacer(5.dp)
            BadgeText(
                modifier = if (token == null) Modifier.alpha(0f) else Modifier,
                text = token?.badge ?: stringResource(R.string.CoinPlatforms_Native),
                background = ComposeAppTheme.colors.blade,
                textColor = ComposeAppTheme.colors.leah,
            )
        }
        if (onClick != null) {
            HSpacer(8.dp)
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(R.drawable.arrow_s_down_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.leah,
            )
        }
    }
}

private fun Modifier.widthAtMostHalf(rowEndPadding: Dp) = layout { measurable, constraints ->
    val halfConstraints = if (constraints.hasBoundedWidth) {
        val maxWidth = ((constraints.maxWidth - rowEndPadding.roundToPx()) / 2).coerceAtLeast(0)
        constraints.copy(minWidth = minOf(constraints.minWidth, maxWidth), maxWidth = maxWidth)
    } else {
        constraints
    }
    val placeable = measurable.measure(halfConstraints)
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

private const val RATE_UNAVAILABLE_HINT_MILLIS = 2_000L

/**
 * Stands in the fiat amount's place while the token has no fiat rate. A tap spells the reason
 * out in the same place for a moment. Both texts are laid out all the time, so nothing moves
 * when one gives way to the other.
 */
@Composable
fun FiatUnavailable(
    currency: Currency,
    modifier: Modifier = Modifier,
    // Inside the tap area
    contentPadding: PaddingValues = PaddingValues(),
) {
    var hintShown by remember { mutableStateOf(false) }
    LaunchedEffect(hintShown) {
        if (hintShown) {
            delay(RATE_UNAVAILABLE_HINT_MILLIS)
            hintShown = false
        }
    }
    val hintAlpha by animateFloatAsState(if (hintShown) 1f else 0f, label = "rateUnavailableHint")

    Box(
        modifier = modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { hintShown = true },
            )
            .padding(contentPadding),
        contentAlignment = Alignment.CenterEnd,
    ) {
        Text(
            modifier = Modifier.alpha(1f - hintAlpha),
            text = "${currency.symbol} ${stringResource(R.string.NotAvailable)}",
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.andy,
            maxLines = 1,
        )
        Text(
            modifier = Modifier.alpha(hintAlpha),
            text = stringResource(R.string.Swap_RateUnavailable),
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.jacob,
            maxLines = 1,
        )
    }
}

/** Invisible fiat line reserving the space the fiat text or input takes once a rate is known. */
@Composable
fun FiatLinePlaceholder(currency: Currency, modifier: Modifier = Modifier) {
    Text(
        modifier = modifier.alpha(0f),
        text = "${currency.symbol}0",
        style = ComposeAppTheme.typography.body,
        color = ComposeAppTheme.colors.andy,
    )
}
