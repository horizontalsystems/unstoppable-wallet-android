package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.utils.ModuleField
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.qrscanner.QRScannerActivity
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/** Creating and redeeming prepaid links, and the links this wallet created. */
@Serializable
data object PrepaidLinksPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        // Null until the first read, so an empty list never flashes before the records load.
        var records by remember { mutableStateOf<List<PrepaidLinkRecord>?>(null) }
        val version by PrepaidLinkStore.instance.version.collectAsState()
        val canCreate = remember { App.walletManager.activeWallets.any(::canFundPrepaidLinks) }
        LaunchedEffect(version) {
            records = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.all() }
        }
        LaunchedEffect(Unit) { PrepaidLinkChainCheck.watchAll(PrepaidLinkStore.instance) }

        // A copied code opens at once; otherwise the scanner, which also offers Paste, takes one.
        val view = LocalView.current
        val context = LocalContext.current
        val openRedeem: (String) -> Unit = { link ->
            PrepaidLinkRedeemRequests.submit(link, openFromMain = false)
            navigation.slideFromRight(PrepaidLinkRedeemPage)
        }
        val scanLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            val link = result.data?.getStringExtra(ModuleField.SCAN_ADDRESS)?.let(PrepaidLinkDetector::normalize)
            when {
                result.resultCode != Activity.RESULT_OK -> Unit
                link == null -> HudHelper.showErrorMessage(view, R.string.PrepaidLinks_InvalidCode)
                else -> openRedeem(link)
            }
        }
        // A code the user just copied from one of their own links is not opened from the clipboard.
        val onRedeem = {
            val copied = TextHelper.getCopiedText()?.let(PrepaidLinkDetector::normalize)
                ?.takeIf { !isOwnLink(it, records.orEmpty()) }
            if (copied != null) openRedeem(copied) else scanLauncher.launch(QRScannerActivity.getScanQrIntent(context, true))
        }

        val scope = rememberCoroutineScope()
        val archive = PrepaidLinkRowAction(R.drawable.box_24, stringResource(R.string.PrepaidLinks_Archive)) {
            scope.launch { setArchived(it.id, true) }
        }
        PrepaidLinksScreen(
            records = records?.filter { !it.archived },
            archive = archive,
            menuItems = listOf(
                MenuItem(
                    title = TranslatableString.ResString(R.string.PrepaidLinks_Help),
                    icon = R.drawable.info_24,
                    testTag = TestTags.PREPAID_LINKS_HELP,
                    onClick = { navigation.slideFromRight(PrepaidLinksHelpPage) },
                ),
                MenuItem(
                    title = TranslatableString.ResString(R.string.PrepaidLinks_Archived),
                    icon = R.drawable.box_24,
                    testTag = TestTags.PREPAID_LINKS_ARCHIVE,
                    onClick = { navigation.slideFromRight(PrepaidLinkArchivePage) },
                ),
            ),
            onCreate = { navigation.slideFromRight(PrepaidLinkCreatePage) }.takeIf { canCreate },
            onRedeem = onRedeem,
            onOpen = { navigation.slideFromRight(PrepaidLinkSharePage(it.id)) },
            onBack = navigation::removeLastOrNull,
        )
    }
}

@Composable
private fun PrepaidLinksScreen(
    records: List<PrepaidLinkRecord>?,
    archive: PrepaidLinkRowAction,
    menuItems: List<MenuItem>,
    onCreate: (() -> Unit)?,
    onRedeem: () -> Unit,
    onOpen: (PrepaidLinkRecord) -> Unit,
    onBack: () -> Unit,
) {
    HSScaffold(title = stringResource(R.string.PrepaidLinks_Title), menuItems = menuItems, onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            VSpacer(16.dp)
            Row(modifier = Modifier.padding(horizontal = 16.dp)) {
                if (onCreate != null) {
                    HSButton(
                        modifier = Modifier
                            .weight(1f)
                            .testTag(TestTags.PREPAID_LINKS_CREATE),
                        title = stringResource(R.string.PrepaidLinks_Create),
                        onClick = onCreate,
                    )
                    HSpacer(12.dp)
                }
                HSButton(
                    modifier = Modifier
                        .weight(1f)
                        .testTag(TestTags.PREPAID_LINKS_REDEEM),
                    variant = ButtonVariant.Secondary,
                    style = ButtonStyle.Solid,
                    title = stringResource(R.string.PrepaidLinks_Redeem),
                    onClick = onRedeem,
                )
            }
            VSpacer(32.dp)
            Text(
                text = stringResource(R.string.PrepaidLinks_YourLinks),
                style = ComposeAppTheme.typography.subheadSB,
                color = ComposeAppTheme.colors.grey,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            )
            when {
                records == null -> Unit
                records.isEmpty() -> Text(
                    text = stringResource(R.string.PrepaidLinks_Empty),
                    modifier = Modifier.padding(horizontal = 16.dp),
                    style = ComposeAppTheme.typography.subhead,
                    color = ComposeAppTheme.colors.grey,
                )
                else -> SwipeablePrepaidLinkList(records, archive, onOpen)
            }
            VSpacer(32.dp)
        }
    }
}

private fun isOwnLink(link: String, records: List<PrepaidLinkRecord>): Boolean {
    val secret = PrepaidLinkBuilder.secretOf(link) ?: return false
    return records.any { PrepaidLinkBuilder.secretOf(it.link)?.contentEquals(secret) == true }
}
