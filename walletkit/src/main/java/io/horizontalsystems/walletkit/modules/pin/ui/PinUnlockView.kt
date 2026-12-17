package io.horizontalsystems.walletkit.modules.pin.ui

import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.pin.unlock.PinUnlockModule
import io.horizontalsystems.walletkit.modules.pin.unlock.PinUnlockViewModel

@Composable
fun PinUnlock(isLocked: Boolean, modifier: Modifier = Modifier) {
    val viewModel = viewModel<PinUnlockViewModel>(factory = PinUnlockModule.Factory())
    val uiState = viewModel.uiState

    var showBiometricPrompt by remember { mutableStateOf(false) }
    var showBiometricDisabledAlert by remember { mutableStateOf(false) }
    LaunchedEffect(isLocked, uiState.biometricEnabled, uiState.inputState) {
        if (isLocked && uiState.biometricEnabled && uiState.inputState is PinUnlockModule.InputState.Enabled) {
            showBiometricPrompt = true
        }
    }

    // The entry of a finished unlock is cleared when the keypad leaves the screen, not at the
    // unlock: it is still drawn while it fades out, and has to keep its dots filled until then.
    // When the app locks again before the fade has ended, the keypad never leaves, so the
    // entry is cleared as it comes back.
    LaunchedEffect(isLocked) {
        if (isLocked && viewModel.uiState.unlocked) {
            viewModel.unlocked()
        }
    }
    DisposableEffect(Unit) {
        onDispose {
            if (viewModel.uiState.unlocked) {
                viewModel.unlocked()
            }
        }
    }

    if (showBiometricPrompt) {
        BiometricPromptDialog(
            onSuccess = {
                viewModel.onBiometricsUnlock()
                showBiometricPrompt = false
            },
            onError = { errorCode ->
                if (errorCode == BiometricPrompt.ERROR_LOCKOUT) {
                    showBiometricDisabledAlert = true
                }
                showBiometricPrompt = false
            }
        )
    }

    if (showBiometricDisabledAlert) {
        BiometricDisabledDialog {
            showBiometricDisabledAlert = false
        }
    }

    PinUnlockScreen(
        viewModel = viewModel,
        // The keypad stays drawn while it fades out after the unlock; a tap on it then must
        // not start the next passcode entry or open the biometric prompt.
        inputEnabled = isLocked,
        onBiometricClick = { if (isLocked) showBiometricPrompt = true },
        modifier = modifier,
    )
}

@Composable
private fun PinUnlockScreen(
    viewModel: PinUnlockViewModel,
    inputEnabled: Boolean,
    onBiometricClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val uiState = viewModel.uiState

    PinScreen(
        modifier = modifier,
        onBack = null,
        topBlock = {
            PinTopBlock(
                modifier = Modifier.weight(1f),
                title = stringResource(R.string.Unlock_EnterPasscode),
                enteredCount = uiState.enteredCount,
                showShakeAnimation = uiState.showShakeAnimation,
                inputState = uiState.inputState,
                onShakeAnimationFinish = { viewModel.onShakeAnimationFinish() },
            )
        },
        numpad = {
            PinNumpad(
                onNumberClick = { number -> if (inputEnabled) viewModel.onKeyClick(number) },
                onDeleteClick = { if (inputEnabled) viewModel.onDelete() },
                showBiometricScanner = uiState.biometricEnabled,
                pinRandomized = viewModel.pinRandomized,
                deleteEnabled = uiState.enteredCount > 0,
                showBiometricPrompt = onBiometricClick,
                inputState = uiState.inputState,
            )
        },
        bottomButton = {
            PinRandomButton(
                pinRandomized = viewModel.pinRandomized,
                enabled = uiState.inputState is PinUnlockModule.InputState.Enabled,
                onClick = { randomized -> viewModel.updatePinRandomized(randomized) },
            )
        },
    )
}
