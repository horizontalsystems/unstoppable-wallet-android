package io.horizontalsystems.walletkit.modules.crosspay

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.foundation.clickable
import androidx.compose.ui.res.painterResource
import androidx.compose.material.Icon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.platform.testTag
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.modules.send.v2.SendRecipient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.CoinValue
import io.horizontalsystems.walletkit.modules.multiswap.SwapSelectCoinPage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.send.AddressRiskySheet
import io.horizontalsystems.walletkit.modules.send.v2.AddressRow
import io.horizontalsystems.walletkit.modules.send.v2.InfoCard
import io.horizontalsystems.walletkit.modules.send.v2.SectionArrow
import io.horizontalsystems.walletkit.modules.send.v2.SendAddressPage
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.uiv3.components.HiddenWithKeyboard
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.controls.AvailableBalanceRow
import io.horizontalsystems.walletkit.uiv3.components.controls.TokenAmountInput

/**
 * Body of the CrossPay tab on the swap screen: the token the recipient gets and its exact
 * amount, their address, and a live "You will pay" quote in the token the user picks to pay
 * with. [tokenOut] and [tokenIn] are the tokens the screen was opened for, if any.
 */
@Composable
fun CrossPayTabBody(
    navigation: HSNavigation,
    tokenIn: Token?,
    tokenOut: Token?,
    closeAfterPayment: Boolean,
    viewModel: CrossPayTabViewModel = viewModel(factory = CrossPayTabViewModel.Factory(tokenOut, tokenIn)),
) {
    val uiState = viewModel.uiState
    val focusManager = LocalFocusManager.current
    val focusRequester = remember { FocusRequester() }

    val openConfirmation = navigation.slideFromRightForResult<CrossPayConfirmationPage.Result>(
        {
            // The button that leads here is enabled only once all four are set.
            CrossPayConfirmationPage(
                CrossPayConfirmationPage.Input(
                    wallet = checkNotNull(uiState.payWallet),
                    tokenOut = checkNotNull(uiState.tokenOut),
                    recipient = checkNotNull(uiState.address).hex,
                    amount = checkNotNull(uiState.amountOut),
                )
            )
        }
    ) {
        if (it.success) {
            viewModel.onPaymentSent()
            if (closeAfterPayment) {
                navigation.removeLastOrNull()
            }
        }
    }
    val proceed = {
        if (uiState.step is CrossPayStep.Proceed) {
            openConfirmation()
        }
    }
    val confirmRiskyAddress = navigation.slideFromBottomForResult<AddressRiskySheet.Result>(
        {
            AddressRiskySheet(
                AddressRiskySheet.Input(
                    alertText = Translator.getString(R.string.Send_RiskyAddress_AlertText)
                )
            )
        }
    ) {
        // The sheet is closed first, so the confirmation returns straight to this form.
        navigation.removeLastOrNull()
        proceed()
    }

    // The picker of the swap screen's "You Get" side: the recipient's token needs no wallet
    // of the user's. The token that pays is left out, since paying with the token sent is a
    // plain send.
    val chooseCoinTitle = stringResource(R.string.Transactions_Filter_ChooseCoin)
    val openTokenOutSelect = navigation.slideFromBottomForResult<Token>(
        {
            SwapSelectCoinPage(
                SwapSelectCoinPage.Input(
                    uiState.tokenIn,
                    chooseCoinTitle,
                    allowExternalReceive = true,
                    excludeToken = true,
                    closeIcon = true,
                )
            )
        }
    ) {
        viewModel.onSelectTokenOut(it)
    }

    // The picker the swap screen opens for its "You Pay" side, minus the token being sent
    // and the Popular Tokens, which suggest what to swap that token for. A
    // pick the provider cannot route, or one the user holds none of, surfaces on the quote
    // row instead of being filtered out up front.
    val selectTokenTitle = stringResource(R.string.CrossPay_PayWith)
    val openCoinSelect = navigation.slideFromBottomForResult<Token>(
        {
            SwapSelectCoinPage(
                SwapSelectCoinPage.Input(
                    uiState.tokenOut,
                    selectTokenTitle,
                    excludeToken = true,
                    showPopular = false,
                    closeIcon = true,
                )
            )
        }
    ) {
        viewModel.onSelectTokenIn(it)
    }

    val openAddress = navigation.slideFromBottomForResult<SendAddressPage.Result>(
        { SendAddressPage(checkNotNull(uiState.tokenOut), uiState.address?.hex) }
    ) {
        viewModel.onSelectRecipient(SendRecipient(it.address, it.risky, it.owner))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            // No balance and no percent shortcuts: the amount is what the recipient gets,
            // which no balance of the user's limits.
            AvailableBalanceRow(
                balanceToken = null,
                availableBalance = null,
                label = stringResource(R.string.CrossPay_BuyToSend),
                onClearClick = {
                    viewModel.onEnterAmount(null)
                },
                showClear = uiState.amountOut != null,
                clearTestTag = TestTags.CROSSPAY_CLEAR,
            )

            Box {
                Column {
                    TokenAmountInput(
                        token = uiState.tokenOut,
                        amount = uiState.amountOut,
                        fiatAmount = uiState.fiatAmountOut,
                        fiatAmountInputEnabled = uiState.fiatAmountInputEnabled,
                        currency = uiState.currency,
                        focusRequester = focusRequester,
                        onValueChange = viewModel::onEnterAmount,
                        onFiatValueChange = viewModel::onEnterFiatAmount,
                        amountExceedsBalance = false,
                        onTokenClick = {
                            focusManager.clearFocus()
                            openTokenOutSelect()
                        },
                        amountInputModifier = Modifier.testTag(TestTags.CROSSPAY_AMOUNT_INPUT),
                        tokenSelectorModifier = Modifier.testTag(TestTags.CROSSPAY_TOKEN),
                    )
                    AddressRow(
                        address = uiState.address,
                        onClick = {
                            // An address is entered for a token's blockchain.
                            if (uiState.tokenOut != null) {
                                focusManager.clearFocus()
                                openAddress()
                            }
                        },
                        owner = uiState.addressOwner,
                        risky = uiState.riskyAddress,
                        testTag = TestTags.CROSSPAY_RECIPIENT,
                    )
                }
                SectionArrow()
            }

            YouWillPayRow(
                uiState = uiState,
                onClick = {
                    focusManager.clearFocus()
                    openCoinSelect()
                },
            )
        }
        HiddenWithKeyboard {
            InfoCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                title = stringResource(R.string.CrossPay_Info_Title),
                text = stringResource(R.string.CrossPay_Info_Description)
            )
        }

        CrossPayActionButton(
            navigation = navigation,
            uiState = uiState,
            onActionComplete = viewModel::onActionCompleted,
            onProceed = {
                if (uiState.riskyAddress) {
                    confirmRiskyAddress()
                } else {
                    proceed()
                }
            },
        )
    }
}

@Composable
private fun CrossPayActionButton(
    navigation: HSNavigation,
    uiState: CrossPayTabUiState,
    onActionComplete: () -> Unit,
    onProceed: () -> Unit,
) {

    val buttonTitle = when (val step = uiState.step) {
        CrossPayStep.EnterAmount -> stringResource(R.string.Send_EnterAmount)
        CrossPayStep.SelectTokenOut,
        CrossPayStep.SelectToken -> stringResource(R.string.CrossPay_Button_SelectToken)
        CrossPayStep.EnterAddress -> stringResource(R.string.Send_EnterAddress)
        CrossPayStep.InsufficientBalance -> stringResource(R.string.CrossPay_InsufficientBalance)
        is CrossPayStep.QuoteError -> quoteErrorText(step.error, uiState.tokenOut)
        is CrossPayStep.ActionRequired -> if (step.action.inProgress) {
            step.action.getTitleInProgress()
        } else {
            step.action.getTitle()
        }

        CrossPayStep.Quoting -> stringResource(R.string.Swap_Quoting)
        CrossPayStep.Proceed -> stringResource(R.string.Button_Next)
    }
    ButtonsGroupVertical {
        val step = uiState.step
        if (step is CrossPayStep.ActionRequired) {
            val action = step.action
            val executor = action.executor(navigation, onActionComplete)

            HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.CROSSPAY_ACTION),
                variant = ButtonVariant.Secondary,
                title = buttonTitle,
                loadingIndicator = action.inProgress,
                enabled = !action.inProgress,
            ) {
                executor()
            }
        } else {
            HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.CROSSPAY_NEXT),
                title = buttonTitle,
                loadingIndicator = step is CrossPayStep.Quoting,
                enabled = step is CrossPayStep.Proceed,
            ) {
                onProceed()
            }
        }
    }
}

/**
 * What the payment costs in the token the user pays with, and the way to pick that token: the
 * prompt to pick one, then the quote for it, in red when the token's balance does not cover
 * it, or the reason there is no quote.
 */
@Composable
private fun YouWillPayRow(uiState: CrossPayTabUiState, onClick: () -> Unit) {
    val tokenIn = uiState.tokenIn
    val quote = uiState.quote
    val (text, color) = when {
        tokenIn == null -> stringResource(R.string.CrossPay_SelectToken) to ComposeAppTheme.colors.orange
        quote is CrossPayQuoteState.Loading -> stringResource(R.string.CrossPay_Quoting) to ComposeAppTheme.colors.andy
        quote is CrossPayQuoteState.Error -> quoteErrorText(quote, uiState.tokenOut) to ComposeAppTheme.colors.lucian
        quote is CrossPayQuoteState.Success -> CoinValue(tokenIn, quote.sellAmount).getFormattedFull() to
            if (uiState.step is CrossPayStep.InsufficientBalance) ComposeAppTheme.colors.lucian else ComposeAppTheme.colors.leah

        else -> tokenIn.coin.code to ComposeAppTheme.colors.leah
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TestTags.CROSSPAY_PAY_WITH)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = stringResource(R.string.CrossPay_YouWillPay),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
        HSpacer(16.dp)
        Text(
            modifier = Modifier
                .weight(1f)
                .testTag(TestTags.CROSSPAY_PAY_AMOUNT),
            text = text,
            style = ComposeAppTheme.typography.subheadSB,
            color = color,
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        HSpacer(8.dp)
        Icon(
            modifier = Modifier.size(20.dp),
            painter = painterResource(R.drawable.arrow_s_down_24),
            contentDescription = null,
            tint = ComposeAppTheme.colors.leah,
        )
    }
}

@Composable
private fun quoteErrorText(error: CrossPayQuoteState.Error, tokenOut: Token?): String {
    val limit = tokenOut?.let { token -> error.amount?.let { CoinValue(token, it).getFormattedFull() } }

    return when (error.kind) {
        CrossPayQuoteState.ErrorKind.NotSupported -> stringResource(R.string.CrossPay_TokenNotSupported)
        CrossPayQuoteState.ErrorKind.NoRoute -> stringResource(R.string.CrossPay_NoRoute)
        CrossPayQuoteState.ErrorKind.BelowMinimum -> stringResource(R.string.CrossPay_BelowMinimum, limit ?: "")
        CrossPayQuoteState.ErrorKind.AboveMaximum -> stringResource(R.string.CrossPay_AboveMaximum, limit ?: "")
        CrossPayQuoteState.ErrorKind.Network -> stringResource(R.string.CrossPay_NetworkError)
    }
}
