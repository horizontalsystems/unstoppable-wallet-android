package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSInput
import io.horizontalsystems.designkit.components.InputState
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags

private const val MESSAGE_LINES = 3
private const val ZEC = "ZEC"

@Composable
internal fun PrepaidLinkCreateForm(
    uiState: PrepaidLinkCreateUiState,
    enabled: Boolean,
    onAmountChange: (String) -> Unit,
    onMessageChange: (String) -> Unit,
    onMax: () -> Unit,
    onSwitchUnit: () -> Unit,
    onSelectPayCoin: () -> Unit,
) {
    Column {
        PayWithRow(uiState.payCoin ?: ZEC, enabled, onSelectPayCoin)
        VSpacer(8.dp)
        AmountField(uiState, enabled, onAmountChange, onMax, onSwitchUnit)
        if (uiState.otherUnits.isNotEmpty()) {
            VSpacer(8.dp)
            Text(
                text = uiState.otherUnits.joinToString(" · ", prefix = "\u2248 ") { (value, unit) ->
                    "${value.toPlainString()} ${uiState.unitCodes[unit].orEmpty()}"
                },
                modifier = Modifier.testTag(TestTags.PREPAID_LINK_CREATE_CONVERTED),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
            )
        }
        VSpacer(8.dp)
        HSInput(
            value = uiState.message,
            onValueChange = onMessageChange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(TestTags.PREPAID_LINK_CREATE_MESSAGE),
            hint = stringResource(R.string.PrepaidLinkCreate_MessageHint),
            state = if (uiState.messageFull) InputState.Warning else InputState.Default,
            description = if (uiState.messageFull) stringResource(R.string.PrepaidLinkCreate_MessageFull) else null,
            enabled = enabled,
            maxLines = MESSAGE_LINES,
        )
        VSpacer(16.dp)
        Text(
            text = stringResource(
                R.string.PrepaidLinkCreate_Explanation,
                PrepaidLinkAmounts.format(PrepaidLinkAmounts.REDEEM_FEE_RESERVE),
            ),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
        VSpacer(12.dp)
        Text(
            text = stringResource(R.string.PrepaidLinkCreate_BackupNotice),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.jacob,
        )
    }
}

@Composable
private fun AmountField(
    uiState: PrepaidLinkCreateUiState,
    enabled: Boolean,
    onAmountChange: (String) -> Unit,
    onMax: () -> Unit,
    onSwitchUnit: () -> Unit,
) {
    val amountError = uiState.amountError
    val unitCode = uiState.unitCodes[uiState.amountUnit].orEmpty()
    HSInput(
        value = uiState.amountText,
        onValueChange = onAmountChange,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(TestTags.PREPAID_LINK_CREATE_AMOUNT),
        hint = stringResource(R.string.PrepaidLinkCreate_AmountHint, unitCode),
        state = if (amountError != null) InputState.Error else InputState.Default,
        description = when (amountError) {
            PrepaidLinkAmountError.Invalid -> stringResource(
                R.string.PrepaidLinkCreate_Error_Amount,
                PrepaidLinkAmounts.MIN_AMOUNT.toPlainString(),
            )
            PrepaidLinkAmountError.InsufficientBalance -> stringResource(R.string.PrepaidLinkCreate_Error_Balance)
            null -> uiState.available?.let {
                stringResource(R.string.PrepaidLinkCreate_Available, PrepaidLinkAmounts.format(it))
            }
        },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        // Tapping the available balance fills in the largest amount it pays for.
        descriptionModifier = Modifier
            .testTag(TestTags.PREPAID_LINK_CREATE_MAX)
            .clickable(
                enabled = enabled && uiState.available != null,
                onClickLabel = stringResource(R.string.PrepaidLinkCreate_UseMax),
                onClick = onMax,
            ),
        trailing = {
            HSButton(
                modifier = Modifier.testTag(TestTags.PREPAID_LINK_CREATE_UNIT),
                variant = ButtonVariant.Secondary,
                style = ButtonStyle.Solid,
                size = ButtonSize.Small,
                title = unitCode,
                enabled = enabled && uiState.canSwitchUnit,
                onClick = onSwitchUnit,
            )
        },
    )
}

@Composable
private fun PayWithRow(coin: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp)
            .testTag(TestTags.PREPAID_LINK_CREATE_PAY_WITH),
    ) {
        Text(
            text = stringResource(R.string.PrepaidLinkCreate_PayWith),
            modifier = Modifier.weight(1f),
            style = ComposeAppTheme.typography.body,
            color = ComposeAppTheme.colors.grey,
        )
        Text(text = "$coin \u203A", style = ComposeAppTheme.typography.body, color = ComposeAppTheme.colors.leah)
    }
}

@Composable
internal fun PrepaidLinkConfirmDetails(step: PrepaidLinkCreateStep.Confirm, message: String) {
    Column {
        DetailRow(stringResource(R.string.PrepaidLinkCreate_Confirm_Amount), PrepaidLinkAmounts.format(step.amount))
        DetailRow(stringResource(R.string.PrepaidLinkCreate_Confirm_RedeemFee), PrepaidLinkAmounts.format(step.reserve))
        DetailRow(stringResource(R.string.PrepaidLinkCreate_Confirm_NetworkFee), PrepaidLinkAmounts.format(step.fee))
        DetailRow(
            stringResource(R.string.PrepaidLinkCreate_Confirm_Total),
            PrepaidLinkAmounts.format(step.amount + step.reserve + step.fee),
        )
        message.trim().takeIf { it.isNotEmpty() }?.let {
            VSpacer(16.dp)
            PrepaidLinkMessage(it)
        }
    }
}

@Composable
internal fun DetailRow(title: String, value: String) {
    Row(modifier = Modifier.padding(vertical = 8.dp)) {
        Text(
            text = title,
            modifier = Modifier.weight(1f),
            style = ComposeAppTheme.typography.subhead,
            color = ComposeAppTheme.colors.grey,
        )
        Text(text = value, style = ComposeAppTheme.typography.subhead, color = ComposeAppTheme.colors.leah)
    }
}

@Composable
internal fun PrepaidLinkCreateButtons(
    uiState: PrepaidLinkCreateUiState,
    onContinue: () -> Unit,
    onPay: () -> Unit,
    onEdit: () -> Unit,
    onPayWithCoin: () -> Unit,
) {
    // The step changes only after the coroutine starts, so a second tap in the same frame would
    // pay twice; the latch closes in the tap frame and reopens on a failure.
    var paying by remember { mutableStateOf(false) }
    val step = uiState.step
    LaunchedEffect(step) {
        if (step is PrepaidLinkCreateStep.Failed) paying = false
    }
    Column(modifier = Modifier.padding(horizontal = 16.dp)) {
        when (step) {
            is PrepaidLinkCreateStep.Confirm, PrepaidLinkCreateStep.Funding, is PrepaidLinkCreateStep.Funded -> HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.PREPAID_LINK_CREATE_PAY),
                title = stringResource(R.string.PrepaidLinkCreate_Pay),
                loadingIndicator = step !is PrepaidLinkCreateStep.Confirm,
                enabled = step is PrepaidLinkCreateStep.Confirm && !paying,
                onClick = {
                    paying = true
                    onPay()
                },
            )

            is PrepaidLinkCreateStep.PayWithCoin -> HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.PREPAID_LINK_CREATE_PAY_WITH_COIN),
                title = stringResource(R.string.PrepaidLinkCreate_PayWithCoin, uiState.payCoin.orEmpty()),
                onClick = onPayWithCoin,
            )

            is PrepaidLinkCreateStep.Failed -> HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.PREPAID_LINK_CREATE_BACK),
                title = stringResource(R.string.Button_Back),
                onClick = onEdit,
            )

            else -> HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.PREPAID_LINK_CREATE_CONTINUE),
                title = stringResource(R.string.Button_Continue),
                loadingIndicator = step == PrepaidLinkCreateStep.Preparing,
                enabled = step == PrepaidLinkCreateStep.Form && uiState.amountError == null && uiState.amount != null,
                onClick = onContinue,
            )
        }
        if (step is PrepaidLinkCreateStep.Confirm) {
            HSButton(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .testTag(TestTags.PREPAID_LINK_CREATE_EDIT),
                variant = ButtonVariant.Secondary,
                style = ButtonStyle.Transparent,
                title = stringResource(R.string.PrepaidLinkCreate_Edit),
                onClick = onEdit,
            )
        }
    }
}
