package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.chain.zcash.toLightWalletEndpoint
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import kotlinx.serialization.Serializable
import io.horizontalsystems.walletkit.chain.zcash.ZnsResolver

@Serializable
data object PrepaidLinkRedeemPage : HSPage() {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val viewModel = viewModel<PrepaidLinkRedeemViewModel>(factory = Factory())
        PrepaidLinkRedeemScreen(navigation, viewModel)
    }

    private class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val wallet = App.walletManager.activeWallets
                .firstOrNull { it.token.blockchainType == BlockchainType.Zcash }
            val adapter = wallet?.let { App.adapterManager.getAdapterForWallet<ZcashAdapter>(it) }

            return PrepaidLinkRedeemViewModel(
                context = App.instance,
                link = PrepaidLinkRedeemRequests.take(),
                adapter = adapter,
                endpoint = App.zcashEndpointManager.currentEndpoint.toLightWalletEndpoint(),
                isTorEnabled = App.localStorage.torEnabled,
                znsResolver = ZnsResolver(),
            ) as T
        }
    }
}
