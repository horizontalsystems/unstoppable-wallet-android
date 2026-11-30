package io.horizontalsystems.walletkit.uiv3.components.controls

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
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
) {
    BoxBordered(bottom = true) {
        Row(
            modifier = Modifier.padding(start = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TokenSelector(
                token = token,
                onClick = onTokenClick,
                modifier = tokenSelectorModifier.padding(top = AmountTopPadding, bottom = AmountBottomPadding),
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
                if (fiatAmountInputEnabled || fiatAmount != null) {
                    FiatAmountInput(
                        value = fiatAmount,
                        currency = currency,
                        onValueChange = onFiatValueChange,
                        enabled = fiatAmountInputEnabled,
                        modifier = fiatAmountInputModifier,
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
 * to take a share of, and for the shares listed in [disabledPercents].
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
) {
    if (balanceToken != null && (availableBalance != null || showPlaceholder)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp, start = 16.dp, end = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(R.drawable.wallet_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.grey,
            )
            HSpacer(6.dp)
            Text(
                modifier = Modifier.weight(1f),
                text = availableBalance?.let {
                    App.numberFormatter.formatCoinFull(it, balanceToken.coin.code, balanceToken.decimals)
                } ?: "---",
                style = ComposeAppTheme.typography.caption,
                color = ComposeAppTheme.colors.grey,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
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
 * and an invisible badge, so the block already has its final height.
 */
@Composable
fun TokenSelector(
    token: Token?,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = if (onClick != null) {
            modifier.clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
        } else {
            modifier
        },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CellLeftCoinIcon(token = token)
        HSpacer(16.dp)
        Column {
            headline1_leah(text = token?.coin?.code ?: stringResource(R.string.CrossPay_ChooseCoin))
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
