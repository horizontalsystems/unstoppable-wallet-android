package io.horizontalsystems.walletkit.ui.compose.components

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.horizontalsystems.designkit.components.ButtonSize
import io.horizontalsystems.designkit.components.ButtonVariant
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.components.HSIconButton
import io.horizontalsystems.designkit.components.HSInput
import io.horizontalsystems.designkit.components.InputState
import io.horizontalsystems.designkit.components.InputType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.utils.ModuleField
import io.horizontalsystems.walletkit.modules.qrscanner.QRScannerActivity
import io.horizontalsystems.walletkit.ui.helpers.TextHelper
import io.horizontalsystems.walletkit.uiv3.TestTags

/**
 * The address input of the Enter Address screen: the text on top, its buttons in a row
 * underneath.
 *
 * @param status shown at the start of the buttons row, for what is known about the
 * entered address.
 */
@Composable
fun FormsInputAddress(
    modifier: Modifier = Modifier,
    value: String,
    hint: String,
    state: InputState = InputState.Default,
    status: (@Composable () -> Unit)? = null,
    textPreprocessor: TextPreprocessor = TextPreprocessorImpl,
    onValueChange: (String) -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    val context = LocalContext.current

    HSInput(
        modifier = modifier,
        value = value,
        onValueChange = { text ->
            onValueChange.invoke(textPreprocessor.process(text))
        },
        type = InputType.Area,
        hint = hint,
        state = state,
        // The frame is as tall empty as it is with an address in it
        minLines = 2,
        textFieldModifier = Modifier.focusRequester(focusRequester),
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .padding(start = 16.dp)
        ) {
            status?.invoke()
        }

        if (value.isNotEmpty()) {
            HSIconButton(
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                icon = painterResource(R.drawable.trash_24),
                modifier = Modifier.testTag(TestTags.ENTER_ADDRESS_CLEAR),
                onClick = {
                    val text = textPreprocessor.process("")
                    onValueChange.invoke(text)
                    focusRequester.requestFocus()
                }
            )
        } else {
            val qrScannerLauncher =
                rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result: ActivityResult ->
                    if (result.resultCode == Activity.RESULT_OK) {
                        val scannedText =
                            result.data?.getStringExtra(ModuleField.SCAN_ADDRESS) ?: ""
                        val textProcessed = textPreprocessor.process(scannedText)
                        onValueChange.invoke(textProcessed)
                    }
                }
            HSIconButton(
                variant = ButtonVariant.Secondary,
                size = ButtonSize.Small,
                icon = painterResource(R.drawable.scan_24),
                modifier = Modifier.testTag(TestTags.ENTER_ADDRESS_SCAN),
                onClick = {
                    qrScannerLauncher.launch(QRScannerActivity.getScanQrIntent(context))
                }
            )
            HSButton(
                modifier = Modifier.testTag(TestTags.ENTER_ADDRESS_PASTE),
                variant = ButtonVariant.Primary,
                size = ButtonSize.Small,
                title = stringResource(id = R.string.Send_Button_Paste),
                onClick = {
                    TextHelper.getCopiedText()?.let { textInClipboard ->
                        val textProcessed = textPreprocessor.process(textInClipboard)
                        onValueChange.invoke(textProcessed)
                    }
                },
            )
        }
    }
}