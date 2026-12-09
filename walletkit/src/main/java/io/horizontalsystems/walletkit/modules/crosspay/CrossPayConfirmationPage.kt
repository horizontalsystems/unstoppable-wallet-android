package io.horizontalsystems.walletkit.modules.crosspay

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSErrorMessage
import io.horizontalsystems.designkit.components.HSErrorMessageButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.WatchAccountException
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.CoinValue
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.confirm.ConfirmTransactionScreen
import io.horizontalsystems.walletkit.modules.confirm.ErrorSheet
import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailedException
import io.horizontalsystems.walletkit.modules.multiswap.messageRes
import io.horizontalsystems.walletkit.modules.evmfee.Cautions
import io.horizontalsystems.walletkit.modules.multiswap.FeeRow
import io.horizontalsystems.walletkit.modules.multiswap.QuoteInfoRow
import io.horizontalsystems.walletkit.modules.multiswap.SwapInfoSheet
import io.horizontalsystems.walletkit.modules.multiswap.formatDuration
import io.horizontalsystems.walletkit.modules.multiswap.ui.DataFieldFeeTemplate
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.send.ConfirmationTopSection
import io.horizontalsystems.walletkit.modules.send.v2.SendV2Page
import io.horizontalsystems.walletkit.serializers.BigDecimalSerializer
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.rememberAsyncAction
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.marketkit.models.Token
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import io.horizontalsystems.walletkit.modules.send.v2.SendViewModel
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.serializers.HSScreenKClassSerializer
import kotlin.reflect.KClass

@Serializable
data class CrossPayConfirmationPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        // The deposit spends the outputs chosen in the send screen's settings. After process
        // death that is a fresh instance carrying none, and the build degrades to the
        // wallet's own selection — safe.
        val sendViewModel = navigation.viewModelForScreen<SendViewModel>(
            SendV2Page::class,
            SendViewModel.Factory(input.wallet),
        )
        val viewModel = viewModel<CrossPayConfirmViewModel>(
            initializer = CrossPayConfirmViewModel.init(
                CrossPayRequest(
                    accountId = input.wallet.account.id,
                    tokenIn = input.wallet.token,
                    tokenOut = input.tokenOut,
                    recipient = input.recipient,
                    amountOut = input.amount,
                ),
                sendViewModel.uiState.chainSettings,
            )
        )

        CrossPayConfirmationScreen(navigation, viewModel, contentKey(), input.sendEntryPointDestId)
    }

    @Serializable
    data class Input(
        val wallet: Wallet,
        val tokenOut: Token,
        val recipient: String,
        @Serializable(with = BigDecimalSerializer::class) val amount: BigDecimal,
        /** The page the flow pops back to, and removes, after a successful send. */
        @Serializable(with = HSScreenKClassSerializer::class) val sendEntryPointDestId: KClass<out HSPage>,
    )
}

@Composable
private fun CrossPayConfirmationScreen(
    navigation: HSNavigation,
    viewModel: CrossPayConfirmViewModel,
    screenContentKey: String,
    sendEntryPointDestId: KClass<out HSPage>,
) {
    val uiState = viewModel.uiState
    val view = LocalView.current
    val context = androidx.compose.ui.platform.LocalContext.current

    val error = uiState.error
    if (error != null) {
        CrossPayConfirmationError(navigation, error)
        return
    }

    ConfirmTransactionScreen(
        title = stringResource(R.string.Send_Confirmation_Title),
        initialLoading = uiState.initialLoading,
        onClickBack = navigation::removeLastOrNull,
        onClickFeeSettings = if (uiState.hasSettings) {
            { navigation.slideFromRight(CrossPayTransactionSettingsPage(screenContentKey)) }
        } else {
            null
        },
        onClickNonceSettings = if (uiState.hasNonceSettings) {
            { navigation.slideFromRight(CrossPayTransactionNonceSettingsPage(screenContentKey)) }
        } else {
            null
        },
        buttonsSlot = {
            val sendAction = rememberAsyncAction()
            HSButton(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(if (sendAction.inProgress) R.string.Send_Sending else R.string.Send_Confirmation_Send_Button),
                enabled = uiState.canSend && !sendAction.inProgress && !uiState.loading,
                onClick = {
                    sendAction.run {
                        try {
                            viewModel.send()

                            HudHelper.showSuccessMessage(view, R.string.Hud_Text_Done)
                            delay(1200)
                            navigation.removeLastUntil(sendEntryPointDestId, true)
                        } catch (t: kotlinx.coroutines.CancellationException) {
                            // A back press during the success delay cancels this scope;
                            // showing the failure sheet then would invite a second send
                            // of a deposit that already broadcast.
                            throw t
                        } catch (t: SwapCommitFailedException) {
                            // No deposit was sent; a fresh preview is already loading, so the
                            // reason is a passing notice rather than an error sheet.
                            HudHelper.showErrorMessage(view, t.detail ?: context.getString(t.failure.messageRes))
                        } catch (t: Throwable) {
                            navigation.slideFromBottom(
                                ErrorSheet(ErrorSheet.Input(errorText(context, t)))
                            )
                        }
                    }
                },
            )
        }
    ) {
        // What the recipient receives — the value the user entered, and contractual — then
        // the real recipient. The deposit address is never shown: it would confuse and it
        // leaks the rail.
        ConfirmationTopSection(
            token = uiState.tokenOut,
            amount = uiState.amountOut,
            coinMaxAllowedDecimals = uiState.tokenOut.decimals.coerceAtMost(8),
            rate = viewModel.rateOut,
            address = Address(uiState.recipient),
            contact = viewModel.contact,
        )
        VSpacer(height = 16.dp)
        Column(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ComposeAppTheme.colors.lawrence)
                .padding(vertical = 8.dp)
        ) {
            uiState.transactionFields.forEach {
                it.GetContent(navigation)
            }
            uiState.depositAmount?.let { depositAmount ->
                FeeRow(
                    title = stringResource(R.string.CrossPay_YouWillPay),
                    valueFiat = viewModel.rateIn?.let {
                        "~" + CurrencyValue(it.currency, it.value * depositAmount).getFormattedFull()
                    },
                    valueToken = "~" + CoinValue(uiState.tokenIn, depositAmount).getFormattedFull(),
                    onInfoClick = {
                        navigation.slideFromBottom(
                            SwapInfoSheet(
                                SwapInfoSheet.Input(
                                    context.getString(R.string.CrossPay_YouWillPay),
                                    context.getString(R.string.CrossPay_YouWillPay_Info),
                                )
                            )
                        )
                    },
                )
            }
            uiState.estimatedTime?.let { estimatedTime ->
                QuoteInfoRow(
                    title = stringResource(R.string.PrivateSend_EstimatedTime),
                    value = formatDuration(estimatedTime).hs(ComposeAppTheme.colors.leah),
                    onInfoClick = {
                        navigation.slideFromBottom(
                            SwapInfoSheet(
                                SwapInfoSheet.Input(
                                    context.getString(R.string.PrivateSend_EstimatedTime),
                                    context.getString(R.string.Swap_EstimatedTimeDescription),
                                    R.drawable.clock_24,
                                )
                            )
                        )
                    },
                )
            }
            uiState.reservedAmount?.let { reserved ->
                FeeRow(
                    title = stringResource(R.string.PrivateSend_ReservedAmount),
                    valueFiat = viewModel.rateIn?.let {
                        "~" + CurrencyValue(it.currency, it.value * reserved).getFormattedFull()
                    },
                    valueToken = "~" + CoinValue(uiState.tokenIn, reserved).getFormattedFull(),
                    onInfoClick = {
                        navigation.slideFromBottom(
                            SwapInfoSheet(
                                SwapInfoSheet.Input(
                                    context.getString(R.string.PrivateSend_ReservedAmount),
                                    context.getString(R.string.PrivateSend_ReservedAmount_Info),
                                )
                            )
                        )
                    },
                )
            }
            DataFieldFeeTemplate(
                navigation = navigation,
                primary = uiState.networkFee?.primary?.getFormattedPlain() ?: "---",
                secondary = uiState.networkFee?.secondary?.getFormattedPlain(),
                title = stringResource(R.string.FeeSettings_NetworkFee),
                infoText = stringResource(R.string.FeeSettings_NetworkFee_Info),
            )
        }

        if (uiState.bufferUnknown) {
            VSpacer(16.dp)
            AlertCard(
                modifier = Modifier.padding(horizontal = 16.dp),
                format = AlertFormat.Structured,
                type = AlertType.Caution,
                titleCustom = stringResource(R.string.CrossPay_Caution_Title),
                // The amount shown falls back to the deposit ceiling, so it is an upper bound.
                text = stringResource(R.string.PrivateSend_Caution_BufferUnknown),
            )
        }

        if (uiState.cautions.isNotEmpty()) {
            Cautions(cautions = uiState.cautions)
        }
    }
}

@Composable
private fun CrossPayConfirmationError(navigation: HSNavigation, error: Throwable) {
    val context = androidx.compose.ui.platform.LocalContext.current
    // Copy shares the SAME sanitized text the screen renders: the raw message can carry
    // host/route detail, and the clipboard is readable beyond this app.
    val message = errorText(context, error)

    HSScaffold(
        title = stringResource(R.string.Send_Tab_CrossPay),
        onBack = navigation::removeLastOrNull,
        bottomBar = {
            ButtonsGroupWithShade {
                HSButton(
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(R.string.Button_Back),
                    onClick = navigation::removeLastOrNull,
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            HSErrorMessage(
                modifier = Modifier.padding(horizontal = 64.dp),
                icon = painterResource(R.drawable.warning_filled_24),
                subtitle = message,
            ) {
                HSErrorMessageButton(
                    title = stringResource(R.string.Button_CopyError),
                    onClick = {
                        TextHelper.copyText(message)
                    },
                )
            }
        }
    }
}

// Only authored reasons are rendered; anything unrecognised gets the generic copy — never
// raw server or transport text.
private fun errorText(context: android.content.Context, error: Throwable): String = when (error) {
    is CrossPayError.BelowMinimum -> context.getString(
        R.string.CrossPay_BelowMinimum,
        error.minimum.toPlainString(),
    )

    is CrossPayError.AboveMaximum -> context.getString(
        R.string.CrossPay_AboveMaximum,
        error.maximum.toPlainString(),
    )

    is CrossPayError.NoRoute -> context.getString(R.string.CrossPay_NoRoute)
    is CrossPayError.ProviderSuspended -> context.getString(R.string.CrossPay_ProviderSuspended)
    is CrossPayError.NetworkError -> context.getString(R.string.CrossPay_NetworkError)
    is CrossPayError.TokenUnsupported -> context.getString(R.string.CrossPay_TokenNotSupported)
    is WatchAccountException -> context.getString(R.string.Hud_Text_ChangeWallet)
    else -> context.getString(R.string.CrossPay_CommitFailed)
}

@Serializable
data class CrossPayTransactionSettingsPage(val parentScreenContentKey: String) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.viewModelForScreen<CrossPayConfirmViewModel>(parentScreenContentKey)
        viewModel.sendTransactionService.GetSettingsContent(navigation)
    }
}

@Serializable
data class CrossPayTransactionNonceSettingsPage(val parentScreenContentKey: String) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.viewModelForScreen<CrossPayConfirmViewModel>(parentScreenContentKey)
        viewModel.sendTransactionService.GetNonceSettingsContent(navigation)
    }
}
