package io.horizontalsystems.walletkit.modules.balance.token

import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupShadeSpace
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonStyle
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.components.HSInput
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.modules.balance.ui.WheelDatePickerBottomSheet
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.InfoText
import io.horizontalsystems.walletkit.ui.compose.components.TextPreprocessor
import io.horizontalsystems.walletkit.ui.compose.components.captionSB_grey
import io.horizontalsystems.walletkit.ui.compose.components.caption_grey
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import java.time.LocalDate
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data class EnterBirthdayHeightPage(val input: Input) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        EnterBirthdayHeightScreen(
            blockchainType = input.blockchainType,
            account = input.account,
            currentBirthdayHeight = input.currentBirthdayHeight,
            onCloseClick = { navigation.removeLastOrNull() }
        )
    }

    @Serializable
    data class Input(
        val blockchainType: BlockchainType,
        val account: Account,
        val currentBirthdayHeight: Long?
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EnterBirthdayHeightScreen(
    blockchainType: BlockchainType,
    account: Account,
    currentBirthdayHeight: Long?,
    onCloseClick: () -> Unit,
    viewModel: EnterBirthdayHeightViewModel = viewModel(
        factory = EnterBirthdayHeightModule.Factory(blockchainType, account, currentBirthdayHeight)
    )
) {
    val uiState = viewModel.uiState
    val focusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()

    var textState by rememberSaveable("", stateSaver = TextFieldValue.Saver) {
        mutableStateOf(TextFieldValue(""))
    }

    var showDatePicker by remember { mutableStateOf(false) }
    val datePickerSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val coroutineScope = rememberCoroutineScope()

    LaunchedEffect(uiState.closeAfterRescan) {
        if (uiState.closeAfterRescan) {
            viewModel.onRescanHandled()
            onCloseClick()
        }
    }

    LaunchedEffect(uiState.birthdayHeightText) {
        uiState.birthdayHeightText?.let { heightText ->
            textState = TextFieldValue(heightText, TextRange(heightText.length))
        }
    }

    if (showDatePicker) {
        val initialDate = viewModel.getInitialDateForPicker()
        var loading by remember { mutableStateOf(false) }

        WheelDatePickerBottomSheet(
            onDismissRequest = {
                showDatePicker = false
            },
            sheetState = datePickerSheetState,
            loading = loading,
            initialDate = initialDate,
            startDate = uiState.firstBlockDate,
            endDate = LocalDate.now(),
            onConfirm = { day, month, year ->
                coroutineScope.launch {
                    loading = true
                    viewModel.onDateSelected(day, month, year)
                    datePickerSheetState.hide()
                    showDatePicker = false
                }
            }
        )
    }

    HSScaffold(
        title = stringResource(R.string.Restore_BirthdayHeight),
        onBack = onCloseClick,
        bottomBar = {
            ButtonsGroupWithShade {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    title = stringResource(R.string.BirthdayHeight_Rescan),
                    variant = ButtonVariant.Primary,
                    loadingIndicator = uiState.rescanLoading,
                    enabled = uiState.rescanButtonEnabled && !uiState.rescanLoading,
                    onClick = { viewModel.onRescanClick() }
                )
            }
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            InfoText(
                text = stringResource(R.string.BirthdayHeight_Description),
            )

            Spacer(Modifier.height(12.dp))

            BirthdayHeightInputField(
                textState = textState,
                hint = currentBirthdayHeight?.toString() ?: "",
                focusRequester = focusRequester,
                textPreprocessor = object : TextPreprocessor {
                    override fun process(text: String): String {
                        return text.replace("[^0-9]".toRegex(), "")
                    }
                },
                onValueChange = { textFieldValue ->
                    textState = textFieldValue
                    viewModel.setBirthdayHeight(textFieldValue.text)
                },
                onPasteClick = {
                    TextHelper.getCopiedText()?.let { pastedText ->
                        val processed = pastedText.replace("[^0-9]".toRegex(), "")
                        textState = TextFieldValue(processed, TextRange(processed.length))
                        viewModel.setBirthdayHeight(processed)
                    }
                },
                onCalendarClick = {
                    showDatePicker = true
                },
                onDeleteClick = {
                    textState = TextFieldValue("")
                    viewModel.setBirthdayHeight("")
                }
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                caption_grey(text = stringResource(R.string.BirthdayHeight_BlockDate))
                Spacer(Modifier.weight(1f))
                captionSB_grey(text = uiState.blockDateText ?: "")
            }

            ButtonsGroupShadeSpace()
        }
    }
}

@Composable
internal fun BirthdayHeightInputField(
    textState: TextFieldValue,
    hint: String,
    focusRequester: FocusRequester,
    textPreprocessor: TextPreprocessor,
    onValueChange: (TextFieldValue) -> Unit,
    onPasteClick: () -> Unit,
    onCalendarClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    HSInput(
        modifier = Modifier.padding(horizontal = 16.dp),
        value = textState,
        onValueChange = { textFieldValue ->
            val textFieldValueProcessed =
                textFieldValue.copy(text = textPreprocessor.process(textFieldValue.text))
            onValueChange.invoke(textFieldValueProcessed)
        },
        hint = hint,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textFieldModifier = Modifier.focusRequester(focusRequester),
    ) {
        if (textState.text.isNotEmpty()) {
            HSIconButton(
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                icon = painterResource(id = R.drawable.trash_24),
                onClick = {
                    onDeleteClick()
                    focusRequester.requestFocus()
                }
            )
        } else {
            HSIconButton(
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                icon = painterResource(id = R.drawable.date_24),
                onClick = onCalendarClick
            )
            HSButton(
                variant = ButtonVariant.Primary,
                style = ButtonStyle.Solid,
                size = ButtonSize.Small,
                title = stringResource(R.string.Send_Button_Paste),
                onClick = onPasteClick
            )
        }
    }
}
