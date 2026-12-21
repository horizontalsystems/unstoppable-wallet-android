package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.send.SendConfirmationScreen
import io.horizontalsystems.walletkit.modules.send.rememberConfirmationData
import kotlinx.serialization.Serializable

/** Confirmation step of [ThorchainBondFormPage]; shares its view model. */
@Serializable
data class ThorchainBondConfirmPage(val input: ThorchainBondFormPage.Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.viewModelForScreen<ThorchainBondViewModel>(
            ThorchainBondFormPage::class,
            ThorchainBondModule.FormFactory(input),
        )
        val confirmationData = rememberConfirmationData(navigation) { viewModel.getConfirmationData() }
            ?: return
        val uiState = viewModel.uiState
        val decimals = confirmationData.token.decimals
        val bond = viewModel.action == BondAction.Bond

        SendConfirmationScreen(
            navigation = navigation,
            coinMaxAllowedDecimals = decimals,
            feeCoinMaxAllowedDecimals = decimals,
            rate = uiState.coinRate,
            feeCoinRate = uiState.coinRate,
            sendResult = uiState.sendResult,
            token = confirmationData.token,
            feeCoin = confirmationData.feeCoin,
            amount = confirmationData.amount,
            address = confirmationData.address?.let {
                Address(hex = it.hex, domain = stringResource(R.string.Thorchain_Bond_Node))
            },
            contact = null,
            fee = confirmationData.fee,
            memo = null,
            onClickSend = viewModel::onClickSend,
            // closes the whole bonding flow, back to the token page: that is where the new
            // bonded amount and the transaction show up
            sendEntryPointDestId = ThorchainBondsPage::class,
            title = stringResource(if (bond) R.string.Thorchain_Bond_ConfirmBond else R.string.Thorchain_Bond_ConfirmUnbond),
            sendButtonTitle = stringResource(if (bond) R.string.Transactions_Bond else R.string.Transactions_Unbond),
            sendingButtonTitle = stringResource(if (bond) R.string.Transactions_Status_Bonding else R.string.Transactions_Status_Unbonding),
            cautions = uiState.cautions,
            sendEnabled = uiState.sendEnabled,
            onFailureShown = viewModel::onFailureShown,
        )
    }
}
