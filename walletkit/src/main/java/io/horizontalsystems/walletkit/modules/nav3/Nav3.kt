package io.horizontalsystems.walletkit.modules.nav3

import android.app.Activity
import android.content.Intent
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.core.util.Consumer
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation3.runtime.NavBackStack
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import io.horizontalsystems.dapp.core.DAppManager
import io.horizontalsystems.dapp.core.HSDAppEvent
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.hideKeyboard
import io.horizontalsystems.walletkit.modules.keystore.KeyStoreActivity
import io.horizontalsystems.walletkit.modules.main.MainActivityViewModel
import io.horizontalsystems.walletkit.modules.main.MainActivityViewModel.Factory
import io.horizontalsystems.walletkit.modules.main.MainModule
import io.horizontalsystems.walletkit.modules.main.MainScreenValidationError
import io.horizontalsystems.walletkit.modules.main.MarketDeepLinks
import io.horizontalsystems.walletkit.modules.pin.ui.PinUnlock
import io.horizontalsystems.walletkit.modules.walletconnect.WCAccountTypeNotSupportedSheet
import io.horizontalsystems.walletkit.modules.walletconnect.WCErrorNoAccountSheet
import io.horizontalsystems.walletkit.modules.walletconnect.WCManager
import io.horizontalsystems.walletkit.modules.walletconnect.request.WCRequestSheet
import io.horizontalsystems.walletkit.modules.walletconnect.session.WCSessionSheet

@Composable
fun Nav3(entryPage: HSPage) {
    val mainActivityViewModel = viewModel<MainActivityViewModel>(factory = Factory())
    val isLocked by App.pinComponent.isLockedFlow.collectAsState()
    val activity = LocalActivity.current

    // Must run before showUnlockFlow is read below. LockGate keeps the keypad away until the
    // main screen reports its tab, which otherwise happens only once MainScreen is composed:
    // the keypad would start hidden and fade in over a wallet tab that is already drawn.
    // Creating the view model here reports the launch tab first, so on a locked start the
    // keypad is there from the first frame. A market deeplink is left to the old order: its
    // tab is switched to Market right after, and the keypad must not show in between.
    remember {
        if (App.pinComponent.isLocked && marketDeepLinkPage(activity?.intent) == null) {
            (activity as? ComponentActivity)?.let { MainModule.viewModel(it) }
        }
    }

    // The keypad covers only screens that need the wallet; the Market tab and its read-only
    // pages stay browsable while locked (see LockGate).
    val showUnlock by App.lockGate.showUnlockFlow.collectAsState()

    // Kept by the view model across rotation; a new process starts a new stack (see there).
    val backStack = remember {
        mainActivityViewModel.navBackStack ?: run {
            // A market widget tap starts right on its page. Pushing it after the first frame
            // would show the main screen first and then slide the page in. IntentEffect
            // switches the tab behind it.
            val pages = listOfNotNull(entryPage, marketDeepLinkPage(activity?.intent))
            NavBackStack<HSPage>(*pages.toTypedArray()).also { mainActivityViewModel.navBackStack = it }
        }
    }

    val hsNavigation = remember { HSNavigation(backStack) }

    HandleNavigateToMain(mainActivityViewModel, hsNavigation)
    IntentEffect(mainActivityViewModel, hsNavigation)
    Validate(mainActivityViewModel)
    HandleWcEvent(mainActivityViewModel, hsNavigation)
    // True from the moment the keypad is asked for until the last frame of its fade out.
    var unlockKeypadDrawn by remember { mutableStateOf(false) }
    ToggleScreenshot(hsNavigation, showUnlock || unlockKeypadDrawn)
    ReportCurrentPageToLockGate(hsNavigation)

    LaunchedEffect(isLocked) {
        if (!isLocked) {
            // Pair with any `wc:` link that arrived while locked, then re-show any WC
            // request/proposal that arrived while locked
            App.wcManager.flushPendingPairing()
            mainActivityViewModel.reEmitPendingWcEventIfNeeded()
        }
    }

    Box {
        val eventBusNavEntryDecorator = rememberResultEventBusNavEntryDecorator<HSPage>()
        val bottomSheetStrategy = remember { BottomSheetSceneStrategy<HSPage>() }
        NavDisplay(
            modifier = Modifier.fillMaxSize(),
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberSharedViewModelStoreNavEntryDecorator(),
                eventBusNavEntryDecorator,
            ),
            backStack = backStack,
            // Guarded pop: NavDisplay's default onBack removes entries without
            // protecting the root, so a racing back event can empty the stack.
            onBack = hsNavigation::removeLastOrNull,
            sceneStrategies = listOf(bottomSheetStrategy),
            entryProvider = { screen ->
                eventBusNavEntryDecorator.setResultKey(screen.resultKey)
                NavEntry(
                    key = screen,
                    contentKey = screen.contentKey(),
                    metadata = screen.getMetadata()
                ) {
                    if (screen.requireAuthorization) {
                        AuthorizedContent(screen, hsNavigation) {
                            screen.GetContent(hsNavigation)
                        }
                    } else {
                        screen.GetContent(hsNavigation)
                    }
                }
            }
        )

        AnimatedVisibility(
            visible = showUnlock,
            enter = fadeIn(),
            exit = fadeOut(tween(PASSCODE_FADE_OUT_MILLIS)),
        ) {
            // The secure flag has to outlive the unlock by the length of the fade out: cleared
            // with the unlock, it would leave the fading keypad on a surface that is capturable
            // again. The effect is disposed with the last frame of the fade.
            DisposableEffect(Unit) {
                unlockKeypadDrawn = true
                onDispose { unlockKeypadDrawn = false }
            }
            PinUnlock(isLocked = showUnlock)
        }
    }

    BackHandler(enabled = showUnlock) {
        if (App.lockGate.unlockRequested) {
            // Keypad was opened for a wallet action from a public screen: back just dismisses it.
            App.lockGate.cancelUnlockRequest()
        } else {
            activity?.moveTaskToBack(true)
        }
    }
}

@Composable
private fun HandleNavigateToMain(
    viewModel: MainActivityViewModel,
    navigation: HSNavigation
) {
    val navigateToMain by viewModel.navigateToMainLiveData.observeAsState()
    LaunchedEffect(navigateToMain) {
        if (navigateToMain != null) {
            navigation.removeLastUntil(EntryPage::class, false)
            viewModel.onNavigatedToMain()
        }
    }
}

@Composable
private fun IntentEffect(viewModel: MainActivityViewModel, navigation: HSNavigation) {
    val activity = LocalActivity.current
    // The launch intent is acted on once, on a fresh start. After process death the activity
    // comes back with the same intent; a pairing or payment link must not run again, and the
    // market page it may have named is already the back stack's initial entry.
    var launchIntentHandled by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (launchIntentHandled) return@LaunchedEffect
        launchIntentHandled = true
        activity?.intent?.let {
            when {
                handleWalletConnectDeepLink(it, navigation) -> {}
                // Its page is already the initial back stack entry (see Nav3).
                handleMarketDeepLink(it, activity, navigation, openPage = false) -> {}
                else -> viewModel.setIntent(it)
            }
        }
    }
    DisposableEffect(activity) {
        val consumer = Consumer<Intent> {
            when {
                handleWalletConnectDeepLink(it, navigation) -> {}
                handleMarketDeepLink(it, activity, navigation, openPage = true) -> {}
                else -> {
                    viewModel.setIntent(it)
                    // The intent is consumed by MainScreen's observer, which only runs while
                    // MainScreen (EntryPage) is composed. If an inner screen (e.g. Receive) is
                    // on top, the deeplink would sit unhandled until the user returns to the
                    // main screen. Pop to the root only for real deeplinks: a plain launcher
                    // tap also delivers a new intent (without data) and must keep the current
                    // screen.
                    if (it.data != null) {
                        navigation.removeLastUntil(EntryPage::class, false)
                    }
                }
            }
        }
        (activity as? ComponentActivity)?.addOnNewIntentListener(consumer)
        onDispose {
            (activity as? ComponentActivity)?.removeOnNewIntentListener(consumer)
        }
    }
}

private fun deeplinkScheme(): String = Translator.getString(R.string.DeeplinkScheme)

// Page a market widget deeplink opens, or null if the intent is not one. Before onboarding has
// finished there is no main screen to put the page over, so the link is ignored.
private fun marketDeepLinkPage(intent: Intent?): HSPage? {
    val uri = intent?.data ?: return null
    if (!App.localStorage.mainShowedOnceFlow.value) return null
    return MarketDeepLinks.page(uri, deeplinkScheme())
}

// Market widget deeplinks are opened here, at the navigation root, rather than through
// MainScreen's deeplink flow: that flow runs only while MainScreen is composed and shows the
// Market tab before sliding the page in. Returns true if the intent was a market deeplink.
//
// The tab behind the page is switched to Market by MainViewModel (activity-scoped, so it can be
// reached before MainScreen is composed) so that going back lands on Market and the page stays
// browsable while locked — a wallet tab underneath would bring up the keypad.
private fun handleMarketDeepLink(
    intent: Intent,
    activity: Activity?,
    navigation: HSNavigation,
    openPage: Boolean,
): Boolean {
    val uri = intent.data ?: return false
    if (!MarketDeepLinks.isMarketDeepLink(uri.toString(), deeplinkScheme())) return false

    val page = marketDeepLinkPage(intent) ?: return true
    (activity as? ComponentActivity)?.let { MainModule.viewModel(it).handleDeepLink(uri) }
    if (openPage) {
        navigation.removeLastUntil(EntryPage::class, false)
        navigation.slideFromRight(page)
    }
    return true
}

// WalletConnect deeplinks are handled here, at the navigation root, so they work no matter which
// inner screen is shown (the deeplink -> handleDeepLink flow in MainScreen only runs while
// MainScreen is composed, so a `wc:` link received on e.g. the WC list page would otherwise be
// ignored). Pairing here is enough — the connect proposal dialog is opened by HandleWcEvent
// regardless of the current destination.
//
// Returns true if the intent was a WalletConnect deeplink and was handled here. When DAppManager
// isn't available yet (e.g. cold start before the relay connects) it returns false so the intent
// falls back to MainScreen's deeplink flow, which waits and routes through the WC list.
private fun handleWalletConnectDeepLink(intent: Intent, navigation: HSNavigation): Boolean {
    val uri = intent.data ?: return false
    val wcUri = App.wcManager.getWalletConnectUri(uri) ?: return false
    if (!DAppManager.isAvailable) return false

    when (val supportState = App.wcManager.getWalletConnectSupportState()) {
        WCManager.SupportState.Supported -> {
            // Held until unlock while the app is locked — see WCManager.pairOrDefer.
            App.wcManager.pairOrDefer(wcUri)
        }

        WCManager.SupportState.NotSupportedDueToNoActiveAccount -> {
            navigation.slideFromBottom(WCErrorNoAccountSheet)
        }

        is WCManager.SupportState.NotSupported -> {
            navigation.slideFromBottom(
                WCAccountTypeNotSupportedSheet(
                    WCAccountTypeNotSupportedSheet.Input(supportState.accountTypeDescription)
                )
            )
        }
    }
    return true
}

@Composable
private fun Validate(viewModel: MainActivityViewModel) {
    val activity = LocalActivity.current
    LifecycleResumeEffect(Unit) {
        try {
            viewModel.validate()
        } catch (_: MainScreenValidationError.NoSystemLock) {
            activity?.let { KeyStoreActivity.startForNoSystemLock(it); it.finish() }
        } catch (_: MainScreenValidationError.KeyInvalidated) {
            activity?.let { KeyStoreActivity.startForInvalidKey(it); it.finish() }
        } catch (_: MainScreenValidationError.UserAuthentication) {
            activity?.let { KeyStoreActivity.startForUserAuthentication(it); it.finish() }
        } catch (_: MainScreenValidationError.KeystoreRuntimeException) {
            Toast.makeText(App.instance, "Issue with Keystore", Toast.LENGTH_SHORT).show()
            activity?.finish()
        }
        onPauseOrDispose {}
    }
}

@Composable
private fun HandleWcEvent(
    viewModel: MainActivityViewModel,
    navigation: HSNavigation
) {
    val view = LocalView.current
    val hudTextConnected = stringResource(R.string.Hud_Text_Connected)
    val wcEvent by viewModel.wcEvent.observeAsState()
    LaunchedEffect(wcEvent) {
        val event = wcEvent ?: return@LaunchedEffect

        // Don't open WC bottom sheets while the app is locked. The event is retained in
        // WCDelegate and re-emitted via reEmitPendingWcEventIfNeeded() once the user unlocks,
        // so the request/proposal isn't lost behind the pin screen.
        val deferWhileLocked = App.pinComponent.isLocked &&
                (event is HSDAppEvent.SessionRequest || event is HSDAppEvent.SessionProposal)
        if (deferWhileLocked) {
            viewModel.onWcEventHandled()
            return@LaunchedEffect
        }

        when (event) {
            is HSDAppEvent.SessionRequest -> {
                // reEmitPendingWcEventIfNeeded() can fire more than once per foreground
                // transition (from both the unlock effect and MainScreen's ON_RESUME), so skip
                // if the request sheet is already shown to avoid stacking duplicates.
                if (navigation.lastOrNull() !is WCRequestSheet) {
                    navigation.slideFromBottom(WCRequestSheet)
                }
            }

            is HSDAppEvent.SessionProposal -> {
                if (navigation.lastOrNull() !is WCSessionSheet) {
                    navigation.slideFromBottom(WCSessionSheet(null))
                }
            }

            is HSDAppEvent.Error -> HudHelper.showErrorMessage(view, event.throwable.message ?: "Error")
            is HSDAppEvent.SessionSettled -> HudHelper.showSuccessMessage(view, hudTextConnected)
            else -> {}
        }
        viewModel.onWcEventHandled()
    }
}

@Composable
private fun ReportCurrentPageToLockGate(navigation: HSNavigation) {
    val currentScreen = navigation.lastOrNull()
    LaunchedEffect(currentScreen) {
        App.lockGate.mainPageOnTop = currentScreen is EntryPage
        App.lockGate.currentPageAccessibleWhileLocked = currentScreen?.accessibleWhileLocked ?: false
    }
}

@Composable
private fun ToggleScreenshot(navigation: HSNavigation, showUnlock: Boolean) {
    val activity = LocalActivity.current
    val currentScreen = navigation.lastOrNull()
    // A page that asks for the passcode first shows the keypad whatever its own
    // screenshotEnabled says. Any such page counts, not only the one on top: a sheet can open
    // over a page whose keypad is still drawn behind it.
    val passcodeShown = navigation.pagesAwaitingAuthorization.isNotEmpty()
    LaunchedEffect(currentScreen, showUnlock, passcodeShown) {
        if (activity != null) {
            activity.currentFocus?.hideKeyboard(activity)
            // The unlock keypad is drawn as an overlay rather than pushed as a page, so it has no
            // screenshotEnabled of its own. Without the lock state here the flag stays however the
            // page underneath left it, and locking over an ordinary screen leaves passcode entry
            // recordable.
            // E2E builds keep screens capturable so failed UI tests leave readable screenshots
            val secure = !App.appConfigProvider.e2eBuild &&
                (showUnlock || passcodeShown || currentScreen?.screenshotEnabled == false)
            if (secure) {
                activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } else {
                activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }
}
