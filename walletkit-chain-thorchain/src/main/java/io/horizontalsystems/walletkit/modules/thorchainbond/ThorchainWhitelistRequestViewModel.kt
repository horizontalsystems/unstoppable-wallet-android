package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.thorchainkit.transaction.TransactionSender
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.AppLogger
import io.horizontalsystems.walletkit.core.HSCaution
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.providers.RunebondConfig
import io.horizontalsystems.walletkit.core.providers.RunebondMemo
import io.horizontalsystems.walletkit.core.providers.RunebondNode
import io.horizontalsystems.walletkit.core.providers.RunebondProvider
import io.horizontalsystems.walletkit.core.shorten
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.entities.ViewState
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.send.SendConfirmationData
import io.horizontalsystems.walletkit.modules.send.SendResult
import io.horizontalsystems.walletkit.modules.xrate.XRateService
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.UnknownHostException

/**
 * Asks a node operator, through RUNEBond, to add this wallet's address as a bond provider.
 *
 * The request is a small RUNE transfer to RUNEBond's address whose memo names the node, the
 * address and the bond the user intends to make. The bond itself is not sent: it follows, as a
 * separate transaction, once the operator has approved.
 */
class ThorchainWhitelistRequestViewModel(
    val wallet: Wallet,
    private val nodeAddress: String,
    private val adapter: ThorchainAdapter,
    private val runebond: RunebondProvider,
    private val fiatService: FiatService,
    private val xRateService: XRateService,
    private val currency: Currency,
) : ViewModelUiState<ThorchainWhitelistRequestUiState>() {

    private val logger = AppLogger("Thorchain-Whitelist-Request")

    private var viewState: ViewState = ViewState.Loading
    private var node: RunebondNode? = null
    private var config: RunebondConfig? = null
    private var whitelisted = false
    private var pending = false
    private var fiatState = fiatService.stateFlow.value
    private var coinRate = xRateService.getRate(wallet.coin.uid)
    private var sendResult: SendResult? = null
    private var loadJob: Job? = null

    init {
        fiatService.setCurrency(currency)
        fiatService.setToken(wallet.token)

        viewModelScope.launch {
            fiatService.stateFlow.collect {
                fiatState = it
                emitState()
            }
        }
        viewModelScope.launch {
            xRateService.getRateFlow(wallet.coin.uid).collect {
                coinRate = it
                emitState()
            }
        }
        // whether the request's cost is covered follows the wallet's balance
        viewModelScope.launch {
            adapter.balanceUpdatedFlow.collect { emitState() }
        }

        load(refresh = false)
    }

    override fun createState(): ThorchainWhitelistRequestUiState {
        val node = node
        val config = config
        val amount = fiatState.amount
        val cost = config?.let { it.minAmount + adapter.fee }
        val error = if (node != null && cost != null) {
            ThorchainWhitelistRequestRules.error(
                amount = amount,
                minBond = node.minBond,
                spendable = adapter.availableBalance,
                cost = cost,
                whitelisted = whitelisted,
                pending = pending,
                decimals = wallet.decimal,
            )
        } else {
            null
        }

        return ThorchainWhitelistRequestUiState(
            viewState = viewState,
            nodeName = node?.name ?: nodeAddress.shorten(),
            minBond = node?.minBond,
            requestAmount = config?.minAmount,
            availableBalance = adapter.availableBalance,
            amount = amount,
            fiatAmount = fiatState.fiatAmount,
            fiatAmountInputEnabled = fiatState.coinPrice != null,
            currency = currency,
            error = error,
            exceedsBalance = cost != null && ThorchainWhitelistRequestRules.exceedsBalance(amount, adapter.availableBalance, cost),
            canProceed = node != null && config != null && error == null && amount != null && amount.signum() > 0,
            fee = adapter.fee,
            coinRate = coinRate,
            sendResult = sendResult,
        )
    }

    fun onRetry() {
        load(refresh = true)
    }

    fun onEnterAmount(amount: BigDecimal?) {
        fiatService.setAmount(amount)
    }

    fun onEnterFiatAmount(fiatAmount: BigDecimal?) {
        fiatService.setFiatAmount(fiatAmount)
    }

    /** A share of what the wallet could bond today: its spendable RUNE less the request's cost. */
    fun onEnterAmountPercentage(percentage: Int) {
        val cost = config?.let { it.minAmount + adapter.fee } ?: return
        val amount = (adapter.availableBalance - cost).coerceAtLeast(BigDecimal.ZERO)
            .multiply(BigDecimal(percentage))
            .divide(BigDecimal(100), wallet.token.decimals, RoundingMode.DOWN)
            .stripTrailingZeros()

        fiatService.setAmount(amount)
    }

    /** The node's minimum is the amount most requests are made for. */
    fun onClickMinimum() {
        node?.let { fiatService.setAmount(it.minBond.stripTrailingZeros()) }
    }

    /** Null when there is nothing to confirm, as after the screen was restored without its input. */
    fun getConfirmationData(): SendConfirmationData? {
        if (!uiState.canProceed) return null
        val config = config ?: return null

        return SendConfirmationData(
            amount = config.minAmount,
            fee = adapter.fee,
            address = Address(config.address),
            contact = null,
            token = wallet.token,
            feeCoin = wallet.coin,
            memo = memo() ?: return null,
        )
    }

    fun onClickSend() {
        if (sendResult is SendResult.Sending) return
        val config = config ?: return
        val amount = fiatState.amount ?: return
        val memo = memo() ?: return

        sendResult = SendResult.Sending
        emitState()

        viewModelScope.launch(Dispatchers.IO) {
            val logger = logger.getScopedUnique()
            logger.info("click request")

            sendResult = try {
                adapter.send(config.minAmount, config.address, memo)
                // the wallet's history has the request from here on; the screens read it there
                runebond.notifyRequestSent()
                logger.info("success")
                SendResult.Sent()
            } catch (error: Throwable) {
                logger.warning("failed", error)
                SendResult.Failed(createCaution(error))
            }
            emitState()
        }
    }

    /** The failure has been shown; a later recomposition must not show it again. */
    fun onFailureShown() {
        if (sendResult is SendResult.Failed) {
            sendResult = null
            emitState()
        }
    }

    private fun memo(): String? {
        // in base units, exactly: the rules refuse an amount that would have to be cut
        val amount = try {
            fiatState.amount?.let { ThorchainBondAmounts.baseUnits(it, wallet.decimal) }?.takeIf { it.signum() > 0 }
        } catch (error: ArithmeticException) {
            null
        } ?: return null

        return RunebondMemo.whitelistRequest(
            nodeAddress = nodeAddress,
            providerAddress = adapter.receiveAddress,
            amount = amount,
        )
    }

    private fun load(refresh: Boolean) {
        loadJob?.cancel()
        viewState = ViewState.Loading
        emitState()

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val listed = runebond.listedNodes(refresh).firstOrNull { it.nodeAddress == nodeAddress }
                    ?: throw ThorchainBondNodeViewModel.NodeNotListed()
                val nodeInfo = adapter.nodeInfo(nodeAddress) ?: throw ThorchainBondNodeViewModel.NodeNotListed()
                val requests = runebond.whitelistRequests(adapter.receiveAddress, adapter.sentWhitelistRequests(), refresh)

                node = listed
                config = runebond.config()
                whitelisted = nodeInfo.canBond
                pending = ThorchainWhitelistRequestRules.isPending(requests, nodeAddress)
                viewState = ViewState.Success
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                viewState = ViewState.Error(error)
            }
            emitState()
        }
    }

    private fun createCaution(error: Throwable) = when (error) {
        is UnknownHostException -> HSCaution(TranslatableString.ResString(R.string.Hud_Text_NoInternet))
        // the transaction may be on its way: sending again could pay for the request twice
        is TransactionSender.SendError.PossiblyAccepted -> HSCaution(TranslatableString.ResString(R.string.Thorchain_Bond_MaybeSent))
        else -> HSCaution(TranslatableString.PlainString(error.message ?: error.javaClass.simpleName))
    }

    override fun onCleared() {
        fiatService.clear()
    }
}

data class ThorchainWhitelistRequestUiState(
    val viewState: ViewState,
    val nodeName: String,
    val minBond: BigDecimal?,
    // what the request itself sends to RUNEBond
    val requestAmount: BigDecimal?,
    val availableBalance: BigDecimal,
    val amount: BigDecimal?,
    val fiatAmount: BigDecimal?,
    val fiatAmountInputEnabled: Boolean,
    val currency: Currency,
    val error: WhitelistRequestError?,
    val exceedsBalance: Boolean,
    val canProceed: Boolean,
    val fee: BigDecimal,
    val coinRate: CurrencyValue?,
    val sendResult: SendResult?,
)
