package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.layout.Column
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import kotlinx.coroutines.delay

// A code that was never paid makes the SDK rescan from an older checkpoint, which takes minutes.
@Composable
internal fun SlowCheckHint(step: RedeemStep) {
    var slow by remember { mutableStateOf(false) }
    LaunchedEffect(step == RedeemStep.Checking) {
        slow = false
        if (step == RedeemStep.Checking) {
            delay(SLOW_CHECK_MS)
            slow = true
        }
    }
    if (slow) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            VSpacer(8.dp)
            Text(
                text = stringResource(R.string.PrepaidLinkRedeem_SlowHint),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
                textAlign = TextAlign.Center,
            )
        }
    }
}

private const val SLOW_CHECK_MS = 60_000L
