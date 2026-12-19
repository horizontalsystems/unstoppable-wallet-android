package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.CircularProgressIndicator
import androidx.compose.material.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSInput
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.TestTags
import io.horizontalsystems.walletkit.uiv3.components.BottomBarShadeSpace
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import java.math.BigDecimal
import kotlinx.coroutines.delay

@Composable
internal fun PrepaidLinkRedeemScreen(navigation: HSNavigation, viewModel: PrepaidLinkRedeemViewModel) {
    // Leaving would close the link's wallet while the redemption is still being sent.
    val sending = viewModel.uiState.step == RedeemStep.Redeeming
    BackHandler(enabled = sending) {}
    HSScaffold(
        title = stringResource(R.string.PrepaidLinkRedeem_Title),
        onBack = { if (!sending) navigation.removeLastOrNull() },
        bottomBar = {
            ButtonsGroupWithShade {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                ) {
                    val step = viewModel.uiState.step
                    if (step is RedeemStep.Zillions) {
                        ZillionsButtons(step, Modifier.fillMaxWidth())
                    } else {
                        RedeemButton(
                            step = step,
                            rechecking = viewModel.uiState.rechecking,
                            onRedeem = viewModel::onClickRedeem,
                            onCheckAgain = viewModel::onClickCheckAgain,
                            onForward = viewModel::onForward,
                            onDone = navigation::removeLastOrNull,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        ForwardSecondaryButton(step, viewModel::onForward, Modifier.fillMaxWidth())
                    }
                }
            }
        }
    ) {
        RedeemContent(viewModel.uiState, viewModel::onForward)
    }
}

@Composable
private fun RedeemContent(
    uiState: PrepaidLinkRedeemUiState,
    onForward: (ForwardAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val step = uiState.step
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        VSpacer(32.dp)
        amountOf(uiState)?.let {
            Text(
                modifier = Modifier.testTag(TestTags.PREPAID_LINK_REDEEM_AMOUNT),
                text = PrepaidLinkAmounts.format(it),
                style = ComposeAppTheme.typography.headline1,
                color = ComposeAppTheme.colors.leah,
            )
            VSpacer(8.dp)
        }
        uiState.description?.let {
            PrepaidLinkMessage(it)
            VSpacer(8.dp)
        }
        readyOf(step)?.let { ready ->
            Text(
                text = stringResource(R.string.PrepaidLinkRedeem_Fee, PrepaidLinkAmounts.format(ready.fee)),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
            )
        }
        VSpacer(24.dp)
        if (step == RedeemStep.Checking || step == RedeemStep.Redeeming) {
            CircularProgressIndicator(color = ComposeAppTheme.colors.grey)
            VSpacer(16.dp)
        }
        if (step is RedeemStep.Pending) {
            step.confirmations?.let { ConfirmationsBar(it) }
        }
        ForwardSection(step, uiState.nameText, onForward)
        statusText(step)?.let {
            Text(
                modifier = Modifier.testTag(TestTags.PREPAID_LINK_REDEEM_STATUS),
                text = it,
                style = ComposeAppTheme.typography.subhead,
                color = if (step is RedeemStep.Failed) ComposeAppTheme.colors.lucian else ComposeAppTheme.colors.grey,
                textAlign = TextAlign.Center,
            )
        }
        SlowCheckHint(step == RedeemStep.Checking, R.string.PrepaidLinkRedeem_SlowHint)
        BottomBarShadeSpace()
    }
}

private fun readyOf(step: RedeemStep): RedeemStep.Ready? = when (step) {
    is RedeemStep.Ready -> step
    is RedeemStep.ForwardEntry -> step.ready
    is RedeemStep.Resolving -> step.ready
    is RedeemStep.ForwardConfirm -> step.ready
    else -> null
}

@Composable
private fun ForwardSection(step: RedeemStep, nameText: String, onForward: (ForwardAction) -> Unit) {
    when (step) {
        is RedeemStep.ForwardEntry, is RedeemStep.Resolving -> Column {
            HSInput(
                value = nameText,
                onValueChange = { onForward(ForwardAction.NameChange(it)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(TestTags.PREPAID_LINK_REDEEM_NAME),
                hint = stringResource(R.string.PrepaidLinkRedeem_NameHint),
                enabled = step is RedeemStep.ForwardEntry,
            )
            (step as? RedeemStep.ForwardEntry)?.error?.let {
                VSpacer(8.dp)
                Text(
                    text = forwardErrorText(it, nameText),
                    style = ComposeAppTheme.typography.subhead,
                    color = ComposeAppTheme.colors.lucian,
                )
            }
        }

        is RedeemStep.ForwardConfirm -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = stringResource(R.string.PrepaidLinkRedeem_ForwardCheck, step.target.name),
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.grey,
                textAlign = TextAlign.Center,
            )
            VSpacer(16.dp)
            Text(
                modifier = Modifier.testTag(TestTags.PREPAID_LINK_REDEEM_RESOLVED),
                text = step.target.address,
                style = ComposeAppTheme.typography.subhead,
                color = ComposeAppTheme.colors.leah,
                textAlign = TextAlign.Center,
            )
        }

        else -> Unit
    }
}

@Composable
private fun forwardErrorText(error: ForwardError, nameText: String): String = when (error) {
    ForwardError.InvalidName -> stringResource(R.string.PrepaidLinkRedeem_Error_NameInvalid)
    ForwardError.NotFound -> stringResource(R.string.PrepaidLinkRedeem_Error_NameNotFound, nameText.trim())
    ForwardError.NotShielded -> stringResource(R.string.PrepaidLinkRedeem_Error_NameNotShielded, nameText.trim())
    ForwardError.LookupFailed -> stringResource(R.string.PrepaidLinkRedeem_Error_NameLookup)
}

@Composable
private fun ForwardSecondaryButton(step: RedeemStep, onForward: (ForwardAction) -> Unit, modifier: Modifier = Modifier) {
    val (title, action) = when (step) {
        is RedeemStep.Ready -> R.string.PrepaidLinkRedeem_SendToName to ForwardAction.Start
        is RedeemStep.ForwardEntry -> R.string.Button_Back to ForwardAction.Cancel
        is RedeemStep.ForwardConfirm -> R.string.PrepaidLinkRedeem_ChangeName to ForwardAction.Edit
        else -> return
    }
    HSButton(
        modifier = modifier
            .padding(top = 12.dp)
            .testTag(TestTags.PREPAID_LINK_REDEEM_FORWARD),
        variant = ButtonVariant.Secondary,
        style = ButtonStyle.Transparent,
        title = stringResource(title),
        onClick = { onForward(action) },
    )
}

private fun amountOf(uiState: PrepaidLinkRedeemUiState): BigDecimal? = when (val step = uiState.step) {
    is RedeemStep.Ready -> step.redeemable
    is RedeemStep.ForwardEntry -> step.ready.redeemable
    is RedeemStep.Resolving -> step.ready.redeemable
    is RedeemStep.ForwardConfirm -> step.ready.redeemable
    is RedeemStep.Pending -> step.amount
    is RedeemStep.Redeemed -> step.amount
    // The amount written into a link is only what the sender states; the chain's amount is shown.
    else -> null
}

@Composable
private fun statusText(step: RedeemStep): String? = when (step) {
    RedeemStep.Checking -> stringResource(R.string.PrepaidLinkRedeem_Checking)
    RedeemStep.BeingRedeemed -> stringResource(R.string.PrepaidLinkRedeem_BeingRedeemed)
    RedeemStep.Redeeming -> stringResource(R.string.PrepaidLinkRedeem_Redeeming)
    is RedeemStep.Pending -> step.confirmations?.let {
        stringResource(
            R.string.PrepaidLinkRedeem_Confirming,
            it,
            PrepaidLinkConfirmations.REQUIRED,
            PrepaidLinkConfirmations.minutesLeft(it, step.blockSeconds),
        )
    } ?: stringResource(
        R.string.PrepaidLinkRedeem_Pending,
        PrepaidLinkConfirmations.REQUIRED,
        PrepaidLinkConfirmations.minutesLeft(0, step.blockSeconds),
    )
    RedeemStep.Empty -> stringResource(R.string.PrepaidLinkRedeem_Empty)
    is RedeemStep.Redeemed -> step.toName?.let { stringResource(R.string.PrepaidLinkRedeem_SentTo, it) }
        ?: stringResource(R.string.PrepaidLinkRedeem_Redeemed)
    is RedeemStep.Failed -> stringResource(errorText(step.error))
    is RedeemStep.Zillions -> stringResource(R.string.PrepaidLinkRedeem_Zillions)
    is RedeemStep.Ready, is RedeemStep.ForwardEntry,
    is RedeemStep.Resolving, is RedeemStep.ForwardConfirm -> null
}

private fun errorText(error: RedeemError): Int = when (error) {
    RedeemError.InvalidLink -> R.string.PrepaidLinkRedeem_Error_InvalidLink
    RedeemError.Expired -> R.string.PrepaidLinkRedeem_Error_Expired
    RedeemError.WrongNetwork -> R.string.PrepaidLinkRedeem_Error_WrongNetwork
    RedeemError.NoZcashWallet -> R.string.PrepaidLinkRedeem_Error_NoZcashWallet
    RedeemError.NothingToRedeem -> R.string.PrepaidLinkRedeem_Empty
    RedeemError.InUse -> R.string.PrepaidLinkRedeem_Error_InUse
    RedeemError.SyncFailed -> R.string.PrepaidLinkRedeem_Error_SyncFailed
    RedeemError.NotSubmitted -> R.string.PrepaidLinkRedeem_Error_NotSubmitted
    RedeemError.Unknown -> R.string.PrepaidLinkRedeem_Error_Unknown
}

// Errors a second check cannot change.
/** Whether [step] is an outcome a second check cannot change, so the screen offers only Done. */
internal fun isFinal(step: RedeemStep) = step is RedeemStep.Redeemed || step == RedeemStep.Empty ||
    (step is RedeemStep.Failed && step.error in finalErrors)

private val finalErrors = setOf(
    RedeemError.InvalidLink,
    RedeemError.Expired,
    RedeemError.WrongNetwork,
    RedeemError.NoZcashWallet,
    RedeemError.NothingToRedeem,
)

@Composable
private fun RedeemButton(
    step: RedeemStep,
    rechecking: Boolean,
    onRedeem: () -> Unit,
    onCheckAgain: () -> Unit,
    onForward: (ForwardAction) -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // The step changes only after the redeem coroutine starts, so a second tap in the same frame
    // would start a second redemption; the latch closes in the tap frame and reopens on a failure.
    var redeeming by remember { mutableStateOf(false) }
    LaunchedEffect(step) {
        if (step is RedeemStep.Failed) redeeming = false
    }

    when {
        step is RedeemStep.ForwardEntry || step is RedeemStep.Resolving -> HSButton(
            modifier = modifier.testTag(TestTags.PREPAID_LINK_REDEEM_LOOKUP),
            title = stringResource(R.string.PrepaidLinkRedeem_LookUp),
            loadingIndicator = step is RedeemStep.Resolving,
            enabled = step is RedeemStep.ForwardEntry,
            onClick = { onForward(ForwardAction.LookUp) },
        )

        step is RedeemStep.ForwardConfirm -> HSButton(
            modifier = modifier.testTag(TestTags.PREPAID_LINK_REDEEM_SEND_TO_NAME),
            title = stringResource(R.string.PrepaidLinkRedeem_SendTo, step.target.name),
            enabled = !redeeming,
            onClick = {
                redeeming = true
                onForward(ForwardAction.Confirm)
            },
        )

        step is RedeemStep.Ready || step == RedeemStep.Redeeming -> HSButton(
            modifier = modifier.testTag(TestTags.PREPAID_LINK_REDEEM_TO_WALLET),
            title = stringResource(R.string.PrepaidLinkRedeem_ToWallet),
            loadingIndicator = step == RedeemStep.Redeeming,
            enabled = step is RedeemStep.Ready && !redeeming,
            onClick = {
                redeeming = true
                onRedeem()
            },
        )

        isFinal(step) -> HSButton(
            modifier = modifier.testTag(TestTags.PREPAID_LINK_REDEEM_DONE),
            title = stringResource(R.string.Button_Done),
            onClick = onDone,
        )

        else -> HSButton(
            modifier = modifier.testTag(TestTags.PREPAID_LINK_REDEEM_CHECK_AGAIN),
            title = stringResource(R.string.PrepaidLinkRedeem_CheckAgain),
            enabled = step != RedeemStep.Checking && !rechecking,
            loadingIndicator = rechecking,
            onClick = onCheckAgain,
        )
    }
}
