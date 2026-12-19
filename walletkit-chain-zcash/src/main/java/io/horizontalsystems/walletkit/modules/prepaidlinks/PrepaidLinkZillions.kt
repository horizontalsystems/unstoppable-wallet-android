package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags

/**
 * Sends a Zillions link to Zillions, which claims it to an address the user gives it, and copies
 * the user's own shielded address for that.
 */
@Composable
internal fun ZillionsButtons(step: RedeemStep.Zillions, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val view = LocalView.current
    Column(modifier = modifier) {
        HSButton(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestTags.PREPAID_LINK_REDEEM_OPEN_ZILLIONS),
            title = stringResource(R.string.PrepaidLinkRedeem_OpenInZillions),
            onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, step.link.toUri()))
                } catch (_: ActivityNotFoundException) {
                    HudHelper.showErrorMessage(view, R.string.PrepaidLinkRedeem_NoBrowser)
                }
            },
        )
        step.ownAddress?.let { address ->
            HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .testTag(TestTags.PREPAID_LINK_REDEEM_COPY_ADDRESS),
                variant = ButtonVariant.Secondary,
                style = ButtonStyle.Transparent,
                title = stringResource(R.string.PrepaidLinkRedeem_CopyMyAddress),
                onClick = {
                    TextHelper.copyText(address)
                    HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)
                },
            )
        }
    }
}
