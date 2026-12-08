package io.horizontalsystems.walletkit.modules.createaccount

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.modules.manageaccounts.ManageAccountsModule
import io.horizontalsystems.walletkit.modules.manageaccounts.PassKeyTermsPage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftImage
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.HSString
import io.horizontalsystems.walletkit.uiv3.components.cell.ImageSize
import io.horizontalsystems.walletkit.uiv3.components.cell.ImageType
import io.horizontalsystems.walletkit.uiv3.components.cell.hs

/**
 * The wallet types a new wallet can be, as rows for the caller to frame.
 */
@Composable
internal fun WalletTypes(
    @ImageSize iconSize: Int = 24,
    iconTint: Color? = null,
    onPasskey: () -> Unit,
    onStandard: () -> Unit,
) {
    WalletType(
        icon = painterResource(R.drawable.touchid_24),
        title = stringResource(R.string.CreateNewWallet_Passkey).hs,
        subtitle = stringResource(R.string.CreateNewWallet_Passkey_Description).hs,
        borderTop = false,
        iconSize = iconSize,
        iconTint = iconTint,
        modifier = Modifier.testTag(TestTags.CREATE_TYPE_PASSKEY),
        onClick = onPasskey,
    )
    WalletType(
        icon = painterResource(R.drawable.list_24),
        title = stringResource(R.string.CreateNewWallet_Standard).hs,
        subtitle = stringResource(R.string.CreateNewWallet_Standard_Description).hs,
        borderTop = true,
        iconSize = iconSize,
        iconTint = iconTint,
        modifier = Modifier.testTag(TestTags.CREATE_TYPE_STANDARD),
        onClick = onStandard,
    )
}

/** Opens the passkey wallet page, behind its terms when they are not accepted yet. */
internal fun HSNavigation.openPasskeyWallet(input: ManageAccountsModule.Input) {
    val page = CreateAccountPasskeyPage(input)
    slideFromRight(if (App.localStorage.passkeyTermsAccepted) page else PassKeyTermsPage(page))
}

@Composable
fun WalletType(
    icon: Painter,
    title: HSString,
    subtitle: HSString,
    borderTop: Boolean,
    modifier: Modifier = Modifier,
    @ImageSize iconSize: Int = 24,
    iconTint: Color? = null,
    onClick: () -> Unit
) {
    BoxBordered(top = borderTop) {
        CellPrimary(
            modifier = modifier,
            left = {
                CellLeftImage(
                    painter = icon,
                    type = ImageType.Rectangle,
                    size = iconSize,
                    colorFilter = iconTint?.let { ColorFilter.tint(it) },
                )
            },
            middle = {
                CellMiddleInfo(
                    title = title,
                    subtitle = subtitle,
                )
            },
            right = {
                CellRightNavigation()
            },
            onClick = onClick,
        )
    }
}
