package io.horizontalsystems.walletkit.modules.tonconnect

import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.SnackbarDuration
import io.horizontalsystems.walletkit.chain.ton.TonChainPlugin
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.AppLogger
import io.horizontalsystems.walletkit.core.adapters.TonTransactionRecord
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.stats.StatPage
import io.horizontalsystems.walletkit.helpers.HudHelper
import io.horizontalsystems.walletkit.modules.confirm.ConfirmTransactionScreen
import io.horizontalsystems.walletkit.modules.evmfee.Cautions
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.xtransaction.cells.HeaderCell
import io.horizontalsystems.walletkit.modules.xtransaction.helpers.TransactionInfoHelper
import io.horizontalsystems.walletkit.modules.xtransaction.sections.BurnSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.FeeSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.MintSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.ReceiveCoinSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.SendCoinSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.SwapSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.ton.ContractCallSection
import io.horizontalsystems.walletkit.modules.xtransaction.sections.ton.ContractDeploySection
import io.horizontalsystems.walletkit.ui.compose.components.TextImportantError
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.ui.compose.components.cell.SectionUniversalLawrence
import io.horizontalsystems.marketkit.models.BlockchainType
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay

@Composable
fun TonConnectSendRequestScreen(navigation: HSNavigation) {
    val logger = remember { AppLogger("ton-connect request") }
    val tonConnectManager = TonChainPlugin.tonConnectManager
    val viewModel = viewModel<TonConnectSendRequestViewModel>(initializer = {
        val sendRequestEntity = tonConnectManager.pendingSendRequest.value
        tonConnectManager.onSendRequestHandled()

        TonConnectSendRequestViewModel(
            sendRequestEntity,
            App.accountManager,
            tonConnectManager
        )
    })

    val uiState = viewModel.uiState

    ConfirmationEffect(uiState.confirmation, logger, navigation)

    ConfirmTransactionScreen(
        onClickBack = navigation::removeLastOrNull,
        onClickFeeSettings = null,
        buttonsSlot = {
            if (uiState.error != null || uiState.confirmation == TonConnectSendConfirmation.Unknown) {
                HSButton(
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(R.string.Button_Close),
                    enabled = true,
                    onClick = {
                        navigation.removeLastOrNull()
                    }
                )
            } else {
                var buttonEnabled by remember { mutableStateOf(true) }

                HSButton(
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(R.string.Button_Confirm),
                    enabled = uiState.confirmEnabled && buttonEnabled,
                    onClick = navigation.authorizedAction {
                        if (!buttonEnabled) return@authorizedAction
                        buttonEnabled = false

                        logger.info("click confirm button")
                        viewModel.confirm()
                    }
                )
                VSpacer(16.dp)
                HSButton(
                    variant = ButtonVariant.Secondary,
                    modifier = Modifier.fillMaxWidth(),
                    title = stringResource(R.string.Button_Reject),
                    enabled = uiState.rejectEnabled && buttonEnabled,
                    onClick = {
                        // A request being confirmed may already be sent
                        if (!buttonEnabled) return@HSButton
                        viewModel.reject()
                        navigation.removeLastOrNull()
                    }
                )
            }
        }
    ) {
        uiState.error?.let { error ->
            TextImportantError(
                modifier = Modifier.padding(horizontal = 16.dp),
                text = error.message ?: error.javaClass.simpleName
            )
        }

        if (uiState.confirmation == TonConnectSendConfirmation.Unknown) {
            Cautions(
                listOf(
                    CautionViewItem(
                        title = stringResource(R.string.Send_MaybeSent_Title),
                        text = stringResource(R.string.Send_MaybeSent_Description),
                        type = CautionViewItem.Type.Warning,
                    )
                )
            )
            VSpacer(16.dp)
        }

        Crossfade(uiState.tonTransactionRecord) { record ->
            if (record != null) {
                val transactionInfoHelper = remember {
                    TransactionInfoHelper()
                }

                Column {
                    record.actions.forEachIndexed { index, action ->
                        if (index != 0) {
                            VSpacer(12.dp)
                        }
                        TonConnectRequestActionSection(
                            action = action,
                            transactionInfoHelper = transactionInfoHelper,
                            navigation = navigation
                        )
                    }
                    VSpacer(12.dp)

                    FeeSection(
                        transactionInfoHelper = transactionInfoHelper,
                        fee = record.fee,
                        navigation = navigation
                    )
                }
            }
        }
    }
}

/** Reports the confirmation and closes the page once it is over, also when the user returns to it later. */
@Composable
private fun ConfirmationEffect(
    confirmation: TonConnectSendConfirmation?,
    logger: AppLogger,
    navigation: HSNavigation,
) {
    val view = LocalView.current

    LaunchedEffect(confirmation) {
        when (confirmation) {
            // Unknown: the page stays open and says it, so that the user reads it
            null, TonConnectSendConfirmation.Unknown -> Unit

            TonConnectSendConfirmation.Sending -> {
                val snackbar = HudHelper.showInProcessMessage(
                    view,
                    R.string.Send_Sending,
                    SnackbarDuration.INDEFINITE
                )
                try {
                    awaitCancellation()
                } finally {
                    snackbar?.dismiss()
                }
            }

            TonConnectSendConfirmation.Sent -> {
                logger.info("success")
                HudHelper.showSuccessMessage(view, R.string.Hud_Text_Done)
                delay(1200)
                navigation.removeLastOrNull()
            }

            is TonConnectSendConfirmation.Failed -> {
                val error = confirmation.error
                logger.warning("failed", error)
                HudHelper.showErrorMessage(view, error.message ?: error.javaClass.simpleName)
                navigation.removeLastOrNull()
            }
        }
    }
}

@Composable
fun TonConnectRequestActionSection(
    action: TonTransactionRecord.Action,
    transactionInfoHelper: TransactionInfoHelper,
    navigation: HSNavigation,
) {
    when (val actionType = action.type) {
        is TonTransactionRecord.Action.Type.Burn -> {
            BurnSection(
                transactionValue = actionType.value,
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation
            )
        }

        is TonTransactionRecord.Action.Type.ContractCall -> {
            ContractCallSection(
                navigation = navigation,
                operation = actionType.operation,
                address = actionType.address,
                transactionValue = actionType.value,
                transactionInfoHelper = transactionInfoHelper,
                blockchainType = BlockchainType.Ton
            )
        }

        is TonTransactionRecord.Action.Type.ContractDeploy -> {
            ContractDeploySection(
                interfaces = actionType.interfaces
            )
        }

        is TonTransactionRecord.Action.Type.Mint -> {
            MintSection(
                transactionValue = actionType.value,
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation
            )
        }

        is TonTransactionRecord.Action.Type.Receive -> {
            ReceiveCoinSection(
                transactionValue = actionType.value,
                address = actionType.from,
                comment = actionType.comment,
                statPage = StatPage.TonConnect,
                navigation = navigation,
                transactionInfoHelper = transactionInfoHelper,
                blockchainType = BlockchainType.Ton
            )
        }

        is TonTransactionRecord.Action.Type.Send -> {
            SendCoinSection(
                transactionValue = actionType.value,
                address = actionType.to,
                comment = actionType.comment,
                sentToSelf = actionType.sentToSelf,
                statPage = StatPage.TonConnect,
                navigation = navigation,
                transactionInfoHelper = transactionInfoHelper,
                blockchainType = BlockchainType.Ton
            )
        }

        is TonTransactionRecord.Action.Type.Swap -> {
            SwapSection(
                transactionInfoHelper = transactionInfoHelper,
                navigation = navigation,
                transactionValueIn = actionType.valueIn,
                transactionValueOut = actionType.valueOut
            )
        }

        is TonTransactionRecord.Action.Type.Unsupported -> {
            SectionUniversalLawrence {
                HeaderCell(
                    title = stringResource(R.string.Send_Confirmation_Action),
                    value = actionType.type,
                    painter = null
                )
            }
        }
    }
}
