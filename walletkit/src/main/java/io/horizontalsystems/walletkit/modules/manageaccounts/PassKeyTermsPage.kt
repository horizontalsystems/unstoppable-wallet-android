package io.horizontalsystems.walletkit.modules.manageaccounts

import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupShadeSpace
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.designkit.theme.ComposeAppTheme
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.evmfee.ButtonsGroupWithShade
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.nav3.HSPageSerializer
import io.horizontalsystems.walletkit.ui.compose.components.VSpacer
import io.horizontalsystems.walletkit.uiv3.components.BoxBordered
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import io.horizontalsystems.walletkit.uiv3.components.Section
import io.horizontalsystems.walletkit.uiv3.components.cell.CellLeftSelectors
import io.horizontalsystems.walletkit.uiv3.components.cell.CellMiddleInfo
import io.horizontalsystems.walletkit.uiv3.components.cell.CellPrimary
import io.horizontalsystems.walletkit.uiv3.components.cell.hs
import kotlinx.serialization.Serializable

@Serializable
data class PassKeyTermsPage(
    @Serializable(with = HSPageSerializer::class)
    val nextScreen: HSPage
) : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        PasskeyTermsScreen(navigation = navigation, nextScreen = nextScreen)
    }
}

@Composable
fun PasskeyTermsScreen(
    navigation: HSNavigation,
    nextScreen: HSPage,
    viewModel: PasskeyTermsViewModel = viewModel(factory = PasskeyTermsModule.Factory())
) {
    val uiState = viewModel.uiState

    LaunchedEffect(uiState.closeScreen) {
        if (uiState.closeScreen) {
            navigation.removeLastOrNull()
            navigation.slideFromRight(nextScreen)
        }
    }

    HSScaffold(
        title = stringResource(R.string.CreateNewWallet_PasskeyTerms),
        onBack = navigation::removeLastOrNull,
        bottomBar = {
            ButtonsGroupWithShade {
                HSButton(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp),
                    title = stringResource(R.string.Button_UnderstandAndContinue),
                    onClick = { viewModel.onContinueClick() },
                    enabled = viewModel.uiState.buttonEnabled
                )
            }
        },
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
            ) {
                VSpacer(12.dp)

                Section {
                    viewModel.uiState.terms.forEachIndexed { index, item ->
                        PasskeyTermCell(
                            title = stringResource(item.term.title),
                            subtitle = stringResource(item.term.description),
                            checked = item.checked,
                            showBorder = index != 0,
                            onClick = {
                                viewModel.onCheck(item.term)
                            }
                        )
                    }
                }

                ButtonsGroupShadeSpace()
            }
        }
    }
}

@Composable
fun PasskeyTermCell(
    title: String,
    subtitle: String,
    checked: Boolean,
    showBorder: Boolean,
    onClick: () -> Unit
) {
    BoxBordered(top = showBorder) {
        CellPrimary(
            left = {
                CellLeftSelectors(checked)
            },
            middle = {
                CellMiddleInfo(
                    eyebrow = title.hs(ComposeAppTheme.colors.leah),
                    subtitle = subtitle.hs
                )
            },
            onClick = onClick
        )
    }
}
