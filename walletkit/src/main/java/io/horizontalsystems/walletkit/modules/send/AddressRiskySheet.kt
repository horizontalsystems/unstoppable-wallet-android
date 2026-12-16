package io.horizontalsystems.walletkit.modules.send

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.LocalResultEventBus
import io.horizontalsystems.walletkit.ui.extensions.HSBottomSheet
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetBody
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetHeaderV3
import io.horizontalsystems.walletkit.uiv3.components.bottomsheet.BottomSheetTextBlock
import kotlinx.serialization.Serializable
import io.horizontalsystems.designkit.R as DesignR

/**
 * The warning before funds go to a recipient the Phishing Check flagged. Changing the address
 * closes the sheet; continuing leaves it for the caller, which decides what stays on the stack
 * under the confirmation.
 */
@Serializable
data object AddressRiskySheet : HSBottomSheet() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val resultEventBus = LocalResultEventBus.current

        BottomSheetBody(
            buttons = {
                HSButton(
                    title = stringResource(R.string.Send_PhishingAddress_ChangeAddress),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.ADDRESS_RISKY_CHANGE),
                    variant = ButtonVariant.Secondary,
                    onClick = {
                        resultEventBus.sendResult(Result(canContinue = false))
                        navigation.removeLastOrNull()
                    }
                )
                HSButton(
                    title = stringResource(R.string.Button_ContinueAnyway),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(TestTags.ADDRESS_RISKY_CONTINUE),
                    variant = ButtonVariant.Secondary,
                    style = ButtonStyle.Transparent,
                    onClick = {
                        resultEventBus.sendResult(Result(canContinue = true))
                    }
                )
            },
            content = {
                BottomSheetHeaderV3(
                    image72 = painterResource(DesignR.drawable.warning_filled_24),
                    imageTint = ComposeAppTheme.colors.lucian,
                    title = stringResource(R.string.Send_PhishingAddress_Title)
                )
                BottomSheetTextBlock(stringResource(R.string.Send_PhishingAddress_Description))
            },
        )
    }

    /** [canContinue] is false when the user chose to change the address instead. */
    data class Result(val canContinue: Boolean)
}
