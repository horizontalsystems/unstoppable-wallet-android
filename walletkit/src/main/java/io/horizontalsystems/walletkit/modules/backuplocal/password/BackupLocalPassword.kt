package io.horizontalsystems.walletkit.modules.backuplocal.password

import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupShadeSpace
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.SnackbarDuration
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.launchSafe
import io.horizontalsystems.walletkit.helpers.HudHelper
import kotlin.coroutines.cancellation.CancellationException
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.ui.compose.components.FormsInput
import io.horizontalsystems.walletkit.ui.compose.components.FormsInputPassword
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.info.TextBlock
import io.horizontalsystems.walletkit.uiv3.components.section.SectionHeaderColored

@Composable
fun LocalBackupPasswordScreen(
    backupType: BackupType,
    onBackClick: () -> Unit,
    onFinish: () -> Unit
) {
    val viewModel = viewModel<BackupLocalPasswordViewModel>(
        factory = BackupLocalPasswordModule.Factory(backupType)
    )

    val view = LocalView.current
    val context = LocalContext.current
    var hidePassphrase by remember { mutableStateOf(true) }
    val uiState = viewModel.uiState

    val backupLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            uri?.let {
                uiState.backupJson?.let { backupJson ->
                    // openOutputStream itself can throw (target deleted, cloud
                    // provider failure) — keep it inside the try.
                    try {
                        (context.contentResolver.openOutputStream(uri) ?: error("Unable to open file")).use { outputStream ->
                            outputStream.bufferedWriter().use { bw ->
                                bw.write(backupJson)
                                bw.flush()

                                HudHelper.showSuccessMessage(
                                    contenView = view,
                                    resId = R.string.LocalBackup_BackupSaved,
                                    duration = SnackbarDuration.SHORT,
                                    icon = R.drawable.arrow_in_24,
                                    iconTint = R.color.white
                                )

                                viewModel.backupFinished()
                            }
                        }
                    } catch (e: Throwable) {
                        HudHelper.showErrorMessage(view, e.message ?: e.javaClass.simpleName)
                    }
                }
            } ?: run {
                viewModel.backupCanceled()
            }
        }

    if (uiState.error != null) {
        Toast.makeText(App.instance, uiState.error, Toast.LENGTH_SHORT).show()
        onFinish()
        viewModel.accountErrorIsShown()
    }

    // One-shot per backup attempt: launching from composition would re-fire on
    // recomposition, and a failed launch never invokes the result callback, so
    // the state must be reset here or the screen stays stuck.
    LaunchedEffect(uiState.backupJson) {
        if (uiState.backupJson != null) {
            try {
                App.pinComponent.keepUnlocked()
                if (!backupLauncher.launchSafe(viewModel.backupFileName, view)) {
                    viewModel.backupCanceled()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Any failure before the picker opens means the result callback
                // will never fire — reset, or the screen stays stuck.
                viewModel.backupCanceled()
            }
        }
    }

    if (uiState.closeScreen) {
        viewModel.closeScreenCalled()
        onFinish()
    }

    HSScaffold(
        title = stringResource(R.string.LocalBackup_ProtectBackup),
        onBack = onBackClick,
        bottomBar = {
            ButtonsGroupWithShade {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    title = stringResource(R.string.Button_Save),
                    loadingIndicator = uiState.showButtonSpinner,
                    enabled = !uiState.showButtonSpinner,
                    onClick = { viewModel.onSaveClick() }
                )
            }
        },
    ) {
        Column {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                TextBlock(text = stringResource(R.string.LocalBackup_ProtectBackupDescription))

                SectionHeaderColored(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = ComposeAppTheme.colors.grey,
                    title = stringResource(R.string.LocalBackup_BackupName)
                )
                FormsInput(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    initial = uiState.backupName,
                    hint = stringResource(R.string.LocalBackup_BackupName),
                    singleLine = true,
                    onValueChange = viewModel::onChangeBackupName
                )

                SectionHeaderColored(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    color = ComposeAppTheme.colors.grey,
                    title = stringResource(R.string.Password)
                )
                FormsInputPassword(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    hint = stringResource(R.string.LocalBackup_AddPassword),
                    state = uiState.passphraseState,
                    onValueChange = viewModel::onChangePassphrase,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    hide = hidePassphrase,
                    onToggleHide = {
                        hidePassphrase = !hidePassphrase
                    }
                )
                VSpacer(16.dp)
                FormsInputPassword(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    hint = stringResource(R.string.LocalBackup_ConfirmPassword),
                    state = uiState.passphraseConfirmState,
                    onValueChange = viewModel::onChangePassphraseConfirmation,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    hide = hidePassphrase,
                    onToggleHide = {
                        hidePassphrase = !hidePassphrase
                    }
                )
                ButtonsGroupShadeSpace()
            }
        }
    }
}