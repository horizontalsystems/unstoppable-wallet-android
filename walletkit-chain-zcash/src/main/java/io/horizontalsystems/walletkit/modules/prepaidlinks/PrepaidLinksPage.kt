package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.utils.ModuleField
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.qrscanner.QRScannerActivity
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeSpace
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
        var receipts by remember { mutableStateOf<List<PrepaidLinkReceipt>?>(null) }
        var unreadable by remember { mutableStateOf(false) }
        var tab by rememberSaveable { mutableStateOf(PrepaidLinksTab.Created) }
        val version by PrepaidLinkStore.instance.version.collectAsState()
        val canCreate = remember { App.walletManager.activeWallets.any(::canFundPrepaidLinks) }
        LaunchedEffect(version) {
            records = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.visibleLinks() }
            receipts = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.visibleReceipts() }
            unreadable = withContext(Dispatchers.IO) { PrepaidLinkStore.instance.hasUnreadableLinks() }
        }
        LaunchedEffect(Unit) { PrepaidLinkChainCheck.watchAll(PrepaidLinkStore.instance) }

        // The scanner takes a code by camera, or by its Paste button; the clipboard is never read unasked.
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
        val onRedeem = { scanLauncher.launch(QRScannerActivity.getScanQrIntent(context, true)) }

        val scope = rememberCoroutineScope()
        val archive = PrepaidLinkRowAction(R.drawable.box_24, stringResource(R.string.PrepaidLinks_Archive)) {
            scope.launch { setArchived(it.id, true) }
        }
        PrepaidLinksScreen(
            tab = tab,
            onSelectTab = { tab = it },
            records = records?.filter { !it.archived },
            unreadable = unreadable,
            receipts = receipts,
            onOpenReceipt = { navigation.slideFromRight(PrepaidLinkReceiptPage(it.id)) },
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

internal enum class PrepaidLinksTab(@param:StringRes val title: Int) {
    Created(R.string.PrepaidLinks_TabCreated),
    Received(R.string.PrepaidLinks_TabReceived),
}

@Composable
private fun PrepaidLinksScreen(
    tab: PrepaidLinksTab,
    onSelectTab: (PrepaidLinksTab) -> Unit,
    records: List<PrepaidLinkRecord>?,
    unreadable: Boolean,
    receipts: List<PrepaidLinkReceipt>?,
    onOpenReceipt: (PrepaidLinkReceipt) -> Unit,
    archive: PrepaidLinkRowAction,
    menuItems: List<MenuItem>,
    onCreate: (() -> Unit)?,
    onRedeem: () -> Unit,
    onOpen: (PrepaidLinkRecord) -> Unit,
    onBack: () -> Unit,
) {
    HSScaffold(
        title = stringResource(R.string.PrepaidLinks_Title),
        menuItems = menuItems,
        onBack = onBack,
        bottomBar = { PrepaidLinksButtons(onCreate, onRedeem) },
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HSTabsFolder(
                tabs = PrepaidLinksTab.entries.map {
                    HSFolderTab(title = stringResource(it.title), modifier = Modifier.testTag(TestTags.prepaidLinksTab(it.name)))
                },
                selectedIndex = tab.ordinal,
                onSelect = { onSelectTab(PrepaidLinksTab.entries[it]) },
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeAppTheme.colors.lawrence)
                    .verticalScroll(rememberScrollState()),
            ) {
                VSpacer(12.dp)
                when (tab) {
                    PrepaidLinksTab.Created -> when {
                        unreadable -> {
                            EmptyText(R.string.PrepaidLinks_Unreadable)
                            VSpacer(12.dp)
                            records?.let { GroupedPrepaidLinks(it, archive, onOpen) }
                        }
                        records == null -> Unit
                        records.isEmpty() -> EmptyText(R.string.PrepaidLinks_Empty)
                        else -> GroupedPrepaidLinks(records, archive, onOpen)
                    }
                    PrepaidLinksTab.Received -> when {
                        receipts == null -> Unit
                        receipts.isEmpty() -> EmptyText(R.string.PrepaidLinks_ReceivedEmpty)
                        else -> PrepaidLinkReceiptList(receipts, onOpenReceipt)
                    }
                }
                BottomBarShadeSpace()
            }
        }
    }
}

@Composable
private fun PrepaidLinksButtons(onCreate: (() -> Unit)?, onRedeem: () -> Unit) {
    ButtonsGroupWithShade {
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
    }
}

@Composable
private fun GroupedPrepaidLinks(records: List<PrepaidLinkRecord>, archive: PrepaidLinkRowAction, onOpen: (PrepaidLinkRecord) -> Unit) {
    val groups = records.groupBy(::groupOf)
    PrepaidLinkGroup.entries.filter { it in groups }.forEachIndexed { index, group ->
        if (index > 0) HsDivider(modifier = Modifier.padding(top = 12.dp))
        Text(
            text = stringResource(group.title).uppercase(),
            style = ComposeAppTheme.typography.subheadSB,
            color = ComposeAppTheme.colors.leah,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp),
        )
        val inGroup = groups.getValue(group)
        SwipeablePrepaidLinkList(inGroup, archive, ComposeAppTheme.colors.lawrence, onOpen)
    }
}

@Composable
private fun EmptyText(@StringRes text: Int) {
    Text(
        text = stringResource(text),
        modifier = Modifier.padding(horizontal = 16.dp),
        style = ComposeAppTheme.typography.subhead,
        color = ComposeAppTheme.colors.grey,
    )
}
