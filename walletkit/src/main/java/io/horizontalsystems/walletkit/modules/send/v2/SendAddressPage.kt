package io.horizontalsystems.walletkit.modules.send.v2

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.modules.enteraddress.AddressOwner
import io.horizontalsystems.walletkit.modules.enteraddress.EnterAddressScreen
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.nav3.LocalResultEventBus
import kotlinx.serialization.Serializable

/**
 * Recipient entry for [SendV2Page] and the CrossPay tab; returns the validated address as
 * [Result]. [paidByProvider]: a swap provider pays the recipient, not this wallet (CrossPay),
 * so an address no provider is known to pay is refused.
 */
@Serializable
data class SendAddressPage(
    val token: Token,
    val address: String? = null,
    val paidByProvider: Boolean = false,
) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val resultEventBus = LocalResultEventBus.current

        EnterAddressScreen(
            navigation = navigation,
            token = token,
            title = stringResource(R.string.Send_EnterAddress),
            buttonTitle = stringResource(R.string.Button_Apply),
            allowNull = false,
            initialAddress = address,
            paidByProvider = paidByProvider,
            backIcon = R.drawable.close_24
        ) { result, risky, owner ->
            result?.let {
                resultEventBus.sendResult(Result(it, risky, owner))
                navigation.removeLastOrNull()
            }
        }
    }

    data class Result(val address: Address, val risky: Boolean, val owner: AddressOwner?)
}
