package io.horizontalsystems.walletkit.modules.prepaidlinks

import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.chain.zcash.ZnsResolver
import io.horizontalsystems.walletkit.chain.zcash.toLightWalletEndpoint
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import kotlinx.serialization.Serializable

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
            return PrepaidLinkRedeemViewModel(
                context = App.instance,
                link = PrepaidLinkRedeemRequests.take(),
                hasZcashWallet = { ChainRegistry[BlockchainType.Zcash]?.isInUseAtStartup() == true },
                findAdapter = {
                    App.walletManager.activeWallets
                        .firstOrNull { it.token.blockchainType == BlockchainType.Zcash }
                        ?.let { App.adapterManager.getAdapterForWallet<ZcashAdapter>(it) }
                },
                endpoint = App.zcashEndpointManager.currentEndpoint.toLightWalletEndpoint(),
                isTorEnabled = App.localStorage.torEnabled,
                znsResolver = ZnsResolver(),
                redeemingAccount = { App.accountManager.activeAccount },
            ) as T
        }
    }
}
