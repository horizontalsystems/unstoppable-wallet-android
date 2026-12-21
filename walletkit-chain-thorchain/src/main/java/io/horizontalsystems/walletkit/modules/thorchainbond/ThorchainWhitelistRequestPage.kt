package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.coin.overview.ui.Loading
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.send.SendConfirmationScreen
import io.horizontalsystems.walletkit.modules.send.rememberConfirmationData
import io.horizontalsystems.walletkit.ui.compose.components.ListErrorView
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.controls.AvailableBalanceRow
import io.horizontalsystems.walletkit.uiv3.components.controls.TokenAmountInput
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/**
 * The bond the user intends to make with a node, sent to its operator as a whitelist request;
 * [ThorchainWhitelistRequestConfirmPage] follows.
 */
@Serializable
data class ThorchainWhitelistRequestPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<ThorchainWhitelistRequestViewModel>(
            factory = ThorchainBondModule.RequestFactory(input)
        )
        ThorchainWhitelistRequestScreen(navigation, viewModel, input)
    }

    @Serializable
    data class Input(
        val wallet: Wallet,
        val nodeAddress: String,
        /** Whether the node list is under the node's page; decides where the flow closes to. */
        val fromList: Boolean = true,
    )
}

@Composable
private fun ThorchainWhitelistRequestScreen(
    navigation: HSNavigation,
    viewModel: ThorchainWhitelistRequestViewModel,
    input: ThorchainWhitelistRequestPage.Input,
) {
    val uiState = viewModel.uiState
    val token = viewModel.wallet.token
    val focusManager = LocalFocusManager.current

    HSScaffold(
        title = stringResource(R.string.Thorchain_Bond_Request_Title),
        onBack = navigation::removeLastOrNull,
        bottomBar = if (uiState.viewState == ViewState.Success) {
            {
                ButtonsGroupVertical {
                    HSButton(
                        modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_WHITELIST_REQUEST_NEXT),
                        title = requestButtonTitle(uiState, token),
                        enabled = uiState.canProceed,
                        onClick = {
                            focusManager.clearFocus()
                            navigation.slideFromRight(ThorchainWhitelistRequestConfirmPage(input))
                        }
                    )
                }
            }
        } else {
            null
        },
    ) {
        when (uiState.viewState) {
            ViewState.Loading -> Loading()

            is ViewState.Error -> ListErrorView(
                errorText = stringResource(R.string.Thorchain_Bond_Node_Error),
                onClick = { viewModel.load(refresh = true) },
            )

            ViewState.Success -> Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                RequestAmountInput(
                    uiState = uiState,
                    token = token,
                    onAmount = viewModel::onEnterAmount,
                    onFiatAmount = viewModel::onEnterFiatAmount,
                    onPercent = viewModel::onEnterAmountPercentage,
                )
                RequestNotes(uiState, token, viewModel::onClickMinimum)
                VSpacer(32.dp)
            }
        }
    }
}

private fun formatted(token: Token, amount: BigDecimal): String =
    App.numberFormatter.formatCoinFull(amount, token.coin.code, token.decimals)

// what stands between the user and the next step, or "Next"
@Composable
private fun requestButtonTitle(uiState: ThorchainWhitelistRequestUiState, token: Token): String {
    val minBond = uiState.minBond

    return when {
        uiState.error == WhitelistRequestError.InsufficientBalance -> stringResource(R.string.Swap_ErrorInsufficientBalance)
        uiState.error == WhitelistRequestError.BelowMinimum && minBond != null ->
            stringResource(R.string.Thorchain_Bond_Request_Minimum, formatted(token, minBond))

        uiState.amount == null || uiState.amount.signum() == 0 -> stringResource(R.string.Send_EnterAmount)
        else -> stringResource(R.string.Button_Next)
    }
}

// the bond the user intends to make, in RUNE or fiat
@Composable
private fun RequestAmountInput(
    uiState: ThorchainWhitelistRequestUiState,
    token: Token,
    onAmount: (BigDecimal?) -> Unit,
    onFiatAmount: (BigDecimal?) -> Unit,
    onPercent: (Int) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Column {
        TextBlock(text = stringResource(R.string.Thorchain_Bond_Request_Description, uiState.nodeName))
        AvailableBalanceRow(
            balanceToken = token,
            availableBalance = uiState.availableBalance,
            showPlaceholder = true,
            onPercentClick = {
                focusManager.clearFocus()
                onPercent(it)
            },
            onClearClick = { onAmount(null) },
            showClear = uiState.amount != null,
            percentTestTag = TestTags::thorchainWhitelistRequestPercent,
            clearTestTag = TestTags.THORCHAIN_WHITELIST_REQUEST_CLEAR,
        )
        TokenAmountInput(
            token = token,
            amount = uiState.amount,
            fiatAmount = uiState.fiatAmount,
            fiatAmountInputEnabled = uiState.fiatAmountInputEnabled,
            currency = uiState.currency,
            focusRequester = focusRequester,
            onValueChange = onAmount,
            onFiatValueChange = onFiatAmount,
            amountExceedsBalance = false,
            onTokenClick = null,
            amountInputModifier = Modifier.testTag(TestTags.THORCHAIN_WHITELIST_REQUEST_AMOUNT_INPUT),
        )
    }
}

// the node's minimum, what is wrong with the amount, and what the request costs
@Composable
private fun RequestNotes(uiState: ThorchainWhitelistRequestUiState, token: Token, onClickMinimum: () -> Unit) {
    val focusManager = LocalFocusManager.current
    val minBond = uiState.minBond?.let { formatted(token, it) }

    Column {
        minBond?.let {
            BoxBordered(bottom = true) {
                CellPrimary(
                    middle = {
                        CellMiddleInfo(eyebrow = stringResource(R.string.Thorchain_Bond_Node_MinBond).hs)
                    },
                    right = {
                        CellRightInfo(title = it.hs)
                    },
                    modifier = Modifier.testTag(TestTags.THORCHAIN_WHITELIST_REQUEST_MIN_BOND),
                    backgroundColor = ComposeAppTheme.colors.lawrence,
                    // the minimum is what most requests ask for
                    onClick = {
                        focusManager.clearFocus()
                        onClickMinimum()
                    },
                )
            }
        }
        requestErrorText(uiState.error, token.decimals)?.let {
            AlertCard(
                modifier = Modifier
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp)
                    .testTag(TestTags.THORCHAIN_WHITELIST_REQUEST_ERROR),
                format = AlertFormat.Inline,
                type = AlertType.Critical,
                text = it,
            )
        }
        if (uiState.exceedsBalance && uiState.error == null) {
            AlertCard(
                modifier = Modifier
                    .padding(start = 16.dp, top = 16.dp, end = 16.dp)
                    .testTag(TestTags.THORCHAIN_WHITELIST_REQUEST_WARNING),
                format = AlertFormat.Inline,
                type = AlertType.Caution,
                text = stringResource(R.string.Thorchain_Bond_Request_ExceedsBalance),
            )
        }
        uiState.requestAmount?.let {
            TextBlock(text = stringResource(R.string.Thorchain_Bond_Request_Cost, formatted(token, it)))
        }
    }
}

// The balance and the minimum are told by the button; these need a sentence.
@Composable
private fun requestErrorText(error: WhitelistRequestError?, decimals: Int): String? = when (error) {
    WhitelistRequestError.AlreadyWhitelisted -> stringResource(R.string.Thorchain_Bond_Request_Error_AlreadyWhitelisted)
    WhitelistRequestError.RequestPending -> stringResource(R.string.Thorchain_Bond_Request_Error_Pending)
    WhitelistRequestError.InsufficientBalance -> stringResource(R.string.Thorchain_Bond_Request_Error_Balance)
    WhitelistRequestError.TooPrecise -> stringResource(R.string.Thorchain_Bond_Error_Precision, decimals)
    WhitelistRequestError.BelowMinimum,
    null -> null
}

// the name the request's recipient is shown under
private const val RUNEBOND = "RUNEBond"

/** Confirmation step of [ThorchainWhitelistRequestPage]; shares its view model. */
@Serializable
data class ThorchainWhitelistRequestConfirmPage(val input: ThorchainWhitelistRequestPage.Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = navigation.viewModelForScreen<ThorchainWhitelistRequestViewModel>(
            ThorchainWhitelistRequestPage::class,
            ThorchainBondModule.RequestFactory(input),
        )
        val confirmationData = rememberConfirmationData(navigation) { viewModel.getConfirmationData() }
            ?: return
        val uiState = viewModel.uiState
        val decimals = confirmationData.token.decimals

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
            // the name tells the user whose address the request's RUNE goes to
            address = confirmationData.address?.let { Address(hex = it.hex, domain = RUNEBOND) },
            contact = null,
            fee = confirmationData.fee,
            // shown in full: the memo is the request, and what the operator will read
            memo = confirmationData.memo,
            onClickSend = viewModel::onClickSend,
            // closes the request flow back to the Bonding page, where the request now waits
            sendEntryPointDestId = if (input.fromList) ThorchainBondNodesPage::class else ThorchainBondNodePage::class,
            title = stringResource(R.string.Thorchain_Bond_Request_Confirm),
            sendButtonTitle = stringResource(R.string.Thorchain_Bond_Request_Send),
            sendingButtonTitle = stringResource(R.string.Thorchain_Bond_Request_Sending),
            cautions = uiState.cautions,
            sendEnabled = uiState.sendEnabled,
            onFailureShown = viewModel::onFailureShown,
        )
    }
}
