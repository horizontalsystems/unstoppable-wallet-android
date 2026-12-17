package io.horizontalsystems.walletkit.modules.manageaccount.evmaddress

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.managers.FaqManager
import io.horizontalsystems.walletkit.core.stats.StatEntity
import io.horizontalsystems.walletkit.core.stats.StatEvent
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.core.stats.stat
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.manageaccount.ui.ActionButton
import io.horizontalsystems.walletkit.modules.manageaccount.ui.HidableContent
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeSpace
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.serialization.Serializable

@Serializable
data class AddressPage(val input: Input) : HSPage(screenshotEnabled = false, requireAuthorization = true) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        AddressScreen(navigation, input.address, input.type)
    }

    @Serializable
    data class Input(val address: String, val type: Type)

    @Serializable
    enum class Type {
        Evm, Tron, ZcashViewingKey
    }
}

@Composable
private fun AddressScreen(
    navigation: HSNavigation,
    address: String,
    type: AddressPage.Type
) {
    val view = LocalView.current

    val title = when (type) {
        AddressPage.Type.Evm -> stringResource(R.string.PublicKeys_EvmAddress)
        AddressPage.Type.Tron -> stringResource(R.string.PublicKeys_TronAddress)
        AddressPage.Type.ZcashViewingKey -> stringResource(R.string.PublicKeys_ZcashViewingKey)
    }

    val statPage = when (type) {
        AddressPage.Type.Evm -> StatPage.EvmAddress
        AddressPage.Type.Tron -> StatPage.TronAddress
        AddressPage.Type.ZcashViewingKey -> StatPage.ZcashViewingKey
    }

    val statEntity = when (type) {
        AddressPage.Type.Evm -> StatEntity.EvmAddress
        AddressPage.Type.Tron -> StatEntity.TronAddress
        AddressPage.Type.ZcashViewingKey -> StatEntity.ZcashViewingKey
    }

    HSScaffold(
        title = title,
        onBack = { navigation.removeLastOrNull() },
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Info_Title),
                icon = R.drawable.info_24,
                onClick = {
                    FaqManager.showFaqPage(navigation, FaqManager.faqPathPrivateKeys)

                    stat(page = statPage, event = StatEvent.Open(StatPage.Info))
                }
            )
        ),
        bottomBar = {
            ActionButton(R.string.Alert_Copy) {
                TextHelper.copyText(address)
                HudHelper.showSuccessMessage(view, R.string.Hud_Text_Copied)

                stat(page = statPage, event = StatEvent.Copy(statEntity))
            }
        },
    ) {
        Column {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.Top
            ) {
                Spacer(Modifier.height(12.dp))
                HidableContent(address)
                BottomBarShadeSpace()
            }
        }
    }
}