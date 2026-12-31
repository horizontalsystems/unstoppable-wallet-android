package io.horizontalsystems.walletkit.modules.zcashgiftcard

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import io.horizontalsystems.designkit.components.HSButton
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.chain.zcash.toLightWalletEndpoint
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import io.horizontalsystems.walletkit.modules.nav3.HSNavigation
import io.horizontalsystems.walletkit.modules.nav3.HSPage
import io.horizontalsystems.walletkit.ui.compose.components.body_leah
import io.horizontalsystems.walletkit.ui.compose.components.caption_grey
import io.horizontalsystems.walletkit.ui.compose.components.caption_lucian
import io.horizontalsystems.walletkit.uiv3.components.HSScaffold
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/**
 * Redeems a gift / prepaid link of another Zcash wallet into this wallet's shielded address. The
 * link comes from [GiftCardInbox]; the page's saved state holds no link, since the link carries
 * the key that spends it.
 */
@Serializable
data object ZcashGiftCardRedeemPage : HSPage(screenshotEnabled = false) {

    @Composable
    override fun GetContent(navigation: HSNavigation) {
        val context = LocalContext.current.applicationContext
        val viewModel = viewModel<GiftCardRedeemViewModel>(factory = GiftCardRedeemViewModel.Factory(context))
        val state by viewModel.state.collectAsState()
        GiftCardRedeemScreen(state, navigation::removeLastOrNull, viewModel::onCheck, viewModel::onRedeem)
    }
}

data class GiftCardRedeemState(val link: GiftCardLink?, val phase: GiftCardPhase, val hasWallet: Boolean)

class GiftCardRedeemViewModel(
    private val service: GiftCardRedeemService,
    private val ownAddress: () -> String?,
) : ViewModel() {
    private val link = GiftCardInbox.take()
    private val _state = MutableStateFlow(GiftCardRedeemState(link, GiftCardPhase.Opened, ownAddress() != null))
    val state: StateFlow<GiftCardRedeemState> = _state
    private var job: Job? = null

    init {
        onCheck()
    }

    fun onCheck() {
        val link = link ?: return
        if (job?.isActive == true) return
        job = viewModelScope.launch {
            setPhase(GiftCardPhase.Checking)
            setPhase(attempt { service.check(link) })
        }
    }

    fun onRedeem() {
        val link = link
        val recipient = ownAddress()
        val ready = _state.value.phase is GiftCardPhase.Ready && job?.isActive != true
        if (link == null || recipient == null || !ready) return
        job = viewModelScope.launch {
            setPhase(GiftCardPhase.Redeeming)
            setPhase(attempt { GiftCardPhase.Redeemed(service.redeem(link, recipient)) })
        }
    }

    // The SDK's error text is not shown: only its type, so nothing of the link can reach the screen.
    private suspend fun attempt(block: suspend () -> GiftCardPhase): GiftCardPhase {
        val result = runCatching { block() }
        result.exceptionOrNull()?.let { if (it is CancellationException) throw it }
        return result.getOrElse { GiftCardPhase.Failed(it::class.simpleName) }
    }

    private fun setPhase(phase: GiftCardPhase) {
        _state.update { it.copy(phase = phase) }
    }

    override fun onCleared() {
        // the redeemer closes its wallet on its own scope; the screen's scope is gone by now
        CoroutineScope(Dispatchers.IO).launch { service.close() }
    }

    class Factory(private val context: Context) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val service = GiftCardRedeemService(
                context,
                App.zcashEndpointManager.currentEndpoint.toLightWalletEndpoint(),
                App.localStorage.torEnabled,
            )
            return GiftCardRedeemViewModel(service, ::ownShieldedAddress) as T
        }

        /** The Orchard address of the active account's spending Zcash wallet; null when it has none. */
        private fun ownShieldedAddress(): String? =
            App.walletManager.activeWallets
                .firstOrNull { it.token.blockchainType == BlockchainType.Zcash && !it.account.isWatchAccount }
                ?.let { App.adapterManager.getAdapterForWallet<ZcashAdapter>(it)?.receiveAddress }
    }
}

@Composable
private fun GiftCardRedeemScreen(
    state: GiftCardRedeemState,
    onBack: () -> Unit,
    onCheck: () -> Unit,
    onRedeem: () -> Unit,
) {
    HSScaffold(title = stringResource(R.string.Zcash_GiftCard_Title), onBack = onBack) {
        Column(
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // the key is never shown
            state.link?.let { caption_grey(text = it.redacted) }
            if (!state.hasWallet) caption_lucian(text = stringResource(R.string.Zcash_GiftCard_NoWallet))
            PhaseBody(state.phase, state.hasWallet, onCheck, onRedeem)
        }
    }
}

@Composable
private fun PhaseBody(phase: GiftCardPhase, hasWallet: Boolean, onCheck: () -> Unit, onRedeem: () -> Unit) {
    when (phase) {
        GiftCardPhase.Opened -> CheckButton(onCheck)
        GiftCardPhase.Checking -> body_leah(text = stringResource(R.string.Zcash_GiftCard_Checking))
        GiftCardPhase.Empty -> {
            body_leah(text = stringResource(R.string.Zcash_GiftCard_Empty))
            CheckButton(onCheck)
        }
        is GiftCardPhase.Pending -> {
            body_leah(text = stringResource(R.string.Zcash_GiftCard_Pending, phase.amount.toPlainString()))
            CheckButton(onCheck)
        }
        is GiftCardPhase.Ready -> {
            body_leah(text = stringResource(R.string.Zcash_GiftCard_Ready, phase.receivable.toPlainString(), phase.fee.toPlainString()))
            HSButton(
                modifier = Modifier.fillMaxWidth(),
                title = stringResource(R.string.Zcash_GiftCard_Redeem),
                enabled = hasWallet,
                onClick = onRedeem,
            )
        }
        GiftCardPhase.Redeeming -> body_leah(text = stringResource(R.string.Zcash_GiftCard_Redeeming))
        is GiftCardPhase.Redeemed -> body_leah(text = stringResource(R.string.Zcash_GiftCard_Redeemed, phase.txid))
        is GiftCardPhase.Failed -> {
            caption_lucian(text = stringResource(R.string.Zcash_GiftCard_Failed, phase.reason.orEmpty()))
            CheckButton(onCheck)
        }
    }
}

@Composable
private fun CheckButton(onCheck: () -> Unit) {
    HSButton(modifier = Modifier.fillMaxWidth(), title = stringResource(R.string.Zcash_GiftCard_Check), onClick = onCheck)
}
