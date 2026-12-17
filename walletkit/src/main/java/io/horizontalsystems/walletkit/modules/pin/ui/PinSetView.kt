package io.horizontalsystems.walletkit.modules.pin.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.pin.PinModule
import io.horizontalsystems.walletkit.modules.pin.set.PinSetModule
import io.horizontalsystems.walletkit.modules.pin.set.PinSetViewModel
import io.horizontalsystems.walletkit.ui.compose.animations.CrossSlide

@Composable
fun PinSet(
    title: String,
    description: String,
    dismissWithSuccess: () -> Unit,
    onBackPress: () -> Unit,
    modifier: Modifier = Modifier,
    forDuress: Boolean = false,
    viewModel: PinSetViewModel = viewModel(factory = PinSetModule.Factory(forDuress))
) {
    if (viewModel.uiState.finished) {
        dismissWithSuccess.invoke()
        viewModel.finished()
    }

    val uiState = viewModel.uiState

    PinScreen(
        modifier = modifier,
        onBack = onBackPress,
        topBlock = {
            CrossSlide(
                targetState = uiState.stage,
                modifier = Modifier.weight(1f),
                reverseAnimation = uiState.reverseSlideAnimation
            ) { stage ->
                // Both stages are drawn while one slides out and the other slides in. A stage
                // is left only with all its digits entered, and the state already describes the
                // stage that follows, so the leaving one keeps its full row of dots.
                val enteredCount = if (stage == uiState.stage) uiState.enteredCount else PinModule.PIN_COUNT
                when (stage) {
                    PinSetModule.SetStage.Enter -> {
                        PinTopBlock(
                            title = title,
                            description = description,
                            error = uiState.error,
                            enteredCount = enteredCount,
                        )
                    }

                    PinSetModule.SetStage.Confirm -> {
                        PinTopBlock(
                            title = stringResource(R.string.PinSet_ConfirmInfo),
                            enteredCount = enteredCount,
                        )
                    }
                }
            }
        },
        numpad = {
            PinNumpad(
                onNumberClick = { number -> viewModel.onKeyClick(number) },
                onDeleteClick = { viewModel.onDelete() },
                deleteEnabled = uiState.enteredCount > 0,
            )
        },
    )
}
