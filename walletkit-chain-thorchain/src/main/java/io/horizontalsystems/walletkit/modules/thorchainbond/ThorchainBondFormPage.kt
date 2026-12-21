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
import io.horizontalsystems.walletkit.core.adapters.ThorchainNode
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.send.v2.SendAddressPage
import io.horizontalsystems.walletkit.serializers.BigDecimalSerializer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.AlertCard
import io.horizontalsystems.walletkit.uiv3.components.AlertFormat
import io.horizontalsystems.walletkit.uiv3.components.AlertType
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.bottombars.ButtonsGroupVertical
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.CellRightNavigation
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import io.horizontalsystems.walletkit.uiv3.components.controls.AvailableBalanceRow
import io.horizontalsystems.walletkit.uiv3.components.controls.TokenAmountInput
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/** Node and amount entry for a bond or an unbond; [ThorchainBondConfirmPage] follows. */
@Serializable
data class ThorchainBondFormPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<ThorchainBondViewModel>(factory = ThorchainBondModule.FormFactory(input))
        ThorchainBondFormScreen(navigation, viewModel, input)
    }

    @Serializable
    data class Input(
        val wallet: Wallet,
        val action: BondAction,
        /** The node to act on; null lets the user enter one (a bond to a new node). */
        val nodeAddress: String? = null,
        /** The amount the form opens with; the user can change it. */
        @Serializable(with = BigDecimalSerializer::class) val amount: BigDecimal? = null,
    )
}

@Composable
private fun ThorchainBondFormScreen(
    navigation: HSNavigation,
    viewModel: ThorchainBondViewModel,
    input: ThorchainBondFormPage.Input,
) {
    val uiState = viewModel.uiState
    val token = viewModel.wallet.token
    val focusManager = LocalFocusManager.current

    val openNodeAddress = navigation.slideFromBottomForResult<SendAddressPage.Result>(
        { SendAddressPage(token, uiState.nodeAddress) }
    ) {
        viewModel.onSelectNode(it.address.hex)
    }

    HSScaffold(
        title = stringResource(
            if (viewModel.action == BondAction.Bond) R.string.Transactions_Bond else R.string.Transactions_Unbond
        ),
        onBack = navigation::removeLastOrNull,
        bottomBar = {
            ButtonsGroupVertical {
                HSButton(
                    modifier = Modifier.fillMaxWidth().testTag(TestTags.THORCHAIN_BOND_FORM_NEXT),
                    title = nextButtonTitle(uiState),
                    loadingIndicator = uiState.nodeLoading,
                    enabled = uiState.canProceed,
                    onClick = {
                        focusManager.clearFocus()
                        navigation.slideFromRight(ThorchainBondConfirmPage(input))
                    }
                )
            }
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
        ) {
            BondAmountInput(
                uiState = uiState,
                token = token,
                onAmount = viewModel::onEnterAmount,
                onFiatAmount = viewModel::onEnterFiatAmount,
                onPercent = viewModel::onEnterAmountPercentage,
            )
            NodeRow(
                nodeAddress = uiState.nodeAddress,
                node = uiState.node,
                onClick = if (uiState.nodeEditable) openNodeAddress else null,
            )
            bondErrorText(uiState.error, token.decimals)?.let {
                AlertCard(
                    modifier = Modifier
                        .padding(start = 16.dp, top = 16.dp, end = 16.dp)
                        .testTag(TestTags.THORCHAIN_BOND_FORM_ERROR),
                    format = AlertFormat.Inline,
                    type = AlertType.Critical,
                    text = it,
                )
            }
        }
    }
}

// what stands between the user and the next step, or "Next"
@Composable
private fun nextButtonTitle(uiState: ThorchainBondUiState): String = when {
    uiState.nodeAddress == null -> stringResource(R.string.Thorchain_Bond_EnterNode)
    uiState.error == BondError.InsufficientBalance || uiState.error == BondError.InsufficientFee ->
        stringResource(R.string.Swap_ErrorInsufficientBalance)

    uiState.amount == null || uiState.amount.signum() == 0 -> stringResource(R.string.Send_EnterAmount)
    else -> stringResource(R.string.Button_Next)
}

// the amount, in RUNE or fiat, with what it can be taken from above it
@Composable
private fun BondAmountInput(
    uiState: ThorchainBondUiState,
    token: Token,
    onAmount: (BigDecimal?) -> Unit,
    onFiatAmount: (BigDecimal?) -> Unit,
    onPercent: (Int) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current

    Column {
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
            percentTestTag = TestTags::thorchainBondFormPercent,
            clearTestTag = TestTags.THORCHAIN_BOND_FORM_CLEAR,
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
            amountExceedsBalance = uiState.error == BondError.InsufficientBalance,
            onTokenClick = null,
            amountInputModifier = Modifier.testTag(TestTags.THORCHAIN_BOND_FORM_AMOUNT_INPUT),
        )
    }
}

@Composable
private fun NodeRow(
    nodeAddress: String?,
    node: ThorchainNode?,
    onClick: (() -> Unit)?,
) {
    BoxBordered(bottom = true) {
        CellPrimary(
            middle = {
                // In full: this is where the RUNE goes, and a shortened address cannot be
                // checked against the one the operator gave.
                CellMiddleInfo(
                    eyebrow = stringResource(R.string.Thorchain_Bond_Node).hs,
                    title = (nodeAddress ?: stringResource(R.string.Thorchain_Bond_EnterNode)).hs,
                )
            },
            right = onClick?.let { { CellRightNavigation() } },
            modifier = Modifier.testTag(TestTags.THORCHAIN_BOND_FORM_NODE),
            backgroundColor = ComposeAppTheme.colors.lawrence,
            onClick = onClick,
        )
    }
    // the same rows, under the same names, as the node's own page
    node?.let {
        InfoRow(R.string.Thorchain_Bond_Node_Status, stringResource(it.status.title), TestTags.THORCHAIN_BOND_FORM_NODE_STATUS)
        InfoRow(
            title = R.string.Thorchain_Bond_Node_OperatorFee,
            value = "${it.operatorFeePercent.stripTrailingZeros().toPlainString()}%",
            valueTestTag = TestTags.THORCHAIN_BOND_FORM_OPERATOR_FEE,
        )
    }
}

// Balance errors are told by the button and the amount field; these need a sentence.
@Composable
private fun bondErrorText(error: BondError?, decimals: Int): String? = when (error) {
    BondError.NotANode -> stringResource(R.string.Thorchain_Bond_Error_NotANode)
    BondError.NodeUnavailable -> stringResource(R.string.Thorchain_Bond_Error_NodeUnavailable)
    BondError.NotWhitelisted -> stringResource(R.string.Thorchain_Bond_Error_NotWhitelisted)
    BondError.NodeReady -> stringResource(R.string.Thorchain_Bond_Error_NodeReady)
    BondError.NodeActive -> stringResource(R.string.Thorchain_Bond_Error_NodeActive)
    BondError.InsufficientFee -> stringResource(R.string.Thorchain_Bond_Error_Fee)
    BondError.TooPrecise -> stringResource(R.string.Thorchain_Bond_Error_Precision, decimals)
    BondError.InsufficientBalance,
    null -> null
}
