package io.horizontalsystems.walletkit.modules.send.v2

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.chain.SendChainSettings
import io.horizontalsystems.walletkit.core.collectSafely
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.enteraddress.AddressOwner
import io.horizontalsystems.walletkit.modules.privatesend.PrivateSendManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.math.BigDecimal

enum class SendTab { Standard, Private }

data class SendUiState(
    val wallet: Wallet,
    val tab: SendTab,
    val chainSettings: SendChainSettings?,
    val privateSendSupported: Boolean,
) {
    val isPrivateSend: Boolean
        get() = tab == SendTab.Private
}

/**
 * The recipient of a send. [risky] is the verdict of the address checks, and [owner] the
 * contact or wallet the address belongs to, both resolved by the Enter Address screen.
 */
data class SendRecipient(val address: Address, val risky: Boolean, val owner: AddressOwner?)

/**
 * What the send tabs pass to each other. The amount is common: set on one tab, it shows on
 * the others. The recipient is kept per tab and handed over when the tab changes
 * ([onSwitchTab]), because a private send carries neither a memo nor the chain's own field
 * (a destination tag): an address entered together with one may be unusable without it, so it
 * must not reach the Private tab, where the field is not even shown.
 */
class SendSharedInput(recipient: SendRecipient?, amount: BigDecimal?) {
    private val recipients = mapOf(
        SendTab.Standard to MutableStateFlow(recipient),
        SendTab.Private to MutableStateFlow<SendRecipient?>(null),
    )
    val amount = MutableStateFlow(amount)

    /**
     * Whether the Standard form holds a memo or a typed value of the chain's own field. The
     * Standard form writes what the user enters; [onSwitchTab] turns it off to have that
     * form drop both.
     */
    val standardAttachment = MutableStateFlow(false)

    fun recipient(tab: SendTab): MutableStateFlow<SendRecipient?> = recipients.getValue(tab)

    /** Hands the recipient over to [tab], which is about to be shown. */
    fun onSwitchTab(tab: SendTab) {
        val standard = recipient(SendTab.Standard)
        val private = recipient(SendTab.Private)
        when (tab) {
            SendTab.Private -> private.value = standard.value.takeIf { !standardAttachment.value }

            SendTab.Standard -> {
                val entered = private.value ?: return
                if (!standardAttachment.value) {
                    standard.value = entered
                } else if (entered.address.hex != standard.value?.address?.hex) {
                    // The memo was written for another address, and the address chosen on
                    // the Private tab was chosen for a send without one: neither pairing is
                    // the user's, so the Standard form starts over.
                    standard.value = null
                    standardAttachment.value = false
                }
            }
        }
    }
}

/**
 * What the send screen's tabs share: the selected tab, the amount and the recipient handed
 * between them ([sharedInput]) and the chain's own settings (coin control), which apply to whichever tab
 * sends. Scoped to [SendV2Page], so the settings and confirmation pages opened over the screen
 * reach the same instance. The rest of what is typed on a tab lives in that tab's own
 * [SendFormViewModel].
 */
class SendViewModel(
    val wallet: Wallet,
    private val privateSendManager: PrivateSendManager,
    prefill: SendV2Page.Prefill?,
) : ViewModelUiState<SendUiState>() {

    val sharedInput = SendSharedInput(
        recipient = prefill?.address?.let { SendRecipient(it, prefill.riskyAddress, prefill.owner) },
        amount = prefill?.amount,
    )

    private var tab = SendTab.Standard
    private var privateSendSupported = privateSendManager.isSupported(wallet.token)
    private val _chainSettingsFlow = MutableStateFlow<SendChainSettings?>(null)
    val chainSettingsFlow = _chainSettingsFlow.asStateFlow()

    init {
        observePrivateSendSupport()
    }

    // Support is a lookup over synced provider lists; the sync makes a first open show the
    // Private tab without a reload, and the tab is left as soon as support is withdrawn.
    private fun observePrivateSendSupport() {
        viewModelScope.launch {
            try {
                privateSendManager.sync()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                // The availability flow still reports what could be synced.
            }
        }
        viewModelScope.launch {
            privateSendManager.availabilityFlow.collectSafely {
                val supported = privateSendManager.isSupported(wallet.token)
                if (supported != privateSendSupported) {
                    privateSendSupported = supported
                    if (!supported && tab == SendTab.Private) {
                        switchTab(SendTab.Standard)
                    }
                    emitState()
                }
            }
        }
    }

    override fun createState() = SendUiState(
        wallet = wallet,
        tab = tab,
        chainSettings = _chainSettingsFlow.value,
        privateSendSupported = privateSendSupported,
    )

    fun onSelectTab(tab: SendTab) {
        if (tab == SendTab.Private && !privateSendSupported) return
        switchTab(tab)
        emitState()
    }

    private fun switchTab(tab: SendTab) {
        if (tab == this.tab) return
        sharedInput.onSwitchTab(tab)
        this.tab = tab
    }

    fun onChangeChainSettings(settings: SendChainSettings?) {
        _chainSettingsFlow.value = settings
        emitState()
    }

    /** [prefill] matters only to the send page itself; pages over it find its instance. */
    class Factory(
        private val wallet: Wallet,
        private val prefill: SendV2Page.Prefill? = null,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SendViewModel(wallet, App.privateSendManager, prefill) as T
        }
    }
}
