package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.managers.APIClient
import io.horizontalsystems.walletkit.core.providers.RunebondApi
import io.horizontalsystems.walletkit.core.providers.RunebondProvider
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.xrate.XRateService
import kotlinx.serialization.Serializable

@Serializable
enum class BondAction {
    Bond, Unbond
}

object ThorchainBondModule {

    // one for the app, so its short-lived answers are shared by the bonding screens
    val runebond: RunebondProvider by lazy {
        val config = App.appConfigProvider

        RunebondProvider(
            APIClient
                .retrofit(config.runebondApiBaseUrl, timeout = 30, headers = mapOf("x-api-key" to config.runebondApiKey))
                .create(RunebondApi::class.java)
        )
    }

    private fun adapter(wallet: Wallet) = App.adapterManager.getAdapterForWallet<ThorchainAdapter>(wallet)
        ?: throw IllegalStateException("ThorchainAdapter is null")

    class BondsFactory(private val wallet: Wallet) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ThorchainBondsViewModel(wallet, adapter(wallet), runebond, App.balanceHiddenManager, App.localStorage) as T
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
                initialAmount = input.amount,
                service = ThorchainBondService(adapter(input.wallet), input.action, input.nodeAddress, input.wallet.decimal),
                fiatService = FiatService(App.marketKit),
                xRateService = XRateService(App.marketKit, currency),
                currency = currency,
            ) as T
        }
    }

    class NodesFactory(private val wallet: Wallet) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ThorchainBondNodesViewModel(wallet, runebond) as T
        }
    }

    class NodeFactory(private val wallet: Wallet, private val nodeAddress: String) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ThorchainBondNodeViewModel(wallet, nodeAddress, adapter(wallet), runebond) as T
        }
    }

    class RequestFactory(private val input: ThorchainWhitelistRequestPage.Input) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val currency = App.currencyManager.baseCurrency

            return ThorchainWhitelistRequestViewModel(
                wallet = input.wallet,
                nodeAddress = input.nodeAddress,
                adapter = adapter(input.wallet),
                runebond = runebond,
                fiatService = FiatService(App.marketKit),
                xRateService = XRateService(App.marketKit, currency),
                currency = currency,
            ) as T
        }
    }
}
