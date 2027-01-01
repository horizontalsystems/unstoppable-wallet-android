package io.horizontalsystems.walletkit.modules.receive.viewmodels

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IAdapterManager
import io.horizontalsystems.walletkit.core.IReceiveAdapter
import io.horizontalsystems.walletkit.core.UsedAddress
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.accountTypeDerivation
import io.horizontalsystems.walletkit.core.bitcoinCashCoinType
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.receive.ReceiveAddressKind
import io.horizontalsystems.walletkit.modules.receive.ReceiveModule
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.math.BigDecimal

class ReceiveAddressViewModel(
    private val wallet: Wallet,
    private val adapterManager: IAdapterManager,
    private val addressKind: ReceiveAddressKind,
) : ViewModelUiState<ReceiveModule.UiState>() {

    private var viewState: ViewState = ViewState.Loading
    private var address = ""
    private var usedAddresses: List<UsedAddress> = listOf()
    private var usedChangeAddresses: List<UsedAddress> = listOf()
    private var amount: BigDecimal? = null
    private var blockchainName: String? = null
    private var addressFormat: String? = null
    private var addressType: String? = null
    private var mainNet = true
    private var watchAccount = wallet.account.isWatchAccount
    private val alertText = receiveAlertRes(addressKind)?.let {
        ReceiveModule.AlertText.Warning(Translator.getString(it.title), Translator.getString(it.text))
    }
    private val addressUriService = AddressUriService(wallet.token)

    private var addressUriState = addressUriService.stateFlow.value

    init {
        viewModelScope.launch(Dispatchers.IO) {
            adapterManager.adaptersReadyFlow
                .collect {
                    setData()
                }
        }
        viewModelScope.launch(Dispatchers.IO) {
            setData()
        }

        viewModelScope.launch {
            addressUriService.stateFlow.collect {
                handleUpdatedAddressUriState(it)
            }
        }

        setNetworkName()
    }

    private fun handleUpdatedAddressUriState(state: AddressUriService.State) {
        addressUriState = state

        emitState()
    }

    override fun createState() = ReceiveModule.UiState(
        viewState = viewState,
        address = address,
        mainNet = mainNet,
        usedAddresses = usedAddresses,
        usedChangeAddresses = usedChangeAddresses,
        uri = addressUriState.uri,
        blockchainName = blockchainName,
        addressFormat = addressFormat,
        addressType = addressType,
        watchAccount = watchAccount,
        amountSupported = addressUriService.amountSupported,
        amount = amount,
        amountString = amount?.let { App.numberFormatter.formatCoinFull(it, wallet.token.coin.code, wallet.token.decimals) },
        alertText = alertText,
    )

    private fun setNetworkName() {
        when (val tokenType = wallet.token.type) {
            is TokenType.Derived -> {
                addressFormat = "${tokenType.derivation.accountTypeDerivation.addressType} (${tokenType.derivation.accountTypeDerivation.rawName})"
            }

            is TokenType.AddressTyped -> {
                addressFormat = tokenType.type.bitcoinCashCoinType.title
            }

            else -> {
                if (wallet.token.blockchainType == BlockchainType.Zcash) {
                    addressType = Translator.getString(zcashAddressTypeRes(addressKind))
                } else {
                    blockchainName = wallet.token.blockchain.name
                }
            }
        }
        emitState()
    }

    private suspend fun setData() {
        val adapter = adapterManager.getReceiveAdapterForWallet(wallet)
        val freshAddress = adapter?.let { getFreshReceiveAddress(it, addressKind) }
        if (adapter != null && freshAddress != null) {
            address = freshAddress
            addressUriService.setAddress(address)
            usedAddresses = adapter.usedAddresses(false)
            usedChangeAddresses = adapter.usedAddresses(true)
            mainNet = adapter.isMainNet
            viewState = ViewState.Success
        } else {
            viewState = ViewState.Error(NullPointerException())
        }
        emitState()
    }

    // Null when the adapter cannot hand out an address of this kind now; the page then shows
    // its error view, whose retry asks again.
    private suspend fun getFreshReceiveAddress(
        adapter: IReceiveAdapter,
        addressKind: ReceiveAddressKind
    ): String? {
        return when (addressKind) {
            ReceiveAddressKind.Default -> adapter.getFreshReceiveAddress()
            ReceiveAddressKind.Transparent ->
                adapter.getFreshReceiveAddressTransparent() ?: adapter.receiveAddressTransparent ?: ""
            ReceiveAddressKind.PostQuantum -> adapter.getPostQuantumReceiveAddress()
        }
    }

    fun onErrorClick() {
        viewModelScope.launch(Dispatchers.IO) {
            setData()
        }
    }

    fun setAmount(amount: BigDecimal?) {
        this.amount = amount

        addressUriService.setAmount(amount)

        emitState()
    }

}

/** The name of a Zcash address kind, as the receive page's "Address type" row shows it. */
internal fun zcashAddressTypeRes(addressKind: ReceiveAddressKind): Int = when (addressKind) {
    ReceiveAddressKind.Default -> R.string.Balance_Zcash_Shielded
    ReceiveAddressKind.Transparent -> R.string.Balance_Zcash_Transparent
    ReceiveAddressKind.PostQuantum -> R.string.Balance_Zcash_PostQuantum
}

/** The texts of a warning above the address: a short badge-like title and the line under it. */
internal data class ReceiveAlertRes(val title: Int, val text: Int)

/**
 * The warning shown above an address of this kind. A post-quantum address is public and many
 * senders cannot pay to it yet, which the user has to know before handing it out.
 */
internal fun receiveAlertRes(addressKind: ReceiveAddressKind): ReceiveAlertRes? = when (addressKind) {
    ReceiveAddressKind.Default, ReceiveAddressKind.Transparent -> null
    ReceiveAddressKind.PostQuantum -> ReceiveAlertRes(
        title = R.string.Balance_Receive_ZcashPostQuantumBadge,
        text = R.string.Balance_Receive_ZcashPostQuantumAlert,
    )
}

/** The receive page's own title for this address kind; null for the usual "Receive <coin>". */
fun receiveTitleRes(addressKind: ReceiveAddressKind): Int? = when (addressKind) {
    ReceiveAddressKind.Default, ReceiveAddressKind.Transparent -> null
    ReceiveAddressKind.PostQuantum -> R.string.Balance_Receive_ZcashPostQuantumTitle
}
