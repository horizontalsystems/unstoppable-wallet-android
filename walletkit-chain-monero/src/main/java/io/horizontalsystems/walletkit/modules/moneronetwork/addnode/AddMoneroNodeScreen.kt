package io.horizontalsystems.walletkit.modules.moneronetwork.addnode

import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupShadeSpace
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.Caution
import io.horizontalsystems.walletkit.entities.DataState
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import io.horizontalsystems.walletkit.ui.compose.components.FormsInput
import io.horizontalsystems.walletkit.ui.compose.components.FormsInputStateWarning
import io.horizontalsystems.walletkit.ui.compose.components.HeaderText
import io.horizontalsystems.walletkit.ui.compose.components.MenuItem
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold

@Composable
fun AddMoneroNodeScreen(
    navigation: HSNavigation
) {
    val viewModel = viewModel<AddMoneroNodeViewModel>(factory = AddMoneroNodeModule.Factory())
    if (viewModel.uiState.closeScreen) {
        navigation.removeLastOrNull()
        viewModel.onScreenClose()
    }

    HSScaffold(
        title = stringResource(R.string.AddMoneroNode_AddNode),
        menuItems = listOf(
            MenuItem(
                title = TranslatableString.ResString(R.string.Button_Close),
                icon = R.drawable.close_24,
                onClick = { navigation.removeLastOrNull() }
            )
        )
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {

                Spacer(modifier = Modifier.height(12.dp))

                HeaderText(stringResource(id = R.string.AddMoneroNode_NodeUrl))
                FormsInput(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    qrScannerEnabled = true,
                    onValueChange = viewModel::onEnterRpcUrl,
                    hint = "https://node.com:port",
                    state = getState(viewModel.uiState.urlCaution)
                )
                Spacer(modifier = Modifier.height(24.dp))

                HeaderText(stringResource(id = R.string.AddMoneroNode_Username))
                FormsInput(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onValueChange = viewModel::onEnterUsername,
                    hint = ""
                )

                Spacer(modifier = Modifier.height(24.dp))

                HeaderText(stringResource(id = R.string.AddMoneroNode_Pasword))
                FormsInput(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    onValueChange = viewModel::onEnterPassword,
                    hint = ""
                )
                ButtonsGroupShadeSpace()
            }

            ButtonsGroupWithShade {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    title = stringResource(R.string.Button_Add),
                    onClick = { viewModel.onAddClick() },
                )
            }
        }
    }
}

private fun getState(caution: Caution?) = when (caution?.type) {
    Caution.Type.Error -> DataState.Error(Exception(caution.text))
    Caution.Type.Warning -> DataState.Error(FormsInputStateWarning(caution.text))
    null -> null
}
