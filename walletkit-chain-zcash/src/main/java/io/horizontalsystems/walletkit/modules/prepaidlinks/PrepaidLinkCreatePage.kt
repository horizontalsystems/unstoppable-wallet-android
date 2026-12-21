package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.crosspay.CrossPayConfirmationPage
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.multiswap.SwapSelectCoinPage
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeSpace
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object PrepaidLinkCreatePage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<PrepaidLinkCreateViewModel>(factory = Factory())
        val step = viewModel.uiState.step
        LaunchedEffect(step) {
            if (step is PrepaidLinkCreateStep.Funded) {
                navigation.removeLastOrNull()
                // The user just paid for this link here, so the passcode is not asked again.
                navigation.slideFromRight(PrepaidLinkSharePage(step.linkId, skipAuthorization = true))
            }
        }
        val payWithTitle = stringResource(R.string.PrepaidLinkCreate_PayWith)
        val zecToken = viewModel.zecToken
        val openCoinSelect = navigation.slideFromBottomForResult<Token>(
            { SwapSelectCoinPage(SwapSelectCoinPage.Input(zecToken, payWithTitle, closeIcon = true)) },
        ) { viewModel.onSelectPayToken(it) }
        // Leaving the CrossPay screen without paying returns no result; the step then offers to pay.
        val openCoinPayment = navigation.slideFromRightForResult<CrossPayConfirmationPage.Result>(
            { CrossPayConfirmationPage(checkNotNull(viewModel.coinPaymentInput)) },
        ) { viewModel.onCoinPaymentResult(it.success) }
        // The CrossPay screen opens by itself once per link, and by its button after that.
        val scope = rememberCoroutineScope()
        var coinPaymentOpenedFor by rememberSaveable { mutableStateOf<String?>(null) }
        LaunchedEffect(step) {
            if (step is PrepaidLinkCreateStep.PayWithCoin && coinPaymentOpenedFor != step.linkId) {
                coinPaymentOpenedFor = step.linkId
                openCoinPayment()
            }
        }
        PrepaidLinkCreateScreen(
            viewModel = viewModel,
            onBack = { if (step != PrepaidLinkCreateStep.Funding) navigation.removeLastOrNull() },
            onSelectPayCoin = openCoinSelect,
            onPayWithCoin = { scope.launch { if (viewModel.mayReopenCoinPayment()) openCoinPayment() } },
        )
        // Leaving while the funding is sent would hide its outcome.
        BackHandler(enabled = step == PrepaidLinkCreateStep.Funding) {}
    }

    private class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val wallet = App.walletManager.activeWallets.firstOrNull(::canFundPrepaidLinks)
            val adapter = wallet?.let { App.adapterManager.getAdapterForWallet<ZcashAdapter>(it) }
            return PrepaidLinkCreateViewModel(adapter, wallet, PrepaidLinkStore.instance) as T
        }
    }
}

@Composable
private fun PrepaidLinkCreateScreen(
    viewModel: PrepaidLinkCreateViewModel,
    onBack: () -> Unit,
    onSelectPayCoin: () -> Unit,
    onPayWithCoin: () -> Unit,
) {
    val uiState = viewModel.uiState
    val step = uiState.step
    HSScaffold(
        title = stringResource(R.string.PrepaidLinkCreate_Title),
        onBack = onBack,
        bottomBar = {
            ButtonsGroupWithShade {
                PrepaidLinkCreateButtons(
                    uiState = uiState,
                    onContinue = viewModel::onClickContinue,
                    onPay = viewModel::onClickPay,
                    onEdit = viewModel::onClickEdit,
                    onPayWithCoin = onPayWithCoin,
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            VSpacer(16.dp)
            when (step) {
                is PrepaidLinkCreateStep.Confirm -> PrepaidLinkConfirmDetails(step, uiState.message)
                is PrepaidLinkCreateStep.PayWithCoin -> PrepaidLinkCoinPaymentDetails(
                    step,
                    uiState.payCoin.orEmpty(),
                    uiState.message,
                    uiState.orderCheckFailed,
                )
                is PrepaidLinkCreateStep.Failed -> Text(
                    text = stringResource(createErrorText(step.error)),
                    style = ComposeAppTheme.typography.subhead,
                    color = ComposeAppTheme.colors.lucian,
                )
                else -> PrepaidLinkCreateForm(
                    uiState = uiState,
                    enabled = step == PrepaidLinkCreateStep.Form,
                    onAmountChange = viewModel::onAmountChange,
                    onMessageChange = viewModel::onMessageChange,
                    onMax = viewModel::onClickMax,
                    onSwitchUnit = viewModel::onSwitchUnit,
                    onSelectPayCoin = onSelectPayCoin,
                )
            }
            BottomBarShadeSpace()
        }
    }
}

private fun createErrorText(error: PrepaidLinkCreateError): Int = when (error) {
    PrepaidLinkCreateError.NotSynced -> R.string.PrepaidLinkCreate_Error_NotSynced
    PrepaidLinkCreateError.LinkMismatch -> R.string.PrepaidLinkCreate_Error_LinkMismatch
    PrepaidLinkCreateError.NotSent -> R.string.PrepaidLinkCreate_Error_NotSent
    PrepaidLinkCreateError.TransparentRoute -> R.string.PrepaidLinkCreate_Error_TransparentRoute
    PrepaidLinkCreateError.CoinUnsupported -> R.string.PrepaidLinkCreate_Error_CoinUnsupported
    PrepaidLinkCreateError.RouteUnknown -> R.string.PrepaidLinkCreate_Error_RouteUnknown
    PrepaidLinkCreateError.RouteRefused -> R.string.PrepaidLinkCreate_Error_RouteRefused
    PrepaidLinkCreateError.Unknown -> R.string.PrepaidLinkCreate_Error_Unknown
}

/** Only a Zcash wallet of an account that holds its seed can pay a prepaid link. */
internal fun canFundPrepaidLinks(wallet: Wallet): Boolean =
    wallet.token.blockchainType == BlockchainType.Zcash && !wallet.account.isWatchAccount
