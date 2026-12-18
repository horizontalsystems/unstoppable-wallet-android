package io.horizontalsystems.walletkit.modules.manageaccount

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.managers.FaqManager
import io.horizontalsystems.walletkit.core.stats.StatEntity
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.backuplocal.BackupLocalPage
import io.horizontalsystems.walletkit.modules.balance.HeaderNote
import io.horizontalsystems.walletkit.modules.manageaccount.ManageAccountModule.BackupItem
import io.horizontalsystems.walletkit.modules.manageaccount.ManageAccountModule.KeyAction
import io.horizontalsystems.walletkit.modules.manageaccount.backupkey.BackupKeyPage
import io.horizontalsystems.walletkit.modules.manageaccount.privatekeys.PrivateKeysPage
import io.horizontalsystems.walletkit.modules.manageaccount.publickeys.PublicKeysPage
import io.horizontalsystems.walletkit.modules.manageaccount.recoveryphrase.RecoveryPhrasePage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.unlinkaccount.UnlinkAccountSheet
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.CellUniversalLawrenceSection
import io.horizontalsystems.walletkit.ui.compose.components.FormsInput
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HeaderText
import io.horizontalsystems.walletkit.ui.compose.components.HsImage
import io.horizontalsystems.walletkit.ui.compose.components.InfoText
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.body_leah
import io.horizontalsystems.walletkit.ui.compose.components.body_lucian
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable

@Serializable
data class ManageAccountPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        // Read once: when the wallet is deleted while the page is open, the view model
        // closes the page; a second lookup here would close one more page under it.
        val account = remember { App.accountManager.account(input.accountId) }
        if (account == null) {
            navigation.removeLastUntil(ManageAccountPage::class, true)
            return
        }

        ManageAccountScreen(navigation, account)
    }

    @Serializable
    data class Input(val accountId: String)
}

@Composable
fun ManageAccountScreen(
    navigation: HSNavigation,
    account: Account,
    viewModel: ManageAccountViewModel = viewModel(factory = ManageAccountModule.Factory(account)),
) {
    val viewState = viewModel.viewState
    LaunchedEffect(viewState.closeScreen) {
        if (viewState.closeScreen) {
            delay(300)
            navigation.removeLastOrNull()
            viewModel.onClose()
        }
    }
    HSScaffold(
        title = viewState.title,
        onBack = { navigation.removeLastOrNull() },
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.ManageAccount_Save),
                onClick = { viewModel.onSave() },
                enabled = viewState.canSave,
                tint = ComposeAppTheme.colors.orange,
                testTag = TestTags.ACCOUNT_SAVE
            )
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
        ) {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                HeaderText(stringResource(id = R.string.ManageAccount_Name))

                FormsInput(
                    modifier = Modifier
                        .padding(horizontal = 16.dp)
                        .testTag(TestTags.ACCOUNT_NAME_INPUT),
                    initial = viewState.title,
                    hint = "",
                    clearModifier = Modifier.testTag(TestTags.ACCOUNT_NAME_CLEAR),
                    onValueChange = {
                        viewModel.onChange(it)

                        stat(
                            page = StatPage.ManageWallet,
                            event = StatEvent.Edit(StatEntity.WalletName)
                        )
                    }
                )

                when (viewState.headerNote) {
                    HeaderNote.NonStandardAccount -> {
                        AlertCard(
                            modifier = Modifier
                                .background(ComposeAppTheme.colors.tyler)
                                .padding(start = 16.dp, end = 16.dp, top = 32.dp)
                                .fillMaxWidth(),
                            format = AlertFormat.Structured,
                            type = AlertType.Critical,
                            text = stringResource(R.string.AccountRecovery_MigrationRequired),
                            onClick = {
                                FaqManager.showFaqPage(
                                    navigation,
                                    FaqManager.faqPathMigrationRequired
                                )
                            }
                        )
                    }

                    HeaderNote.NonRecommendedAccount -> {
                        AlertCard(
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 32.dp),
                            format = AlertFormat.Structured,
                            type = AlertType.Caution,
                            text = stringResource(R.string.AccountRecovery_MigrationRecommended),
                            onClick = {
                                FaqManager.showFaqPage(
                                    navigation,
                                    FaqManager.faqPathMigrationRecommended
                                )
                            },
                        )
                    }

                    HeaderNote.None -> Unit
                }

                KeyActions(viewState.keyActions, viewModel.account, navigation)

                if (viewState.backupActions.isNotEmpty()) {
                    BackupActions(
                        viewState.backupActions,
                        viewModel.account,
                        navigation
                    )
                }

                VSpacer(32.dp)
                CellUniversalLawrenceSection(
                    listOf {
                        RedActionItem(
                            title = stringResource(id = R.string.ManageAccount_Unlink),
                            icon = painterResource(id = R.drawable.trash_24),
                            modifier = Modifier.testTag(TestTags.ACCOUNT_UNLINK),
                        ) {
                            navigation.slideFromBottom(
                                UnlinkAccountSheet(viewModel.account)
                            )

                            stat(
                                page = StatPage.ManageWallet,
                                event = StatEvent.Open(StatPage.UnlinkWallet)
                            )
                        }
                    })
                VSpacer(32.dp)
            }
        }
    }
}

@Composable
private fun BackupActions(
    backupActions: List<BackupItem>,
    account: Account,
    navigation: HSNavigation
) {
    val actionItems = mutableListOf<@Composable () -> Unit>()
    val infoItems = mutableListOf<@Composable () -> Unit>()

    backupActions.forEach { action ->
        when (action) {
            is BackupItem.ManualBackup -> {
                actionItems.add {
                    BackupActionItem(
                        title = stringResource(id = R.string.ManageAccount_RecoveryPhraseBackup),
                        modifier = Modifier.testTag(TestTags.ACCOUNT_MANUAL_BACKUP),
                        icon = painterResource(id = R.drawable.pen_24),
                        attention = action.showAttention,
                        completed = action.completed,
                        onClick = {
                            navigation.slideFromBottom(
                                BackupKeyPage(account)
                            )

                            stat(
                                page = StatPage.ManageWallet,
                                event = StatEvent.Open(StatPage.ManualBackup)
                            )
                        }
                    )
                }
            }

            is BackupItem.LocalBackup -> {
                actionItems.add {
                    BackupActionItem(
                        title = stringResource(id = R.string.ManageAccount_LocalBackup),
                        modifier = Modifier.testTag(TestTags.ACCOUNT_LOCAL_BACKUP),
                        icon = painterResource(id = R.drawable.folder_24),
                        attention = action.showAttention,
                        onClick = {
                            navigation.slideFromBottom(BackupLocalPage(account))

                            stat(
                                page = StatPage.ManageWallet,
                                event = StatEvent.Open(StatPage.FileBackup)
                            )
                        }
                    )
                }
            }

            is BackupItem.InfoText -> {
                infoItems.add {
                    InfoText(text = stringResource(action.textRes))
                }
            }
        }
    }
    if (actionItems.isNotEmpty()) {
        VSpacer(32.dp)
        CellUniversalLawrenceSection(actionItems)
    }
    infoItems.forEach {
        it.invoke()
    }

}

@Composable
private fun KeyActions(
    keyActions: List<KeyAction>,
    account: Account,
    navigation: HSNavigation
) {
    val actionItems = mutableListOf<@Composable () -> Unit>()

    keyActions.forEach { keyAction ->
        when (keyAction) {
            KeyAction.RecoveryPhrase -> {
                actionItems.add {
                    AccountActionItem(
                        title = stringResource(id = R.string.RecoveryPhrase_Title),
                        icon = painterResource(id = R.drawable.list_24)
                    ) {
                        navigation.slideFromRight(
                            RecoveryPhrasePage(account)
                        )

                        stat(
                            page = StatPage.ManageWallet,
                            event = StatEvent.Open(StatPage.RecoveryPhrase)
                        )
                    }
                }
            }

            KeyAction.PrivateKeys -> {
                actionItems.add {
                    AccountActionItem(
                        title = stringResource(id = R.string.PrivateKeys_Title),
                        icon = painterResource(id = R.drawable.key_24)
                    ) {
                        navigation.slideFromRight(
                            PrivateKeysPage(account)
                        )

                        stat(
                            page = StatPage.ManageWallet,
                            event = StatEvent.Open(StatPage.PrivateKeys)
                        )
                    }
                }
            }

            KeyAction.PublicKeys -> {
                actionItems.add {
                    AccountActionItem(
                        title = stringResource(id = R.string.PublicKeys_Title),
                        icon = painterResource(id = R.drawable.binocular_24)
                    ) {
                        navigation.slideFromRight(
                            PublicKeysPage(account)
                        )

                        stat(
                            page = StatPage.ManageWallet,
                            event = StatEvent.Open(StatPage.PublicKeys)
                        )
                    }
                }
            }
        }
    }

    if (actionItems.isNotEmpty()) {
        VSpacer(32.dp)
        CellUniversalLawrenceSection(actionItems)
    }
}

@Composable
private fun AccountActionItem(
    title: String,
    icon: Painter? = null,
    coinIconUrl: String? = null,
    coinIconPlaceholder: Int? = null,
    attention: Boolean = false,
    badge: String? = null,
    onClick: (() -> Unit)? = null
) {

    RowUniversal(
        onClick = onClick
    ) {
        icon?.let {
            Icon(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .size(24.dp),
                painter = icon,
                contentDescription = null,
                tint = ComposeAppTheme.colors.grey
            )
        }

        if (coinIconUrl != null) {
            HsImage(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .size(20.dp),
                url = coinIconUrl,
                placeholder = coinIconPlaceholder
            )
        }

        body_leah(
            modifier = Modifier.weight(1f),
            text = title,
        )

        if (attention) {
            Icon(
                modifier = Modifier.padding(horizontal = 16.dp).size(20.dp),
                painter = painterResource(id = R.drawable.warning_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.lucian
            )
            Spacer(modifier = Modifier.width(6.dp))
        }

        badge?.let {
            val view = LocalView.current

            HSButton(
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                modifier = Modifier.padding(horizontal = 16.dp),
                title = it,
                onClick = {
                    TextHelper.copyText(it)
                    HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)
                }
            )
        }

        onClick?.let {
            Icon(
                modifier = Modifier.size(20.dp),
                painter = painterResource(id = R.drawable.arrow_b_right_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.grey
            )
            HSpacer(16.dp)
        }
    }
}

@Composable
private fun BackupActionItem(
    title: String,
    icon: Painter? = null,
    attention: Boolean = false,
    completed: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {

    RowUniversal(
        modifier = modifier,
        onClick = onClick
    ) {
        icon?.let {
            Icon(
                modifier = Modifier
                    .padding(horizontal = 16.dp)
                    .size(24.dp),
                painter = icon,
                contentDescription = null,
                tint = ComposeAppTheme.colors.grey
            )
        }

        body_leah(
            modifier = Modifier.weight(1f),
            text = title,
        )

        if (attention) {
            Icon(
                modifier = Modifier.padding(horizontal = 16.dp).size(20.dp),
                painter = painterResource(id = R.drawable.warning_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.lucian
            )
            HSpacer(6.dp)
        } else if (completed) {
            Icon(
                modifier = Modifier.padding(horizontal = 16.dp).size(20.dp),
                painter = painterResource(id = R.drawable.check_24),
                contentDescription = null,
                tint = ComposeAppTheme.colors.remus
            )
            HSpacer(6.dp)
        }
    }
}

@Composable
private fun RedActionItem(
    title: String,
    icon: Painter,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {

    RowUniversal(
        modifier = modifier,
        onClick = onClick
    ) {
        Icon(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .size(24.dp),
            painter = icon,
            contentDescription = null,
            tint = ComposeAppTheme.colors.lucian
        )

        body_lucian(
            text = title,
        )
    }
}
