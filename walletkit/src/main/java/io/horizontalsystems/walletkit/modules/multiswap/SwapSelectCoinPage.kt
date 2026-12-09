package io.horizontalsystems.walletkit.modules.multiswap

import androidx.compose.runtime.Composable
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.modules.nav3.LocalResultEventBus
import io.horizontalsystems.marketkit.models.Token
import kotlinx.serialization.Serializable

@Serializable
data class SwapSelectCoinPage(val input: Input) : HSPage() {
    @Composable
    override fun GetContent(navigation: HSNavigation) {
        SwapSelectCoinScreen(navigation, input)
    }

    @Serializable
    data class Input(
        val token: Token?,
        val title: String,
        val allowExternalReceive: Boolean = false,
        val excludeToken: Boolean = false,
        /** Whether the list starts with the Popular Tokens suggested for [token]. */
        val showPopular: Boolean = true,
        /** Closes with a cross instead of the back arrow. */
        val closeIcon: Boolean = false,
    )

}

@Composable
private fun SwapSelectCoinScreen(
    navigation: HSNavigation,
    input: SwapSelectCoinPage.Input,
    viewModel: SwapSelectCoinViewModel = viewModel(
        factory = SwapSelectCoinViewModel.Factory(
            input.token,
            input.allowExternalReceive,
            input.excludeToken,
            input.showPopular,
        )
    ),
) {
    val resultEventBus = LocalResultEventBus.current
    val uiState = viewModel.uiState

    SelectSwapCoinDialogScreen(
        title = input.title,
        uiState = uiState,
        onSearchTextChanged = viewModel::setQuery,
        onClose = navigation::removeLastOrNull,
        backIcon = if (input.closeIcon) R.drawable.close_24 else null,
        onRecordRecent = { viewModel.onRecentTokenSelected(it.token) }
    ) {
        resultEventBus.sendResult(it.token)
        navigation.removeLastOrNull()
    }
}
