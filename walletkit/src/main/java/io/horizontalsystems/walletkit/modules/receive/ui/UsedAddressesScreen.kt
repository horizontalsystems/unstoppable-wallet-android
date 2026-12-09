package io.horizontalsystems.walletkit.modules.receive.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.UsedAddress
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.ui.compose.components.HSpacer
import io.horizontalsystems.walletkit.ui.compose.components.HsDivider
import io.horizontalsystems.walletkit.ui.compose.components.InfoText
import io.horizontalsystems.walletkit.ui.compose.components.RowUniversal
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.subheadSB_grey
import io.horizontalsystems.walletkit.ui.compose.components.subhead_leah
import io.horizontalsystems.walletkit.ui.helpers.LinkHelper
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.serialization.Serializable
import io.horizontalsystems.designkit.components.HSFolderTab
import io.horizontalsystems.designkit.components.HSTabsFolder
import io.horizontalsystems.designkit.components.HSTabsFolderContent
import io.horizontalsystems.walletkit.uiv3.TestTags
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.fillMaxWidth

@Serializable
data class UsedAddressesParams(
    val coinName: String,
    val usedAddresses: List<UsedAddress>,
    val usedChangeAddresses: List<UsedAddress>
)

enum class UsedAddressTab(@StringRes val titleResId: Int) {
    ReceiveAddress(R.string.Balance_Receive_ReceiveAddresses),
    ChangeAddress(R.string.Balance_Receive_ChangeAddresses);
}

private val UsedAddressTab.testTag: String
    get() = when (this) {
        UsedAddressTab.ReceiveAddress -> TestTags.USED_ADDRESSES_TAB_RECEIVE
        UsedAddressTab.ChangeAddress -> TestTags.USED_ADDRESSES_TAB_CHANGE
    }

@Composable
fun UsedAddressScreen(
    params: UsedAddressesParams,
    onBackPress: () -> Unit
) {
    val tabs = UsedAddressTab.entries
    var selectedTab by remember { mutableStateOf(UsedAddressTab.ReceiveAddress) }

    HSScaffold(
        title = stringResource(R.string.Balance_Receive_UsedAddresses),
        onBack = onBackPress,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(ComposeAppTheme.colors.lawrence)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            InfoText(
                modifier = Modifier.background(ComposeAppTheme.colors.tyler),
                text = stringResource(
                    id = R.string.Balance_Receive_UsedAddressesDescriptoin,
                    params.coinName
                ),
                paddingBottom = 24.dp
            )

            HSTabsFolder(
                tabs = tabs.map {
                    HSFolderTab(stringResource(id = it.titleResId), Modifier.testTag(it.testTag))
                },
                selectedIndex = selectedTab.ordinal,
                onSelect = { selectedTab = tabs[it] },
            )

            HSTabsFolderContent(
                selectedTab = selectedTab,
                modifier = Modifier.fillMaxWidth(),
            ) { tab ->
                when (tab) {
                    UsedAddressTab.ReceiveAddress -> AddressList(params.usedAddresses)

                    UsedAddressTab.ChangeAddress -> AddressList(params.usedChangeAddresses)
                }
            }

            VSpacer(24.dp)
        }
    }
}

@Composable
private fun AddressList(usedAddresses: List<UsedAddress>) {
    Column {
        usedAddresses.forEach { item ->
            TransactionInfoAddressCell(
                index = item.index.plus(1).toString(),
                address = item.address,
                explorerUrl = item.explorerUrl
            )
            HsDivider()
        }
    }
}

@Composable
fun TransactionInfoAddressCell(
    index: String,
    address: String,
    explorerUrl: String
) {
    val view = LocalView.current
    val context = LocalContext.current
    RowUniversal(
        modifier = Modifier.padding(horizontal = 16.dp),
    ) {
        subheadSB_grey(
            modifier = Modifier.width(32.dp),
            textAlign = TextAlign.Center,
            text = index
        )

        HSpacer(16.dp)
        subhead_leah(
            modifier = Modifier.weight(1f),
            text = address,
        )

        HSpacer(16.dp)
        HSIconButton(
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            icon = painterResource(R.drawable.globe_24),
            onClick = { LinkHelper.openLinkInAppBrowser(context, explorerUrl) }
        )

        HSpacer(16.dp)
        HSIconButton(
            variant = ButtonVariant.Secondary,
            size = ButtonSize.Small,
            icon = painterResource(R.drawable.copy_24),
            onClick = {
                TextHelper.copyText(address)
                HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)
            }
        )
    }
}
