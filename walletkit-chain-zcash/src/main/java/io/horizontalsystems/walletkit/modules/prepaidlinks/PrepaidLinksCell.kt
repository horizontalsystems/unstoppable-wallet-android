package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs

/** The ZEC balance screen's way into prepaid links. */
@Composable
internal fun PrepaidLinksCell(navigation: HSNavigation) {
    BoxBordered(bottom = true) {
        CellPrimary(
            modifier = Modifier.testTag(TestTags.PREPAID_LINKS_CELL),
            middle = {
                CellMiddleInfo(eyebrow = stringResource(R.string.PrepaidLinks_Title).hs)
            },
            right = {
                CellRightNavigation(
                    subtitle = stringResource(R.string.PrepaidLinks_CellSubtitle).hs(color = ComposeAppTheme.colors.leah),
                )
            },
            backgroundColor = ComposeAppTheme.colors.lawrence,
            onClick = { navigation.slideFromRight(PrepaidLinksPage) },
        )
    }
}
