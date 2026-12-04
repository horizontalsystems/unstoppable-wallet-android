package io.horizontalsystems.walletkit.modules.balance.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.HSErrorMessage
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.modules.createaccount.CreateAccountSheet
import io.horizontalsystems.walletkit.modules.importwallet.ImportWalletSheet
import io.horizontalsystems.walletkit.modules.manageaccounts.ManageAccountsModule
import io.horizontalsystems.walletkit.modules.nav3.EntryPage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSPreview
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.Section
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftImage
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.ImageType
import io.horizontalsystems.walletkit.uiv3.components.cell.hs

/** The Balance tab once every wallet has been removed. */
@Composable
fun BalanceNoAccount(navigation: HSNavigation) {
    // The Balance tab is part of the entry page's content, so that is where
    // the flow returns once the wallet is added
    val afterWalletAdded = ManageAccountsModule.Input(EntryPage::class, false)

    HSScaffold(
        title = stringResource(R.string.Wallet_Title)
    ) {
        NoWalletsMessage(
            onCreateWalletClick = {
                navigation.slideFromBottom(CreateAccountSheet(afterWalletAdded))
                stat(page = StatPage.Balance, event = StatEvent.Open(StatPage.NewWallet))
            },
            onImportWalletClick = {
                navigation.slideFromBottom(ImportWalletSheet(afterWalletAdded))
                stat(page = StatPage.Balance, event = StatEvent.Open(StatPage.ImportWallet))
            },
        )
    }
}

@Composable
private fun NoWalletsMessage(
    onCreateWalletClick: () -> Unit,
    onImportWalletClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        HSErrorMessage(
            icon = painterResource(R.drawable.wallet_add_24),
            subtitle = stringResource(R.string.Balance_NoWallets),
        ) {
            Section {
                AddWalletCell(
                    modifier = Modifier.testTag(TestTags.ONBOARDING_NEW_WALLET),
                    icon = R.drawable.plus_24,
                    title = stringResource(R.string.Welcome_CreateWallet),
                    onClick = onCreateWalletClick,
                )
                BoxBordered(top = true) {
                    AddWalletCell(
                        modifier = Modifier.testTag(TestTags.ONBOARDING_EXISTING_WALLET),
                        icon = R.drawable.arrow_in_24,
                        title = stringResource(R.string.Welcome_ImportWallet),
                        onClick = onImportWalletClick,
                    )
                }
            }
        }
    }
}

@Composable
private fun AddWalletCell(
    icon: Int,
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    CellPrimary(
        modifier = modifier.heightIn(min = 64.dp),
        left = {
            CellLeftImage(
                painter = painterResource(icon),
                type = ImageType.Rectangle,
                size = 24,
                colorFilter = ColorFilter.tint(ComposeAppTheme.colors.grey),
            )
        },
        middle = { CellMiddleInfo(title = title.hs) },
        right = { CellRightNavigation() },
        onClick = onClick,
    )
}

@Preview
@Composable
private fun Preview_NoWalletsMessage() {
    HSPreview {
        NoWalletsMessage(onCreateWalletClick = {}, onImportWalletClick = {})
    }
}
