package io.horizontalsystems.walletkit.modules.main

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.LocalNetworkPermissionEffect
import io.horizontalsystems.walletkit.core.managers.RateAppManager
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.core.stats.statTab
import io.horizontalsystems.walletkit.modules.balance.ui.BalanceScreen
import io.horizontalsystems.walletkit.modules.main.MainModule.MainNavigation
import io.horizontalsystems.walletkit.modules.market.MarketScreen
import io.horizontalsystems.walletkit.modules.multiswap.SwapScreen
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.rateapp.RateApp
import io.horizontalsystems.walletkit.modules.releasenotes.ReleaseNotesPage
import io.horizontalsystems.walletkit.modules.rooteddevice.RootedDeviceModule
import io.horizontalsystems.walletkit.modules.rooteddevice.RootedDeviceScreen
import io.horizontalsystems.walletkit.modules.rooteddevice.RootedDeviceViewModel
import io.horizontalsystems.walletkit.modules.sendtokenselect.SendTokenSelectPage
import io.horizontalsystems.walletkit.modules.settings.donate.WhyDonatePage
import io.horizontalsystems.walletkit.modules.settings.main.SettingsScreen
import io.horizontalsystems.walletkit.modules.tor.TorStatusView
import io.horizontalsystems.walletkit.modules.transactions.TransactionsViewModel
import io.horizontalsystems.walletkit.modules.walletconnect.WCAccountTypeNotSupportedSheet
import io.horizontalsystems.walletkit.modules.walletconnect.WCErrorNoAccountSheet
import io.horizontalsystems.walletkit.modules.walletconnect.WCManager.SupportState
import io.horizontalsystems.walletkit.ui.compose.components.BadgeText
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.bottombars.HsNavigationBarItem
import io.horizontalsystems.walletkit.uiv3.components.bottombars.HsNavigationBarItemDefaults
import kotlinx.coroutines.delay

@Composable
fun MainScreenWithRootedDeviceCheck(
    transactionsViewModel: TransactionsViewModel,
    navigation: HSNavigation,
    rootedDeviceViewModel: RootedDeviceViewModel = viewModel(factory = RootedDeviceModule.Factory()),
    mainActivityViewModel: MainActivityViewModel,
    parentScreenContentKey: String
) {
    if (rootedDeviceViewModel.showRootedDeviceWarning) {
        RootedDeviceScreen { rootedDeviceViewModel.ignoreRootedDeviceWarning() }
    } else {
        MainScreen(mainActivityViewModel, transactionsViewModel, navigation, parentScreenContentKey)
    }
}

@Composable
private fun MainScreen(
    mainActivityViewModel: MainActivityViewModel,
    transactionsViewModel: TransactionsViewModel,
    navigation: HSNavigation,
    parentScreenContentKey: String,
    // Activity-scoped so the navigation root (Nav3) can reach it for widget deeplinks
    // before this screen is composed. EntryPage is never popped, so the lifetime is the same.
    viewModel: MainViewModel = MainModule.viewModel(LocalActivity.current as ComponentActivity)
) {
    val activityIntent by mainActivityViewModel.intentLiveData.observeAsState()
    val isLocked by App.pinComponent.isLockedFlow.collectAsStateWithLifecycle()

    // Not while locked: the system dialog would come up over the unlock screen.
    val localNetworkAccessViewModel = viewModel<LocalNetworkAccessViewModel>(factory = LocalNetworkAccessViewModel.Factory())
    LocalNetworkPermissionEffect(
        needed = localNetworkAccessViewModel.uiState.accessNeeded && !isLocked,
        onGranted = localNetworkAccessViewModel::onAccessGranted,
    )
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        localNetworkAccessViewModel.refresh()
    }
    // MainScreen stays composed under the unlock overlay, so without this gate a deeplink opened
    // while the app is locked would be acted on behind the lock screen — referral registration,
    // TonConnect links, prefilled send flows, the WalletConnect list. The intent is deliberately
    // left unconsumed (no intentHandled() call) so this effect re-runs when isLocked flips back.
    // Market deeplinks (widget taps) never get here: Nav3 opens them at the navigation root.
    LaunchedEffect(activityIntent, isLocked) {
        if (isLocked) return@LaunchedEffect

        activityIntent?.data?.let {
            delay(1000)
            viewModel.handleDeepLink(it)
            mainActivityViewModel.intentHandled()
        }
    }

    val uiState = viewModel.uiState
    val navigationBarHeight = 56.dp

    Scaffold(
        containerColor = ComposeAppTheme.colors.tyler,
        bottomBar = {
            Column(
                modifier = Modifier
                    .background(ComposeAppTheme.colors.blade)
                    .windowInsetsPadding(WindowInsets.navigationBars)
            ) {
                if (uiState.torEnabled) {
                    TorStatusView()
                }
                NavigationBar(
                    modifier = Modifier.height(navigationBarHeight),
                    containerColor = ComposeAppTheme.colors.blade,
                ) {
                    uiState.mainNavItems.forEach { destination ->
                        HsNavigationBarItem(
                            modifier = Modifier.testTag(TestTags.tab(destination.mainNavItem.name)),
                            selected = destination.selected,
                            onClick = {
                                viewModel.onSelect(destination.mainNavItem)
                                stat(
                                    page = StatPage.Main,
                                    event = StatEvent.SwitchTab(destination.mainNavItem.statTab)
                                )
                            },
                            onLongClick = if (destination.selected && destination.mainNavItem == MainNavigation.Balance) {
                                {
                                    navigation.slideFromBottom(WalletSwitchSheet)
                                    stat(
                                        page = StatPage.Main,
                                        event = StatEvent.Open(StatPage.SwitchWallet)
                                    )
                                }
                            } else null,
                            enabled = destination.enabled,
                            colors = HsNavigationBarItemDefaults.colors(
                                selectedIconColor = ComposeAppTheme.colors.orange,
                                unselectedIconColor = ComposeAppTheme.colors.grey,
                                indicatorColor = ComposeAppTheme.colors.transparent,
                                selectedTextColor = ComposeAppTheme.colors.orange,
                                unselectedTextColor = ComposeAppTheme.colors.grey,
                            ),
                            icon = {
                                BadgedIcon(destination.badge) {
                                    Icon(
                                        painter = painterResource(destination.mainNavItem.iconRes),
                                        contentDescription = stringResource(destination.mainNavItem.titleRes)
                                    )
                                }
                            },
                        )
                    }
                }
            }
        }
    ) { paddingValues ->
        // The tabs end at the bottom bar. Its height counts as consumed, so that neither the
        // system bar padding nor the keyboard padding inside a tab is added to it.
        val barPadding = PaddingValues(bottom = paddingValues.calculateBottomPadding())
        Column(
            modifier = Modifier
                .padding(barPadding)
                .consumeWindowInsets(barPadding)
        ) {
            // Each tab finds its scroll positions again when it comes back.
            val tabStates = rememberSaveableStateHolder()
            Crossfade(
                targetState = uiState.selectedTabItem,
                // snapTabSwitch arrives in the same UiState emission as the tab itself, so a
                // locked-time switch (lock fallback, widget deeplink) can never start animating
                // before the lock state reaches this composition. isLocked stays as
                // belt-and-braces: snapping while locked is always safe.
                animationSpec = if (uiState.snapTabSwitch || isLocked) snap() else tween()
            ) { navItem ->
                tabStates.SaveableStateProvider(navItem) {
                    when (navItem) {
                        MainNavigation.Market -> MarketScreen(navigation)
                        MainNavigation.Balance -> BalanceScreen(navigation)
                        MainNavigation.Swap -> SwapScreen(
                            navigation = navigation,
                            parentScreenContentKey = parentScreenContentKey,
                            onClickClose = null,
                            closeAfterSwap = false,
                            autofocus = false
                        )

                        MainNavigation.Settings -> SettingsScreen(navigation)
                    }
                }
            }
        }
    }

    // Held while locked: the notes page needs the wallet, so opening it would bring up the
    // keypad over a Market tab that is being browsed locked.
    if (uiState.showWhatsNew && !isLocked) {
        LaunchedEffect(Unit) {
            // isLocked above is the value of the last composition. Locked since then: leave
            // the offer pending, this effect starts again after the unlock.
            if (App.pinComponent.isLocked) return@LaunchedEffect
            // The offer may have waited while another page covered this one: the notes page
            // itself, when the offer was repeated with it open, or Settings, where the notes
            // can be read too.
            if (viewModel.isWhatsNewUnseen()) {
                navigation.slideFromBottom(
                    ReleaseNotesPage(ReleaseNotesPage.Input(true))
                )
            }
            viewModel.whatsNewShown()
        }
    }

    if (uiState.showDonationPage) {
        LaunchedEffect(Unit) {
            navigation.slideFromBottom(WhyDonatePage)
            viewModel.donationShown()
        }
    }

    if (uiState.showRateAppDialog) {
        val context = LocalContext.current
        RateApp(
            onRateClick = {
                RateAppManager.openPlayMarket(context)
                viewModel.closeRateDialog()
            },
            onCancelClick = { viewModel.closeRateDialog() }
        )
    }

    if (uiState.wcSupportState != null) {
        when (val wcSupportState = uiState.wcSupportState) {
            SupportState.NotSupportedDueToNoActiveAccount -> {
                navigation.slideFromBottom(WCErrorNoAccountSheet)
            }

            is SupportState.NotSupported -> {
                navigation.slideFromBottom(
                    WCAccountTypeNotSupportedSheet(WCAccountTypeNotSupportedSheet.Input(wcSupportState.accountTypeDescription))
                )
            }

            else -> {}
        }
        viewModel.wcSupportStateHandled()
    }

    uiState.deeplinkPage?.let { deepLinkPage ->
        LaunchedEffect(Unit) {
            delay(500)
            navigation.slideFromRight(deepLinkPage.screen)
            viewModel.deeplinkPageHandled()
        }
    }

    if (uiState.showChangeWalletWarning) {
        val view = LocalView.current
        LaunchedEffect(Unit) {
            HudHelper.showErrorMessage(view, R.string.Hud_Text_ChangeWallet)
            viewModel.changeWalletWarningShown()
        }
    }

    uiState.openSend?.let { openSend ->
        navigation.slideFromRight(
            SendTokenSelectPage(SendTokenSelectPage.Input(
                openSend.blockchainTypes,
                openSend.tokenTypes,
                openSend.address,
                openSend.amount,
                openSend.memo,
            ))
        )
        viewModel.onSendOpened()
    }

    LifecycleEventEffect(event = Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
        mainActivityViewModel.reEmitPendingWcEventIfNeeded()
    }
}

@Composable
private fun BadgedIcon(
    badge: MainModule.BadgeType?,
    icon: @Composable BoxScope.() -> Unit,
) {
    when (badge) {
        is MainModule.BadgeType.BadgeNumber ->
            BadgedBox(
                badge = {
                    BadgeText(
                        text = badge.number.toString(),
                    )
                },
                content = icon
            )

        MainModule.BadgeType.BadgeDot ->
            BadgedBox(
                badge = {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .offset(x = 7.dp, y = (-9).dp)
                            .background(
                                ComposeAppTheme.colors.lucian,
                                shape = RoundedCornerShape(4.dp)
                            )
                    ) { }
                },
                content = icon
            )

        else -> {
            Box {
                icon()
            }
        }
    }
}
