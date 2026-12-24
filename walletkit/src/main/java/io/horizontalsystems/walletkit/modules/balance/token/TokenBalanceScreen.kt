package io.horizontalsystems.walletkit.modules.balance.token

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.SheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSAmountText
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSErrorMessage
import io.horizontalsystems.designkit.components.HSLoader
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.Caution
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.isCustom
import io.horizontalsystems.walletkit.core.shorten
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.balance.AttentionIconType
import io.horizontalsystems.walletkit.modules.balance.BalanceViewItem
import io.horizontalsystems.walletkit.modules.balance.DeemedValue
import io.horizontalsystems.walletkit.modules.balance.LockedValue
import io.horizontalsystems.walletkit.modules.balance.ReserveLockedValue
import io.horizontalsystems.walletkit.modules.balance.ZcashLockedValue
import io.horizontalsystems.walletkit.modules.balance.ui.BalanceActionButton
import io.horizontalsystems.walletkit.modules.balance.ui.ZcashMigrationBottomSheet
import io.horizontalsystems.walletkit.modules.coin.CoinPage
import io.horizontalsystems.walletkit.modules.multiswap.SwapPage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.receive.ReceivePage
import io.horizontalsystems.walletkit.modules.send.v2.SendRecipientPage
import io.horizontalsystems.walletkit.modules.syncerror.SyncErrorSheet
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoPage
import io.horizontalsystems.walletkit.modules.transactionInfo.TransactionInfoPayload
import io.horizontalsystems.walletkit.modules.transactions.TransactionViewItem
import io.horizontalsystems.walletkit.modules.transactions.transactionList
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.TextAttention
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BalanceAmountGroup
import io.horizontalsystems.walletkit.uiv3.components.BalanceButtonsGroup
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupHorizontal
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetContent
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetHeaderV3
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfoTextIcon
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfoTextIcon
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.CellSecondary
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch


// The length of the slide a page comes in with, see HSPage
private const val SLIDE_DURATION_MILLIS = 300L
private const val HISTORY_FADE_MILLIS = 200

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TokenBalanceScreen(
    viewModel: TokenBalanceViewModel,
    navigation: HSNavigation
) {
    val uiState = viewModel.uiState
    var bottomSheetContent by remember { mutableStateOf<LockedValue?>(null) }
    val coroutineScope = rememberCoroutineScope()
    val bottomSheetState =
        rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val tronBottomSheetState =
        rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var isTronAlertVisible by remember { mutableStateOf(false) }
    var isMigrationSheetVisible by remember { mutableStateOf(false) }
    val migrationSheetState =
        rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val loading = uiState.balanceViewItem?.syncing == true

    LaunchedEffect(uiState.showSyncErrorAlert) {
        if (uiState.showSyncErrorAlert) {
            delay(300)
            openSyncErrorDialog(uiState, navigation)
            viewModel.hideSyncErrorAlert()
        }
    }

    LaunchedEffect(uiState.showTronNotActiveAlert) {
        if (uiState.showTronNotActiveAlert) {
            coroutineScope.launch {
                delay(300)
                isTronAlertVisible = true
                viewModel.hideTronNotActiveAlert()
            }
        }
    }

    LaunchedEffect(uiState.alertUnshieldedBalance) {
        if (uiState.alertUnshieldedBalance != null) {
            bottomSheetContent = ZcashLockedValue(
                title = TranslatableString.ResString(R.string.Balance_Zcash_UnshieldedBalanceDetected_Info_Title),
                info = TranslatableString.ResString(R.string.Balance_Zcash_UnshieldedBalance_Info_Description),
                coinValue = DeemedValue("", false)
            )
            viewModel.transparentZecAmountWarningShown(uiState.alertUnshieldedBalance)
        }
    }

    HSScaffold(
        title = uiState.title,
        onBack = navigation::removeLastOrNull,
        menuItems = buildList {
            if (uiState.balanceViewItem?.isWatchAccount == true) {
                add(
                    MenuItem(
                        icon = R.drawable.chart_24,
                        title = TranslatableString.ResString(R.string.Coin_Info),
                        onClick = {
                            val coinUid = uiState.balanceViewItem.wallet.coin.uid
                            val arguments = CoinPage.Input(coinUid)

                            navigation.slideFromRight(CoinPage(arguments))

                            stat(
                                page = StatPage.TokenPage,
                                event = StatEvent.OpenCoin(coinUid)
                            )
                        }
                    )
                )
            }
        }
    ) {
        val onClickReceive = {
            val wallet = viewModel.wallet
            val chainReceivePage = ChainRegistry[wallet.token.blockchainType]?.receivePage(wallet)
            if (chainReceivePage != null) {
                navigation.slideFromRight(chainReceivePage)
            } else {
                navigation.slideFromRight(
                    ReceivePage(ReceivePage.Input(wallet))
                )
            }

            stat(page = StatPage.TokenPage, event = StatEvent.OpenReceive(wallet.token))
        }

        // The history is shown once the page has slid in. Its rows are composed in one frame
        // that takes long enough to make the slide stutter when it falls into it. Saved, so
        // that coming back to the page does not wait again.
        var slidIn by rememberSaveable { mutableStateOf(false) }
        LaunchedEffect(Unit) {
            if (!slidIn) {
                // The slide starts with the frame after the one that composes the page
                withFrameNanos { }
                delay(SLIDE_DURATION_MILLIS)
                slidIn = true
            }
        }
        val historyAlpha = remember { Animatable(if (slidIn) 1f else 0f) }
        val historyShown = slidIn && uiState.transactions != null
        LaunchedEffect(historyShown) {
            if (historyShown) {
                historyAlpha.animateTo(1f, tween(HISTORY_FADE_MILLIS))
            }
        }
        val historyModifier = Modifier.graphicsLayer { alpha = historyAlpha.value }

        val transactionItems = uiState.transactions.takeIf { slidIn }
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(ComposeAppTheme.colors.lawrence)
        ) {
            item {
                uiState.balanceViewItem?.let { balanceViewItem ->
                    val attentionIcon = uiState.attentionIcon
                    val trailingContent: (@Composable () -> Unit)? = if (loading) {
                        { HSLoader(size = 20.dp) }
                    } else if (attentionIcon != null) {
                        {
                            AttentionIconButton(
                                caution = attentionIcon.caution,
                                onClick = {
                                    when (attentionIcon.type) {
                                        AttentionIconType.SyncError ->
                                            openSyncErrorDialog(uiState, navigation)

                                        AttentionIconType.TronNotActive ->
                                            isTronAlertVisible = true
                                    }
                                }
                            )
                        }
                    } else {
                        null
                    }

                    TokenBalanceHeader(
                        balanceViewItem = balanceViewItem,
                        navigation = navigation,
                        viewModel = viewModel,
                        receiveAddress = uiState.receiveAddress,
                        warning = uiState.warningMessage,
                        onClickReceive = onClickReceive,
                        chartButtonEnabled = uiState.chartButtonEnabled,
                        trailingContent = trailingContent,
                    )

                    balanceViewItem.birthdayHeight?.let { birthdayHeight ->
                        BirthdayHeightCell(
                            birthdayHeight = birthdayHeight,
                            onClick = {
                                navigation.slideFromRight(
                                    EnterBirthdayHeightPage(EnterBirthdayHeightPage.Input(
                                        blockchainType = balanceViewItem.wallet.token.blockchainType,
                                        account = balanceViewItem.wallet.account,
                                        currentBirthdayHeight = birthdayHeight
                                    ))
                                )
                            }
                        )
                    }

                    ChainRegistry[balanceViewItem.wallet.token.blockchainType]
                        ?.TokenBalanceExtraCells(balanceViewItem.wallet, navigation)

                    uiState.zcashMigrationRequiredAmount?.let { amount ->
                        MigrationRequiredCell(
                            amount = amount,
                            balanceHidden = balanceViewItem.balanceHidden,
                            onClick = { isMigrationSheetVisible = true }
                        )
                    }

                    LockedBalanceSection(
                        balanceViewItem = balanceViewItem,
                        showBottomSheet = { content ->
                            bottomSheetContent = content
                        }
                    )
                }
            }

            if (transactionItems.isNullOrEmpty()) {
                item {
                    uiState.error?.takeIf { slidIn }?.let {
                        VSpacer(82.dp)
                        HSErrorMessage(
                            modifier = historyModifier
                                .fillMaxWidth()
                                .padding(horizontal = 64.dp),
                            icon = painterResource(it.icon),
                            title = it.errorTitle,
                            subtitle = it.message,
                        )
                    }
                }
            } else {
                transactionList(
                    transactionsMap = transactionItems,
                    itemModifier = historyModifier,
                    willShow = { viewModel.willShow(it) },
                    onClick = {
                        onTransactionClick(
                            it,
                            viewModel,
                            navigation
                        )
                    },
                    onBottomReached = { viewModel.onBottomReached() }
                )
            }
        }
    }
    bottomSheetContent?.let { lockedValue ->
        when (lockedValue) {
            is ReserveLockedValue -> {
                ReserveLockedBalanceBottomSheet(
                    sheetState = bottomSheetState,
                    reserveLockedValue = lockedValue,
                    onClose = {
                        coroutineScope.launch {
                            bottomSheetState.hide()
                            bottomSheetContent = null
                        }
                    }
                )
            }

            is ZcashLockedValue -> {
                ZcashLockedBalanceBottomSheet(
                    sheetState = bottomSheetState,
                    wallet = viewModel.wallet,
                    title = lockedValue.title.getString(),
                    info = lockedValue.info.getString(),
                    onShieldClick = { wallet ->
                        coroutineScope.launch {
                            bottomSheetState.hide()
                            bottomSheetContent = null
                            ChainRegistry[wallet.token.blockchainType]
                                ?.shieldPage(wallet, TokenBalancePage::class)
                                ?.let { navigation.slideFromRight(it) }
                        }
                    },
                    onClose = {
                        coroutineScope.launch {
                            bottomSheetState.hide()
                            bottomSheetContent = null
                        }
                    }
                )
            }

            else -> {
                InfoBottomSheet(
                    lockedValue = lockedValue,
                    bottomSheetState = bottomSheetState,
                    hideBottomSheet = {
                        coroutineScope.launch {
                            bottomSheetState.hide()
                            bottomSheetContent = null
                        }
                    }
                )
            }
        }

    }
    if (isMigrationSheetVisible) {
        ZcashMigrationBottomSheet(
            sheetState = migrationSheetState,
            onMigrateClick = {
                coroutineScope.launch {
                    migrationSheetState.hide()
                    isMigrationSheetVisible = false
                    ChainRegistry[viewModel.wallet.token.blockchainType]
                        ?.migrationPage(viewModel.wallet, TokenBalancePage::class)
                        ?.let { navigation.slideFromRight(it) }
                }
            },
            onClose = {
                coroutineScope.launch {
                    migrationSheetState.hide()
                    isMigrationSheetVisible = false
                }
            }
        )
    }
    if (isTronAlertVisible) {
        val context = LocalContext.current
        TronAlertBottomSheet(
            hideBottomSheet = {
                coroutineScope.launch {
                    tronBottomSheetState.hide()
                    isTronAlertVisible = false
                }
            },
            onActionButtonClick = {
                coroutineScope.launch {
                    tronBottomSheetState.hide()
                    isTronAlertVisible = false

                    try {
                        val wallet = viewModel.getWalletForTronReceive()
                        navigation.slideFromRight(
                            ReceivePage(ReceivePage.Input(wallet))
                        )
                    } catch (e: IllegalStateException) {
                        Toast.makeText(context, e.message, Toast.LENGTH_SHORT).show()
                    }
                }
            },
            bottomSheetState = tronBottomSheetState,
        )
    }

}

@Composable
private fun AttentionIconButton(caution: Caution, onClick: () -> Unit) {
    val tint = if (caution.type == Caution.Type.Error) {
        ComposeAppTheme.colors.lucian
    } else {
        ComposeAppTheme.colors.jacob
    }
    Icon(
        modifier = Modifier
            .size(20.dp)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        painter = painterResource(R.drawable.warning_filled_24),
        contentDescription = caution.text,
        tint = tint,
    )
}

private fun openSyncErrorDialog(
    uiState: TokenBalanceModule.TokenBalanceUiState,
    navigation: HSNavigation
) {
    val wallet = uiState.balanceViewItem?.wallet
    val errorMessage = uiState.failedErrorMessage

    wallet?.let {
        navigation.slideFromBottom(
            SyncErrorSheet(SyncErrorSheet.Input(wallet, errorMessage))
        )
    }
}


private fun onTransactionClick(
    transactionViewItem: TransactionViewItem,
    tokenBalanceViewModel: TokenBalanceViewModel,
    navigation: HSNavigation
) {
    val transactionItem = tokenBalanceViewModel.getTransactionItem(transactionViewItem) ?: return
    TransactionInfoPayload.record = transactionItem.record

    navigation.slideFromBottom(TransactionInfoPage)

    stat(page = StatPage.TokenPage, event = StatEvent.Open(StatPage.TransactionInfo))
}

@Composable
private fun TokenBalanceHeader(
    balanceViewItem: BalanceViewItem,
    navigation: HSNavigation,
    viewModel: TokenBalanceViewModel,
    receiveAddress: String?,
    warning: String?,
    onClickReceive: () -> Unit,
    chartButtonEnabled: Boolean,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(ComposeAppTheme.colors.tyler)
    ) {
        val title: String
        val subtitle: String
        var titleColor = ComposeAppTheme.colors.leah
        var subtitleColor = ComposeAppTheme.colors.grey

        if (balanceViewItem.balanceHidden || balanceViewItem.primaryValue == null) {
            title = "* * *"
            subtitle = ""
        } else {
            if (balanceViewItem.attentionIcon?.type == AttentionIconType.TronNotActive) {
                titleColor = ComposeAppTheme.colors.andy
                subtitleColor = ComposeAppTheme.colors.jacob
            }

            title = balanceViewItem.primaryValue.value
            subtitle = when {
                balanceViewItem.syncingTextValue != null -> balanceViewItem.syncingTextValue
                balanceViewItem.attentionIcon?.type == AttentionIconType.TronNotActive -> balanceViewItem.attentionIcon.caution.text
                balanceViewItem.secondaryValue?.value != null -> balanceViewItem.secondaryValue.value
                else -> ""
            }
        }

        BalanceAmountGroup {
            HSAmountText(
                modifier = Modifier.testTag(TestTags.TOKEN_BALANCE),
                title = title,
                subtitle = subtitle,
                titleColor = titleColor,
                subtitleColor = subtitleColor,
                onClickTitle = {
                    viewModel.toggleBalanceVisibility()
                    HudHelper.vibrate(context)

                    stat(page = StatPage.TokenPage, event = StatEvent.ToggleBalanceHidden)
                },
                onClickSubtitle = {
                    viewModel.toggleBalanceVisibility()
                    HudHelper.vibrate(context)

                    stat(page = StatPage.TokenPage, event = StatEvent.ToggleBalanceHidden)
                },
                trailingContent = trailingContent,
            )
            if (!balanceViewItem.isWatchAccount) {
                ButtonsRow(
                    viewItem = balanceViewItem,
                    navigation = navigation,
                    chartButtonEnabled = chartButtonEnabled,
                    onClickReceive = onClickReceive
                )
            }
        }
        if (balanceViewItem.isWatchAccount) {
            receiveAddress?.let { receiveAddress ->
                CellPrimary(
                    middle = {
                        CellMiddleInfoTextIcon(text = stringResource(R.string.Balance_ReceiveAddress).hs)
                    },
                    right = {
                        CellRightNavigation(
                            subtitle = receiveAddress.shorten()
                                .hs(color = ComposeAppTheme.colors.leah)
                        )
                    },
                    backgroundColor = ComposeAppTheme.colors.tyler,
                    onClick = onClickReceive
                )
            }
        }
        warning?.let { warning ->
            TextAttention(
                modifier = Modifier
                    .background(ComposeAppTheme.colors.tyler)
                    .padding(16.dp),
                text = warning
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TronAlertBottomSheet(
    hideBottomSheet: () -> Unit,
    onActionButtonClick: () -> Unit,
    bottomSheetState: SheetState,
) {
    BottomSheetContent(
        onDismissRequest = hideBottomSheet,
        sheetState = bottomSheetState,
        buttons = {
            HSButton(
                title = stringResource(R.string.Button_ViewMyAddress),
                variant = ButtonVariant.Secondary,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.TOKEN_TRON_VIEW_ADDRESS),
                onClick = onActionButtonClick
            )
        }
    ) {
        BottomSheetHeaderV3(
            image72 = painterResource(R.drawable.warning_filled_24),
            imageTint = ComposeAppTheme.colors.jacob,
            title = stringResource(R.string.Tron_TokenPage_AddressNotActive_Title)
        )
        TextBlock(
            text = stringResource(R.string.Tron_TokenPage_AddressNotActive_Info),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun LockedBalanceSection(
    balanceViewItem: BalanceViewItem,
    showBottomSheet: (LockedValue) -> Unit,
) {
    balanceViewItem.lockedValues.forEach { lockedValue ->

        when (lockedValue) {
            is ZcashLockedValue -> {
                LockedBalanceZcashCell(
                    title = lockedValue.title.getString(),
                    lockedAmount = lockedValue.coinValue,
                    balanceHidden = balanceViewItem.balanceHidden,
                ) {
                    showBottomSheet(lockedValue)
                }
            }

            else -> {
                LockedBalanceCell(
                    title = lockedValue.title.getString(),
                    lockedAmount = lockedValue.coinValue,
                    balanceHidden = balanceViewItem.balanceHidden,
                    onClickInfo = { showBottomSheet(lockedValue) },
                    modifier = lockedValue.testTag?.let { Modifier.testTag(it) } ?: Modifier,
                )
            }
        }
    }
}


@Composable
private fun MigrationRequiredCell(
    amount: String,
    balanceHidden: Boolean,
    onClick: () -> Unit
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            middle = {
                CellMiddleInfo(
                    eyebrow = stringResource(R.string.Balance_Zcash_MigrationRequired).hs(color = ComposeAppTheme.colors.jacob)
                )
            },
            right = {
                CellRightInfoTextIcon(
                    text = (if (!balanceHidden) amount else "*****").hs(color = ComposeAppTheme.colors.jacob),
                    icon = painterResource(R.drawable.warning_filled_24),
                    iconTint = ComposeAppTheme.colors.jacob
                )
            },
            backgroundColor = ComposeAppTheme.colors.lawrence,
            onClick = onClick
        )
    }
}

@Composable
private fun BirthdayHeightCell(
    birthdayHeight: Long,
    onClick: () -> Unit
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            middle = {
                CellMiddleInfo(eyebrow = stringResource(R.string.Restore_BirthdayHeight).hs)
            },
            right = {
                CellRightNavigation(
                    subtitle = birthdayHeight.toString().hs(color = ComposeAppTheme.colors.leah)
                )
            },
            backgroundColor = ComposeAppTheme.colors.lawrence,
            onClick = onClick
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun InfoBottomSheet(
    lockedValue: LockedValue,
    hideBottomSheet: () -> Unit,
    bottomSheetState: SheetState
) {
    BottomSheetContent(
        onDismissRequest = hideBottomSheet,
        sheetState = bottomSheetState,
        buttons = {
            HSButton(
                title = stringResource(R.string.Button_Understand),
                variant = ButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
                onClick = hideBottomSheet
            )
        }
    ) {
        BottomSheetHeaderV3(
            image72 = painterResource(R.drawable.book_24),
            title = lockedValue.title.getString()
        )
        TextBlock(
            text = lockedValue.info.getString(),
            textAlign = TextAlign.Center
        )
        VSpacer(16.dp)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ZcashLockedBalanceBottomSheet(
    sheetState: SheetState,
    wallet: Wallet,
    title: String,
    info: String,
    onShieldClick: (Wallet) -> Unit,
    onClose: () -> Unit
) {
    BottomSheetContent(
        onDismissRequest = onClose,
        sheetState = sheetState
    ) {
        BottomSheetHeaderV3(
            image72 = painterResource(R.drawable.shield_off_24),
            title = title
        )
        TextBlock(
            text = info,
            textAlign = TextAlign.Center
        )
        VSpacer(16.dp)
        ButtonsGroupHorizontal {
            HSButton(
                title = stringResource(R.string.Button_Cancel),
                variant = ButtonVariant.Secondary,
                modifier = Modifier.weight(1f),
                onClick = onClose
            )
            HSButton(
                title = stringResource(R.string.Balance_Zcash_UnshieldedBalance_Shield),
                variant = ButtonVariant.Primary,
                modifier = Modifier.weight(1f),
                onClick = {
                    onShieldClick(wallet)
                }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReserveLockedBalanceBottomSheet(
    sheetState: SheetState,
    reserveLockedValue: ReserveLockedValue,
    onClose: () -> Unit
) {
    BottomSheetContent(
        onDismissRequest = onClose,
        sheetState = sheetState,
        buttons = {
            HSButton(
                title = stringResource(R.string.Button_Close),
                variant = ButtonVariant.Secondary,
                modifier = Modifier.fillMaxWidth(),
                onClick = onClose
            )
        }
    ) {
        BottomSheetHeaderV3(
            title = stringResource(R.string.Info_Reserved_Title)
        )
        Column(
            modifier = Modifier
                .padding(vertical = 8.dp, horizontal = 16.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(1.dp, ComposeAppTheme.colors.blade, RoundedCornerShape(16.dp))
                .padding(vertical = 8.dp)
        ) {
            reserveLockedValue.lockedValues.forEach { item ->
                CellSecondary(
                    middle = {
                        CellMiddleInfo(
                            eyebrow = item.title.hs
                        )
                    },
                    right = {
                        CellRightInfo(
                            title = item.value.hs
                        )
                    }
                )
            }
        }
        TextBlock(
            text = reserveLockedValue.info.getString(),
        )
    }
}

@Composable
private fun LockedBalanceCell(
    title: String,
    lockedAmount: DeemedValue<String>,
    balanceHidden: Boolean,
    onClickInfo: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            middle = {
                CellMiddleInfoTextIcon(
                    text = title.hs,
                    icon = painterResource(R.drawable.info_filled_24),
                    iconTint = ComposeAppTheme.colors.grey,
                    onIconClick = onClickInfo,
                )
            },
            right = {
                CellRightInfoTextIcon(
                    text = if (!balanceHidden) lockedAmount.value.hs else "*****".hs,
                )
            },
            modifier = modifier,
            backgroundColor = ComposeAppTheme.colors.lawrence
        )
    }
}

@Composable
private fun LockedBalanceZcashCell(
    title: String,
    lockedAmount: DeemedValue<String>,
    balanceHidden: Boolean,
    onClickInfo: () -> Unit
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            middle = {
                CellMiddleInfo(
                    eyebrow = title.hs,
                )
            },
            right = {
                CellRightInfoTextIcon(
                    text = if (!balanceHidden) lockedAmount.value.hs(
                        color = ComposeAppTheme.colors.jacob
                    ) else "*****".hs,
                    icon = painterResource(R.drawable.warning_filled_24),
                    iconTint = ComposeAppTheme.colors.jacob,
                )
            },
            backgroundColor = ComposeAppTheme.colors.lawrence,
            onClick = onClickInfo
        )
    }
}

@Composable
private fun ButtonsRow(
    viewItem: BalanceViewItem,
    navigation: HSNavigation,
    chartButtonEnabled: Boolean,
    onClickReceive: () -> Unit
) {
    BalanceButtonsGroup {
        if (chartButtonEnabled) {
            BalanceActionButton(
                variant = ButtonVariant.Primary,
                icon = R.drawable.chart_24,
                title = stringResource(R.string.Coin_Chart),
                modifier = Modifier.testTag(TestTags.TOKEN_CHART),
                enabled = !viewItem.wallet.token.isCustom,
                onClick = {
                    val coinUid = viewItem.wallet.coin.uid
                    val arguments = CoinPage.Input(coinUid)

                    navigation.slideFromRight(CoinPage(arguments))

                    stat(page = StatPage.TokenPage, event = StatEvent.OpenCoin(coinUid))
                },
            )
        }
        BalanceActionButton(
            variant = ButtonVariant.Secondary,
            icon = R.drawable.arrow_m_down_24,
            title = stringResource(R.string.Balance_Receive),
            modifier = Modifier.testTag(TestTags.TOKEN_RECEIVE),
            onClick = onClickReceive,
        )
        BalanceActionButton(
            variant = ButtonVariant.Secondary,
            icon = R.drawable.arrow_m_up_24,
            title = stringResource(R.string.Balance_Send),
            modifier = Modifier.testTag(TestTags.TOKEN_SEND),
            onClick = {
                navigation.slideFromRight(SendRecipientPage(viewItem.wallet))

                stat(
                    page = StatPage.TokenPage,
                    event = StatEvent.OpenSend(viewItem.wallet.token)
                )
            },
        )
        if (viewItem.swapVisible) {
            BalanceActionButton(
                variant = ButtonVariant.Secondary,
                icon = R.drawable.swap_e_24,
                title = stringResource(R.string.Swap),
                modifier = Modifier.testTag(TestTags.TOKEN_SWAP),
                onClick = {
                    navigation.slideFromRight(SwapPage(SwapPage.Input(tokenIn = viewItem.wallet.token)))

                    stat(page = StatPage.TokenPage, event = StatEvent.Open(StatPage.Swap))
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Preview
@Composable
private fun InfoBottomSheetPreview() {
    val bottomSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val lockedValue = LockedValue(
        title = TranslatableString.ResString(R.string.Balance_Zcash_UnshieldedBalanceDetected_Info_Title),
        info = TranslatableString.ResString(R.string.Balance_Zcash_UnshieldedBalance_Info_Description),
        coinValue = DeemedValue("", false)
    )

    ComposeAppTheme {
        InfoBottomSheet(
            lockedValue,
            hideBottomSheet = {},
            bottomSheetState,
        )
    }
}