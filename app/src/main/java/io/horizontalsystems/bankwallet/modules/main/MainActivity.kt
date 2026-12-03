package io.horizontalsystems.bankwallet.modules.main

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Modifier
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.BaseActivity
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.BroadcastPermission
import io.horizontalsystems.walletkit.modules.nav3.EntryPage
import io.horizontalsystems.walletkit.modules.nav3.Nav3
import io.horizontalsystems.walletkit.uiv3.exposeTestTags

class MainActivity : BaseActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        if (!App.localStorage.mainShowedOnce) {
            // The welcome screen opens on the splash screen's own picture and
            // animates from there. The system's exit animation would fade and
            // shift between the two, so the splash is taken away at once.
            splashScreen.setOnExitAnimationListener { it.remove() }
        }
        super.onCreate(savedInstanceState)
        readBroadcastPermission(intent)

        setContent {
            ComposeAppTheme {
                Box(Modifier.exposeTestTags(), propagateMinConstraints = true) {
                    Nav3(EntryPage)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // A recreation reads getIntent() in onCreate, so it must be the latest launch's
        setIntent(intent)
        readBroadcastPermission(intent)
    }

    // E2E UI tests pass it as a launch argument (an intent extra) when a flow sends real tokens
    @Suppress("DEPRECATION")
    private fun readBroadcastPermission(intent: Intent?) {
        BroadcastPermission.readLaunchArgument(intent?.extras?.get(BroadcastPermission.LAUNCH_ARGUMENT))
    }
}
