package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.xrate.XRateService
import kotlinx.serialization.Serializable

@Serializable
enum class BondAction {
    Bond, Unbond
}

object ThorchainBondModule {

    private fun adapter(wallet: Wallet) = App.adapterManager.getAdapterForWallet<ThorchainAdapter>(wallet)
        ?: throw IllegalStateException("ThorchainAdapter is null")

    class BondsFactory(private val wallet: Wallet) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ThorchainBondsViewModel(wallet, adapter(wallet), App.balanceHiddenManager) as T
        }
    }

    class FormFactory(private val input: ThorchainBondFormPage.Input) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val currency = App.currencyManager.baseCurrency

            return ThorchainBondViewModel(
                wallet = input.wallet,
                action = input.action,
                nodeEditable = input.nodeAddress == null,
                service = ThorchainBondService(adapter(input.wallet), input.action, input.nodeAddress),
                fiatService = FiatService(App.marketKit),
                xRateService = XRateService(App.marketKit, currency),
                currency = currency,
            ) as T
        }
    }
}
