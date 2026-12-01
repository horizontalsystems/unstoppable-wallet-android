package io.horizontalsystems.walletkit.modules.multiswap

import android.annotation.SuppressLint
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.theme.ColoredTextStyle
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.uiv3.components.tabs.TabFolderItem
import io.horizontalsystems.walletkit.uiv3.components.tabs.TabsFolder
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import io.horizontalsystems.walletkit.modules.multiswap.ui.riskLevelColor
import io.horizontalsystems.walletkit.modules.multiswap.providers.RiskLevel
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.material.Text
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.BuildConfig
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.modules.enablecoin.restoresettings.AccountPickerResult
import io.horizontalsystems.walletkit.modules.enablecoin.restoresettings.RestoreSettingsViewModel
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.nav3.observeResult
import io.horizontalsystems.walletkit.modules.restoreconfig.BirthdayHeightConfigPage
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.controls.TokenAmountInput
import io.horizontalsystems.walletkit.uiv3.components.controls.TokenSelector
import io.horizontalsystems.walletkit.modules.send.v2.InfoCard
import io.horizontalsystems.walletkit.modules.multiswap.ui.SwapSuggestedPathCard
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.HiddenWithKeyboard
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellSecondary
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.controls.AvailableBalanceRow
import io.horizontalsystems.walletkit.uiv3.components.controls.FiatUnavailable
import kotlinx.coroutines.flow.first
import io.horizontalsystems.walletkit.helpers.HudHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import java.math.BigDecimal
import java.net.UnknownHostException
import kotlin.time.Duration.Companion.milliseconds

@Serializable
data class SwapPage(val input: Input? = null) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SwapScreen(
            navigation = navigation,
            parentScreenContentKey = contentKey(),
            tokenIn = input?.tokenIn,
            tokenOut = input?.tokenOut,
            onClickClose = navigation::removeLastOrNull
        )
    }

    @Serializable
    data class Input(val tokenIn: Token? = null, val tokenOut: Token? = null)
}

/** What a tab of the swap screen offers: one output, or a Private split between several addresses. */
enum class SwapTab {
    Standard,
    Split,
}

@Composable
fun SwapScreen(
    navigation: HSNavigation,
    parentScreenContentKey: String,
    tokenIn: Token? = null,
    tokenOut: Token? = null,
    onClickClose: (() -> Unit)? = null,
    bottomPadding: Dp = 0.dp,
    closeAfterSwap: Boolean = true,
    autofocus: Boolean = true
) {
    var selectedTab by rememberSaveable { mutableStateOf(SwapTab.Standard) }

    val focusManager = LocalFocusManager.current

    HSScaffold(
        title = stringResource(R.string.Swap),
        onBack = onClickClose,
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            TabsFolder(
                tabs = listOf(
                    TabFolderItem(
                        title = stringResource(R.string.Swap_Tab_Standard),
                        testTag = TestTags.SWAP_TAB_STANDARD,
                    ),
                    TabFolderItem(
                        title = stringResource(R.string.Swap_Tab_Split),
                        icon = R.drawable.doublesend_24,
                        testTag = TestTags.SWAP_TAB_SPLIT,
                    ),
                ),
                selectedIndex = selectedTab.ordinal,
                onSelect = {
                    // The amount field keeps its focus across tabs, so the keyboard would
                    // otherwise stay up over the other tab's content.
                    focusManager.clearFocus()
                    selectedTab = SwapTab.entries[it]
                },
            )
            // Each tab keeps its own view model in the screen's store, so switching back finds
            // its tokens, amount and quote. Only the shown tab is composed, so only it requotes.
            when (selectedTab) {
                SwapTab.Standard -> SwapTabScreen(
                    navigation = navigation,
                    parentScreenContentKey = parentScreenContentKey,
                    tokenIn = tokenIn,
                    tokenOut = tokenOut,
                    split = false,
                    bottomPadding = bottomPadding,
                    closeAfterSwap = closeAfterSwap,
                    autofocus = autofocus,
                )

                SwapTab.Split -> SwapTabScreen(
                    navigation = navigation,
                    parentScreenContentKey = parentScreenContentKey,
                    tokenIn = tokenIn,
                    tokenOut = tokenOut,
                    split = true,
                    bottomPadding = bottomPadding,
                    closeAfterSwap = closeAfterSwap,
                    autofocus = false,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("LocalContextGetResourceValueCall")
@Composable
private fun SwapTabScreen(
    navigation: HSNavigation,
    parentScreenContentKey: String,
    tokenIn: Token?,
    tokenOut: Token?,
    split: Boolean,
    bottomPadding: Dp,
    closeAfterSwap: Boolean,
    autofocus: Boolean,
) {
    val swapViewModelKey = if (split) SwapViewModel.PRIVATE_VIEW_MODEL_KEY else null
    val viewModel = viewModel<SwapViewModel>(
        key = swapViewModelKey,
        factory = SwapViewModel.Factory(tokenIn, tokenOut, split = split)
    )
    // Shares the swap view model's service, which saves the wallet once the settings are approved.
    // Keyed like the swap view model: both tabs share one store, and an unkeyed instance would
    // stay bound to the first tab's service.
    val restoreSettingsViewModel = viewModel<RestoreSettingsViewModel>(
        key = swapViewModelKey?.let { "restore_$it" }
    ) {
        RestoreSettingsViewModel(viewModel.restoreSettingsService, emptyList())
    }

    val birthdayHeightKey = observeResult<BirthdayHeightConfigPage.Result> {
        if (it.config != null) {
            restoreSettingsViewModel.onEnter(it.config)
        } else {
            restoreSettingsViewModel.onCancelEnterBirthdayHeight()
        }
    }

    restoreSettingsViewModel.openBirthdayHeightConfig?.let { token ->
        restoreSettingsViewModel.birthdayHeightConfigOpened()
        navigation.slideFromRightForResult(BirthdayHeightConfigPage(token.blockchainType), birthdayHeightKey)
    }

    val accountPickerKey = observeResult<AccountPickerResult> {
        restoreSettingsViewModel.onAccountPickerResult(it)
    }

    val view = LocalView.current
    LaunchedEffect(Unit) {
        viewModel.enableTokenInErrorFlow.collect { e ->
            HudHelper.showErrorMessage(view, e.message ?: e.javaClass.simpleName)
        }
    }

    restoreSettingsViewModel.openAccountPicker?.let { page ->
        restoreSettingsViewModel.accountPickerOpened()
        navigation.slideFromRightForResult(page, accountPickerKey)
    }

    LifecycleResumeEffect(Unit) {
        viewModel.refreshDefaultTokens()
        onPauseOrDispose { }
    }

    val uiState = viewModel.uiState
    val context = LocalContext.current
    var showAmlRiskSheet by remember { mutableStateOf(false) }
    val amlRiskSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAmlUnknownSheet by remember { mutableStateOf(false) }
    val amlUnknownSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showAmlErrorSheet by remember { mutableStateOf(false) }
    val amlErrorSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val forResult = navigation.slideFromRightForResult<SwapConfirmPage.Result>({ SwapConfirmPage(parentScreenContentKey) }) {
        if (it.success) {
            viewModel.onSwapCompleted()
            if (closeAfterSwap) {
                navigation.removeLastOrNull()
            } else {
                viewModel.onEnterAmount(null)
            }
        }
    }

    val navigateToSwapConfirm = {
        val tokenOut = viewModel.uiState.tokenOut
        val quote = viewModel.uiState.quote
        if (split) {
            // A split's recipients and shares are always chosen on their own page, which opens
            // the confirmation itself.
            navigation.slideFromRight(
                SplitSwapRecipientsPage(SplitSwapRecipientsPage.Input(parentScreenContentKey, closeAfterSwap))
            )
        } else if (viewModel.uiState.externalRecipientRequired && tokenOut != null) {
            // tokenOut the account can't hold: the recipient page collects the external
            // delivery address and opens the confirmation itself. Whether a ZEC recipient may
            // be shielded is the selected route's own rule.
            navigation.slideFromRight(
                SwapRecipientPage(
                    SwapRecipientPage.Input(
                        token = tokenOut,
                        parentScreenContentKey = parentScreenContentKey,
                        closeAfterSwap = closeAfterSwap,
                        initialAddress = viewModel.externalRecipient?.hex,
                        zcashTransparentOnly = quote
                            ?.let { it.provider.zcashTransparentRecipientOnly(it.swapQuote) }
                            ?: (tokenOut.blockchainType == BlockchainType.Zcash),
                    )
                )
            )
        } else {
            forResult()
        }
        stat(page = StatPage.Swap, event = StatEvent.Open(StatPage.SwapConfirmation))
    }

    // startProceed() is asynchronous on both of its paths — the no-precheck path only emits on the
    // view model scope and sets no state at all — so the Proceed button stays live after the first
    // tap. A second tap emits a second Proceed and pushes a second confirmation page. Latch in the
    // same frame as the tap and hand the button back on whatever outcome comes back.
    var proceeding by remember { mutableStateOf(false) }

    val startProceed = {
        if (!proceeding) {
            // Latch on whether the flow actually started: startProceed() bails out when there is
            // no quote yet, and that path emits no event, so latching unconditionally would leave
            // the button disabled with nothing to release it.
            proceeding = viewModel.startProceed()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.amlCheckEventFlow.collect { event ->
            proceeding = false

            // A throw here would end the collect and take the whole flow down with it: no later
            // AML result would be handled, and since the latch is only released here, the next tap
            // would disable Proceed for good. Keep the collector alive instead.
            try {
                when (event) {
                    AmlCheckEvent.Proceed -> {
                        navigateToSwapConfirm()
                    }
                    AmlCheckEvent.RiskDetected -> {
                        showAmlRiskSheet = true
                    }
                    is AmlCheckEvent.Error -> {
                        showAmlErrorSheet = true
                    }
                    AmlCheckEvent.RiskUnknown -> {
                        showAmlUnknownSheet = true
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e("SwapPage", "Handling AML check event failed", e)
            }
        }
    }

    if (showAmlRiskSheet) {
        SwapAmlRiskBottomSheet(
            sheetState = amlRiskSheetState,
            onDismiss = { showAmlRiskSheet = false },
            onChooseAnotherProvider = {
                showAmlRiskSheet = false
                navigation.slideFromBottom(SwapSelectProviderPage(parentScreenContentKey, swapViewModelKey))
            },
        )
    }

    if (showAmlUnknownSheet) {
        SwapAmlUnknownBottomSheet(
            sheetState = amlUnknownSheetState,
            onDismiss = { showAmlUnknownSheet = false },
            onContinue = {
                showAmlUnknownSheet = false
                navigateToSwapConfirm()
            },
        )
    }

    if (showAmlErrorSheet) {
        SwapAmlErrorBottomSheet(
            sheetState = amlErrorSheetState,
            onDismiss = { showAmlErrorSheet = false },
            onRetry = {
                showAmlErrorSheet = false
                startProceed()
            },
        )
    }

//    LaunchedEffect(Unit) {
//        if (tokenIn == null) {
//            delay(300)
//            onClickCoinFrom.invoke()
//        }
//    }

    SwapScreenInner(
        uiState = uiState,
        onClickCoinFrom = navigation.slideFromBottomForResult<Token>(
            {
                SwapSelectCoinPage(
                    SwapSelectCoinPage.Input(
                        uiState.tokenOut,
                        context.getString(R.string.Swap_YouPay)
                    )
                )
            }
        ) {
            viewModel.onSelectTokenIn(it)
        },
        onClickCoinTo = navigation.slideFromBottomForResult<Token>(
            {
                SwapSelectCoinPage(
                    SwapSelectCoinPage.Input(
                        uiState.tokenIn,
                        context.getString(R.string.Swap_YouGet),
                        allowExternalReceive = true,
                    )
                )
            },
        ) {
            viewModel.onSelectTokenOut(it)
        },
        onSwapFirstHop = viewModel::onSelectTokenOut,
        onSwitchPairs = viewModel::onSwitchPairs,
        onEnterAmount = viewModel::onEnterAmount,
        onEnterAmountPercentage = viewModel::onEnterAmountPercentage,
        onEnterFiatAmount = viewModel::onEnterFiatAmount,
        onClickProvider = {
            navigation.slideFromBottom(SwapSelectProviderPage(parentScreenContentKey, swapViewModelKey))

            stat(page = StatPage.Swap, event = StatEvent.Open(StatPage.SwapProvider))
        },
        onClickNext = startProceed,
        proceedEnabled = !proceeding,
        onActionStarted = {
            viewModel.onActionStarted(uiState.quote)
        },
        onActionCompleted = {
            viewModel.onActionCompleted()
        },
        onEnableTokenIn = viewModel::enableTokenIn,
        navigation = navigation,
        onResume = viewModel::onResume,
        onPause = viewModel::onPause,
        bottomPadding = bottomPadding,
        autofocus = autofocus
    )
}

@Composable
private fun SwapScreenInner(
    uiState: SwapUiState,
    onClickCoinFrom: () -> Unit,
    onClickCoinTo: () -> Unit,
    onSwapFirstHop: (Token) -> Unit,
    onSwitchPairs: () -> Unit,
    onEnterAmount: (BigDecimal?) -> Unit,
    onEnterFiatAmount: (BigDecimal?) -> Unit,
    onEnterAmountPercentage: (Int) -> Unit,
    onClickProvider: () -> Unit,
    onClickNext: () -> Unit,
    proceedEnabled: Boolean,
    onActionStarted: () -> Unit,
    onActionCompleted: () -> Unit,
    onEnableTokenIn: suspend () -> Unit,
    navigation: HSNavigation,
    onResume: () -> Unit,
    onPause: () -> Unit,
    bottomPadding: Dp = 0.dp,
    autofocus: Boolean,
) {
    LifecycleResumeEffect(Unit) {
        onResume.invoke()
        onPauseOrDispose {
            onPause.invoke()
        }
    }

    val quote = uiState.quote

    val focusManager = LocalFocusManager.current
    val coroutineScope = rememberCoroutineScope()
    val density = LocalDensity.current
    val imeInsets = WindowInsets.ime

    val navigateAfterKeyboardClosed: (() -> Unit) -> Unit = { action ->
        focusManager.clearFocus()
        coroutineScope.launch {
            withTimeoutOrNull(500.milliseconds) {
                snapshotFlow { imeInsets.getBottom(density) }.first { it == 0 }
            }
            action()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val amountInputFocusRequester = remember { FocusRequester() }

        // Show the keyboard only when the user navigates to this screen — not when it is
        // restored on cold start / after process death (rememberSaveable comes back as `true`
        // then) and not while the pin-unlock screen covers it (would pop the keyboard behind
        // the lock screen).
        var keyboardRequested by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (autofocus && !keyboardRequested && !App.pinComponent.isLocked) {
                keyboardRequested = true
                amountInputFocusRequester.requestFocus()
            }
        }

        Box(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeAppTheme.colors.lawrence)
            ) {
                SwapInput(
                    amountIn = uiState.amountIn,
                    fiatAmountIn = uiState.fiatAmountIn,
                    fiatAmountInputEnabled = uiState.fiatAmountInputEnabled,
                    onSwitchPairs = onSwitchPairs,
                    switchPairsEnabled = !uiState.externalRecipientRequired,
                    amountOut = quote?.amountOut,
                    fiatAmountOut = uiState.fiatAmountOut,
                    hasRateOut = uiState.hasRateOut,
                    fiatPriceImpact = uiState.fiatPriceImpact,
                    fiatPriceImpactLevel = uiState.fiatPriceImpactLevel,
                    onValueChange = onEnterAmount,
                    onFiatValueChange = onEnterFiatAmount,
                    onClickCoinFrom = {
                        navigateAfterKeyboardClosed(onClickCoinFrom)
                    },
                    onClickCoinTo = {
                        navigateAfterKeyboardClosed(onClickCoinTo)
                    },
                    tokenIn = uiState.tokenIn,
                    tokenOut = uiState.tokenOut,
                    currency = uiState.currency,
                    focusRequester = amountInputFocusRequester,
                    availableBalance = uiState.availableBalance,
                    showBalancePlaceholder = uiState.tokenInWalletState != TokenInWalletState.Ready,
                    disabledPercents = uiState.disabledPercents,
                    onPercentClick = {
                        focusManager.clearFocus()
                        onEnterAmountPercentage(it)
                    },
                    onClearClick = {
                        onEnterAmount(null)
                    }
                )
                // The action button lies over the end of the scrolled content and its container
                // has no background, so the content shows through around the button.
                var actionButtonHeight by remember { mutableIntStateOf(0) }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        // The space kept for the bottom bar counts as covered keyboard height,
                        // so the two are not added up while the keyboard is open.
                        .padding(bottom = bottomPadding)
                        .consumeWindowInsets(PaddingValues(bottom = bottomPadding))
                        .imePadding()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    ) {
                        var showRegularPrice by remember(uiState.initialShowRegularPrice, uiState.tokenIn, uiState.tokenOut) {
                            mutableStateOf(uiState.initialShowRegularPrice)
                        }

                        if (quote != null) {
                            ProviderCellInfo(
                                quote = quote,
                                showRegularPrice = showRegularPrice,
                                onClickPrice = {
                                    showRegularPrice = !showRegularPrice
                                },
                                onClickProvider = {
                                    navigateAfterKeyboardClosed(onClickProvider)
                                },
                            )
                        }

                        if (quote == null && uiState.suggestedPath != null) {
                            VSpacer(height = 16.dp)
                            SwapSuggestedPathCard(
                                path = uiState.suggestedPath,
                                modifier = Modifier
                                    .padding(horizontal = 16.dp)
                                    .testTag(TestTags.SWAP_SUGGESTED_PATH),
                                onSwapFirstHop = onSwapFirstHop,
                            )
                        }

                        VSpacer(height = 32.dp)
                        // Lets the last of the content scroll clear of the button
                        VSpacer(height = with(density) { actionButtonHeight.toDp() })
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .onSizeChanged { actionButtonHeight = it.height }
                    ) {
                        HiddenWithKeyboard {
                            SwapNotices(split = uiState.split, currentStep = uiState.currentStep)
                        }
                        SwapActionButton(
                            currentStep = uiState.currentStep,
                            navigation = navigation,
                            onActionCompleted = onActionCompleted,
                            onActionStarted = onActionStarted,
                            onEnableTokenIn = {
                                focusManager.clearFocus()
                                onEnableTokenIn()
                            },
                            proceedEnabled = proceedEnabled,
                            onClickNext = onClickNext
                        )
                    }
                }
            }
        }
    }
}

/** The notices pinned above the action button: the Split Swap note and what an action is for. */
@Composable
private fun SwapNotices(split: Boolean, currentStep: SwapStep) {
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        if (split) {
            InfoCard(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.SplitSwap_Caution_Title),
                text = stringResource(R.string.SplitSwap_Caution_Text)
            )
        }
        if (currentStep is SwapStep.ActionRequired) {
            currentStep.action.getDescription()?.let { actionDescription ->
                if (split) VSpacer(height = 16.dp)
                AlertCard(
                    format = AlertFormat.Structured,
                    type = AlertType.Caution,
                    text = actionDescription
                )
            }
        }
    }
}

@Composable
private fun SwapActionButton(
    currentStep: SwapStep,
    navigation: HSNavigation,
    onActionCompleted: () -> Unit,
    onActionStarted: () -> Unit,
    onEnableTokenIn: suspend () -> Unit,
    proceedEnabled: Boolean,
    onClickNext: () -> Unit
) {
    ButtonsGroupVertical {
        when (currentStep) {
            is SwapStep.InputRequired -> {
                val title = when (currentStep.inputType) {
                    InputType.TokenIn -> stringResource(R.string.Swap_SelectTokenIn)
                    InputType.TokenOut -> stringResource(R.string.Swap_SelectTokenOut)
                    InputType.Amount -> stringResource(R.string.Swap_EnterAmount)
                }

                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    title = title,
                    enabled = false
                )
            }

            SwapStep.Quoting -> {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    title = stringResource(R.string.Swap_Quoting),
                    loadingIndicator = true,
                    enabled = false
                )
            }

            is SwapStep.EnableTokenIn -> {
                // Local state: the step only changes once the wallet is saved in the background
                var enabling by remember(currentStep.token) { mutableStateOf(false) }
                val coroutineScope = rememberCoroutineScope()
                val view = LocalView.current

                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    variant = ButtonVariant.Secondary,
                    title = stringResource(R.string.Swap_EnableToken, currentStep.token.coin.code),
                    enabled = !enabling,
                ) {
                    enabling = true
                    coroutineScope.launch {
                        try {
                            onEnableTokenIn()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Throwable) {
                            HudHelper.showErrorMessage(view, e.message ?: e.javaClass.simpleName)
                        } finally {
                            enabling = false
                        }
                    }
                }
            }

            SwapStep.Syncing -> {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    title = stringResource(R.string.Balance_Syncing),
                    loadingIndicator = true,
                    enabled = false
                )
            }

            SwapStep.AmlChecking -> {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    title = stringResource(R.string.Swap_Proceed),
                    loadingIndicator = true,
                    enabled = false
                )
            }

            is SwapStep.Error -> {
                val errorText = when (val error = currentStep.error) {
                    SwapError.InsufficientBalanceFrom -> stringResource(id = R.string.Swap_ErrorInsufficientBalance)
                    is NoSupportedSwapProvider -> stringResource(id = R.string.Swap_ErrorNoProviders)
                    is SwapRouteNotFound -> stringResource(id = R.string.Swap_ErrorNoQuote)
                    is UnknownHostException -> stringResource(id = R.string.Hud_Text_NoInternet)
                    is TokenNotEnabled -> stringResource(id = R.string.Swap_ErrorTokenNotEnabled)
                    is WalletSyncing -> stringResource(id = R.string.Swap_ErrorWalletSyncing)
                    is WalletNotSynced -> stringResource(id = R.string.Swap_ErrorWalletNotSynced)
                    else -> error.message ?: error.javaClass.simpleName
                }

                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_ERROR),
                    title = errorText,
                    enabled = false
                )
            }

            is SwapStep.ActionRequired -> {
                val action = currentStep.action
                val title = if (action.inProgress) {
                    action.getTitleInProgress()
                } else {
                    action.getTitle()
                }

                val executor = action.executor(navigation, onActionCompleted)

                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    variant = ButtonVariant.Secondary,
                    title = title,
                    loadingIndicator = action.inProgress,
                    enabled = !action.inProgress,
                ) {
                    onActionStarted.invoke()
                    executor()
                }
            }

            SwapStep.Proceed -> {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.SWAP_NEXT),
                    title = stringResource(R.string.Swap_Proceed),
                    enabled = proceedEnabled,
                    onClick = onClickNext
                )
            }
        }
    }
}

/**
 * The quote in one row: the route's score, which opens the list of routes, and the rate, which
 * a tap turns around.
 */
@Composable
private fun ProviderCellInfo(
    quote: SwapProviderQuote,
    showRegularPrice: Boolean,
    onClickPrice: () -> Unit,
    onClickProvider: () -> Unit,
) {
    val swapPriceUIHelper = SwapPriceUIHelper(
        quote.tokenIn,
        quote.tokenOut,
        quote.amountIn,
        quote.amountOut
    )
    val priceStr = if (showRegularPrice) {
        swapPriceUIHelper.priceStr
    } else {
        swapPriceUIHelper.priceInvStr
    }

    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(modifier = Modifier.weight(1f)) {
                RouteSelector(
                    riskLevel = quote.venue.riskLevel,
                    onClick = onClickProvider,
                    modifier = Modifier.testTag(TestTags.SWAP_PROVIDER),
                )
            }
            Text(
                modifier = Modifier
                    .testTag(TestTags.SWAP_PRICE)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = onClickPrice,
                    ),
                text = priceStr,
                style = ComposeAppTheme.typography.subheadSB,
                color = ComposeAppTheme.colors.leah,
                textAlign = TextAlign.End,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (BuildConfig.DEBUG && App.localStorage.showSwapProviderName) {
            CellSecondary(
                middle = {
                    CellMiddleInfo(eyebrow = "Provider".hs)
                },
                right = {
                    CellRightInfo(titleSubheadSb = quote.venue.name.hs)
                }
            )
        }
    }
}

/** The route's score with its icon, or the plain "Routes" label for a route that has none. */
@Composable
private fun RouteSelector(
    riskLevel: RiskLevel?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val color = riskLevel?.let { riskLevelColor(it) } ?: ComposeAppTheme.colors.leah
    Row(
        modifier = modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick,
        ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (riskLevel != null) {
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(riskLevel.icon),
                contentDescription = null,
                tint = color,
            )
            HSpacer(6.dp)
        }
        Text(
            text = stringResource(riskLevel?.title ?: R.string.Swap_Providers),
            style = ComposeAppTheme.typography.subheadSB,
            color = color,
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
fun PriceImpactField(
    priceImpact: BigDecimal?,
    priceImpactLevel: PriceImpactLevel?,
    navigation: HSNavigation
) {
    if (priceImpact == null || priceImpactLevel == null) return

    val infoTitle = stringResource(id = R.string.SwapInfo_PriceImpactTitle)
    val infoText = stringResource(id = R.string.SwapInfo_PriceImpactDescription)

    QuoteInfoRow(
        title = stringResource(R.string.Swap_PriceImpact),
        value = stringResource(R.string.Swap_Percent, priceImpact.toPlainString())
            .hs(color = getPriceImpactColor(priceImpactLevel)),
        onInfoClick = {
            navigation.slideFromBottom(
                SwapInfoSheet(SwapInfoSheet.Input(infoTitle, infoText))
            )
        }
    )
}

@Composable
fun PriceField(
    tokenIn: Token,
    tokenOut: Token,
    amountIn: BigDecimal,
    amountOut: BigDecimal,
    statPage: StatPage,
) {
    if (amountIn <= BigDecimal.ZERO || amountOut <= BigDecimal.ZERO) return

    var showRegularPrice by remember { mutableStateOf(true) }
    val swapPriceUIHelper = SwapPriceUIHelper(tokenIn, tokenOut, amountIn, amountOut)

    QuoteInfoRow(
        title = stringResource(R.string.Swap_Price),
        value = if (showRegularPrice) {
            swapPriceUIHelper.priceStr.hs(color = ComposeAppTheme.colors.leah)
        } else {
            swapPriceUIHelper.priceInvStr.hs(color = ComposeAppTheme.colors.leah)
        },
        onCellClick = {
            showRegularPrice = !showRegularPrice

            stat(page = statPage, event = StatEvent.TogglePrice)
        },
    )
}

@Composable
private fun SwapInput(
    amountIn: BigDecimal?,
    fiatAmountIn: BigDecimal?,
    fiatAmountInputEnabled: Boolean,
    onSwitchPairs: () -> Unit,
    switchPairsEnabled: Boolean,
    amountOut: BigDecimal?,
    fiatAmountOut: BigDecimal?,
    hasRateOut: Boolean,
    fiatPriceImpact: BigDecimal?,
    fiatPriceImpactLevel: PriceImpactLevel?,
    onValueChange: (BigDecimal?) -> Unit,
    onFiatValueChange: (BigDecimal?) -> Unit,
    onClickCoinFrom: () -> Unit,
    onClickCoinTo: () -> Unit,
    tokenIn: Token?,
    tokenOut: Token?,
    currency: Currency,
    focusRequester: FocusRequester,
    availableBalance: BigDecimal?,
    showBalancePlaceholder: Boolean,
    disabledPercents: Set<Int>,
    onPercentClick: (Int) -> Unit,
    onClearClick: (() -> Unit)
) {
    Column(
        modifier = Modifier.fillMaxWidth()
    ) {
        AvailableBalanceRow(
            balanceToken = tokenIn,
            availableBalance = availableBalance,
            showPlaceholder = showBalancePlaceholder,
            onPercentClick = onPercentClick,
            disabledPercents = disabledPercents,
            percentTestTag = TestTags::swapPercent,
            onClearClick = onClearClick,
            // An amount typed as fiat may not have its token amount yet
            showClear = amountIn != null || fiatAmountIn != null,
            clearTestTag = TestTags.SWAP_CLEAR,
        )
        Box {
            Column {
                TokenAmountInput(
                    token = tokenIn,
                    amount = amountIn,
                    fiatAmount = fiatAmountIn,
                    fiatAmountInputEnabled = fiatAmountInputEnabled,
                    currency = currency,
                    focusRequester = focusRequester,
                    onValueChange = onValueChange,
                    onFiatValueChange = onFiatValueChange,
                    amountExceedsBalance = false,
                    onTokenClick = onClickCoinFrom,
                    amountInputModifier = Modifier.testTag(TestTags.SWAP_AMOUNT_IN),
                    fiatAmountInputModifier = Modifier.testTag(TestTags.SWAP_FIAT_AMOUNT_IN),
                    showFiatUnavailable = true,
                    tokenSelectorModifier = Modifier.testTag(TestTags.SWAP_TOKEN_IN),
                )
                SwapCoinInputTo(
                    coinAmount = amountOut,
                    fiatAmount = fiatAmountOut,
                    hasRate = hasRateOut,
                    fiatPriceImpact = fiatPriceImpact,
                    fiatPriceImpactLevel = fiatPriceImpactLevel,
                    currency = currency,
                    token = tokenOut,
                    onClickCoin = onClickCoinTo
                )
            }
            Box(Modifier.align(Alignment.Center)) {
                HSIconButton(
                    variant = ButtonVariant.Secondary,
                    style = ButtonStyle.Solid,
                    size = ButtonSize.Small,
                    icon = painterResource(id = R.drawable.arrow_m_down_24),
                    enabled = switchPairsEnabled,
                    modifier = Modifier.testTag(TestTags.SWAP_SWITCH),
                    onClick = onSwitchPairs
                )
            }
        }
    }
}

@Composable
private fun SwapCoinInputTo(
    coinAmount: BigDecimal?,
    fiatAmount: BigDecimal?,
    hasRate: Boolean,
    fiatPriceImpact: BigDecimal?,
    fiatPriceImpactLevel: PriceImpactLevel?,
    currency: Currency,
    token: Token?,
    onClickCoin: () -> Unit,
) {
    BoxBordered(bottom = true) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TokenSelector(token = token, onClick = onClickCoin, modifier = Modifier.testTag(TestTags.SWAP_TOKEN_OUT))
            HSpacer(8.dp)
            Column(modifier = Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                val amountColor = if (coinAmount == null) ComposeAppTheme.colors.grey else ComposeAppTheme.colors.leah
                BasicText(
                    modifier = Modifier.testTag(TestTags.SWAP_AMOUNT_OUT),
                    text = (coinAmount ?: BigDecimal.ZERO).toPlainString(),
                    style = ComposeAppTheme.typography.headline1.copy(textAlign = TextAlign.End),
                    color = { amountColor },
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis,
                    autoSize = TextAutoSize.StepBased(
                        minFontSize = AmountFontSizes.last(),
                        maxFontSize = AmountFontSizes.first(),
                        stepSize = AmountFontSizeStep,
                    ),
                )
                if (hasRate) {
                    Row {
                        Text(
                            modifier = Modifier.testTag(TestTags.SWAP_FIAT_AMOUNT_OUT),
                            text = "${currency.symbol}${(fiatAmount ?: BigDecimal.ZERO).toPlainString()}",
                            style = ComposeAppTheme.typography.body,
                            color = if (fiatAmount == null) ComposeAppTheme.colors.andy else ComposeAppTheme.colors.grey,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        fiatPriceImpact?.let { diff ->
                            HSpacer(width = 4.dp)
                            Text(
                                text = stringResource(R.string.Swap_FiatPriceImpact, diff.toPlainString()),
                                style = ComposeAppTheme.typography.body,
                                color = getPriceImpactColor(fiatPriceImpactLevel),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                } else {
                    FiatUnavailable(currency, Modifier.testTag(TestTags.SWAP_FIAT_AMOUNT_OUT))
                }
            }
        }
    }
}

/** Shows [symbol] in front of a non-empty amount without making it part of the edited text. */
private fun currencySymbolPrefix(symbol: String) = VisualTransformation { originalText ->
    if (originalText.text.isEmpty()) {
        TransformedText(originalText, OffsetMapping.Identity)
    } else {
        val prefixLen = symbol.length
        TransformedText(
            text = AnnotatedString(symbol + originalText.text),
            offsetMapping = object : OffsetMapping {
                override fun originalToTransformed(offset: Int) =
                    offset + prefixLen
                override fun transformedToOriginal(offset: Int) =
                    (offset - prefixLen).coerceIn(0, originalText.text.length)
            }
        )
    }
}

@Composable
fun FiatAmountInput(
    value: BigDecimal?,
    currency: Currency,
    onValueChange: (BigDecimal?) -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    // Inside the field, so a tap on it focuses the field
    contentPadding: PaddingValues = PaddingValues(),
) {
    val state = remember { AmountFieldState(value) }
    LaunchedEffect(value) { state.sync(value) }
    val text = state.textFieldValue.text

    val displayTransformation = remember(currency.symbol) { currencySymbolPrefix(currency.symbol) }
    BasicTextField(
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state.onFocusChanged(it.isFocused) },
        value = state.textFieldValue,
        onValueChange = { state.onValueChange(it, onValueChange) },
        enabled = enabled,
        textStyle = ColoredTextStyle(
            color = ComposeAppTheme.colors.grey,
            textStyle = ComposeAppTheme.typography.body,
            textAlign = TextAlign.End
        ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal
        ),
        cursorBrush = SolidColor(ComposeAppTheme.colors.leah),
        visualTransformation = displayTransformation,
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (text.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Text(
                            text = "${currency.symbol}0",
                            style = ComposeAppTheme.typography.body,
                            color = ComposeAppTheme.colors.andy,
                        )
                    }
                }
                innerTextField()
            }
        }
    )
}

@Composable
fun AmountInput(
    value: BigDecimal?,
    onValueChange: (BigDecimal?) -> Unit,
    focusRequester: FocusRequester = FocusRequester(),
    error: Boolean,
    modifier: Modifier = Modifier,
    // Inside the field, so a tap on it focuses the field
    contentPadding: PaddingValues = PaddingValues(),
) {
    val textColor = if (error) ComposeAppTheme.colors.lucian else ComposeAppTheme.colors.leah
    val state = rememberSaveable(saver = AmountFieldState.Saver) { AmountFieldState(value) }
    LaunchedEffect(value) { state.sync(value) }
    val textFieldValue = state.textFieldValue

    var fieldWidth by remember { mutableIntStateOf(0) }
    val largestStyle = ComposeAppTheme.typography.headline1
    val textStyle = fittingAmountTextStyle(
        text = textFieldValue.text,
        style = largestStyle,
        fieldWidth = fieldWidth,
        contentPadding = contentPadding,
    )
    // The line keeps the height of the largest size, so the block does not move when the
    // amount shrinks
    val textMeasurer = rememberTextMeasurer()
    val lineHeight = with(LocalDensity.current) {
        remember(largestStyle) { textMeasurer.measure("0", largestStyle).size.height }.toDp()
    }

    BasicTextField(
        modifier = modifier
            .fillMaxWidth()
            .onSizeChanged { fieldWidth = it.width }
            .focusRequester(focusRequester)
            .onFocusChanged { state.onFocusChanged(it.isFocused) },
        value = textFieldValue,
        onValueChange = { state.onValueChange(it, onValueChange) },
        textStyle = ColoredTextStyle(
            color = textColor,
            textStyle = textStyle,
            textAlign = TextAlign.End
        ),
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal
        ),
        cursorBrush = SolidColor(textColor),
        decorationBox = { innerTextField ->
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(contentPadding)
                    .heightIn(min = lineHeight),
                contentAlignment = Alignment.CenterEnd,
            ) {
                if (textFieldValue.text.isEmpty()) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                        Text(
                            text = "0",
                            style = largestStyle,
                            color = ComposeAppTheme.colors.grey,
                        )
                    }
                }
                innerTextField()
            }
        },
    )
}

/**
 * What an amount field shows and where its cursor is. Typing goes on at the end of the amount
 * wherever the tap that focused the field landed.
 */
@Stable
internal class AmountFieldState(initial: BigDecimal?) {
    private var amount = initial
    var textFieldValue by mutableStateOf(TextFieldValue(initial?.toPlainString() ?: ""))
        private set

    private var focused = false

    // Covers the cursor move that the focusing tap makes after the field has gained focus
    private var cursorToEndPending = false

    /** Takes an amount set from outside; one that equals what is typed leaves the text as it is. */
    fun sync(value: BigDecimal?) {
        if (value?.stripTrailingZeros() != amount?.stripTrailingZeros()) {
            amount = value
            val text = value?.toPlainString() ?: ""
            // Typing goes on after an amount that changed under the cursor
            textFieldValue = TextFieldValue(text, if (focused) TextRange(text.length) else TextRange.Zero)
        }
    }

    fun onFocusChanged(focused: Boolean) {
        this.focused = focused
        cursorToEndPending = focused
        // A tap that moves no cursor, such as one left of the text, leaves this in place
        textFieldValue = textFieldValue.copy(
            selection = if (focused) TextRange(textFieldValue.text.length) else TextRange.Zero
        )
    }

    /** Text that is not a number is refused, so the field keeps what it had. */
    fun onValueChange(newValue: TextFieldValue, onAmountChange: (BigDecimal?) -> Unit) {
        val newAmount = if (newValue.text.isBlank()) {
            null
        } else {
            newValue.text.toBigDecimalOrNull() ?: return
        }
        amount = newAmount
        textFieldValue = if (cursorToEndPending) {
            newValue.copy(selection = TextRange(newValue.text.length))
        } else {
            newValue
        }
        cursorToEndPending = false
        onAmountChange(newAmount)
    }

    companion object {
        val Saver = Saver<AmountFieldState, String>(
            save = { it.textFieldValue.text },
            restore = { text ->
                AmountFieldState(text.toBigDecimalOrNull()).apply { textFieldValue = TextFieldValue(text) }
            },
        )
    }
}

/** The sizes an amount steps down through while it does not fit on one line. */
private val AmountFontSizes = listOf(20.sp, 18.sp, 16.sp)
private val AmountFontSizeStep = 2.sp

/**
 * [style] at the largest of [AmountFontSizes] at which [text] fits the field on one line, or at
 * the smallest when none does; the field then scrolls.
 */
@Composable
private fun fittingAmountTextStyle(
    text: String,
    style: TextStyle,
    fieldWidth: Int,
    contentPadding: PaddingValues,
): TextStyle {
    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current

    return remember(text, style, fieldWidth, contentPadding, density, layoutDirection) {
        val padding = with(density) {
            (contentPadding.calculateStartPadding(layoutDirection) +
                contentPadding.calculateEndPadding(layoutDirection)).roundToPx()
        }
        val available = fieldWidth - padding
        val fontSize = AmountFontSizes.firstOrNull { size ->
            available <= 0 ||
                textMeasurer.measure(text, style.copy(fontSize = size), maxLines = 1).size.width <= available
        } ?: AmountFontSizes.last()
        style.copy(fontSize = fontSize)
    }
}

@Composable
fun getPriceImpactColor(priceImpactLevel: PriceImpactLevel?): Color {
    return when (priceImpactLevel) {
        PriceImpactLevel.Normal -> ComposeAppTheme.colors.leah
        PriceImpactLevel.Warning -> ComposeAppTheme.colors.jacob
        PriceImpactLevel.High -> ComposeAppTheme.colors.lucian
        PriceImpactLevel.Forbidden -> ComposeAppTheme.colors.lucian

        else -> ComposeAppTheme.colors.leah
    }
}
