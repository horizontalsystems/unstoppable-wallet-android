package io.horizontalsystems.walletkit.modules.receive

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.UsedAddress
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.receive.viewmodels.ReceiveAddressViewModel
import kotlinx.serialization.Serializable
import java.math.BigDecimal

/** Which of the wallet's addresses the receive page shows. Only Zcash has more than the default one. */
@Serializable
enum class ReceiveAddressKind {
    Default,
    Transparent,
    PostQuantum,
}

object ReceiveModule {

    class Factory(
        private val wallet: Wallet,
        private val addressKind: ReceiveAddressKind,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ReceiveAddressViewModel(wallet, App.adapterManager, addressKind) as T
        }
    }

    sealed class AdditionalData {
        class Amount(val value: String) : AdditionalData()
        class Memo(val value: String) : AdditionalData()
    }

    abstract class AbstractUiState {
        abstract val viewState: ViewState
        abstract val alertText: AlertText?
        abstract val uri: String
        abstract val address: String
        abstract val mainNet: Boolean
        abstract val blockchainName: String?
        abstract val addressType: String?
        abstract val addressFormat: String?
        abstract val watchAccount: Boolean
        open val amountSupported: Boolean = true
        abstract val amount: BigDecimal?
        abstract val amountString: String?

        val setAmountOffered: Boolean
            get() = !watchAccount && amountSupported
    }

    data class UiState(
        override val viewState: ViewState,
        override val address: String,
        override val mainNet: Boolean,
        val usedAddresses: List<UsedAddress>,
        val usedChangeAddresses: List<UsedAddress>,
        override val uri: String,
        override val blockchainName: String?,
        override val addressType: String?,
        override val addressFormat: String?,
        override val watchAccount: Boolean,
        override val amountSupported: Boolean,
        override val amount: BigDecimal?,
        override val amountString: String?,
        override val alertText: AlertText?,
    ) : AbstractUiState()

    sealed class AlertText {
        class Critical(val content: String) : AlertText()
        class Warning(val title: String?, val content: String) : AlertText()
    }

}
