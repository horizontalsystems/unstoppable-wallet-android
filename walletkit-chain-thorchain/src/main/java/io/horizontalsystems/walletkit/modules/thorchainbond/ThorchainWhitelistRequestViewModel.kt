package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.AppLogger
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.adapters.ThorchainAdapter
import io.horizontalsystems.walletkit.core.providers.RunebondConfig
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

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
    private val sendFailures = ThorchainSendFailures(wallet.decimal)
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
            cautions = listOfNotNull(sendFailures.maybeSentCaution),
            sendEnabled = sendFailures.sendEnabled,
        )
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
        val config = config
        val memo = memo()

        return if (!uiState.canProceed || config == null || memo == null) {
            null
        } else {
            SendConfirmationData(
                amount = config.minAmount,
                fee = adapter.fee,
                address = Address(config.address),
                contact = null,
                token = wallet.token,
                feeCoin = wallet.coin,
                memo = memo,
            )
        }
    }

    fun onClickSend() {
        val config = config
        val memo = memo()
        val idle = sendResult !is SendResult.Sending && sendFailures.sendEnabled
        if (!idle || config == null || memo == null) return

        sendResult = SendResult.Sending
        emitState()

        viewModelScope.launch(Dispatchers.IO) {
            val logger = logger.getScopedUnique()
            logger.info("click request")

            sendResult = try {
                // The operator may have added the wallet since the form opened. The request
                // is paid for and not refunded, and is then no longer needed: the node is
                // read once more, and nothing is sent when it already lists the wallet.
                if (adapter.nodeInfo(nodeAddress)?.canBond == true) {
                    whitelisted = true
                    throw RequestNotNeededException()
                }
                adapter.send(config.minAmount, config.address, memo)
                // the wallet's history has the request from here on; the screens read it there
                runebond.notifyRequestSent()
                logger.info("success")
                SendResult.Sent()
            } catch (expected: Throwable) {
                logger.warning("failed", expected)
                sendFailures.result(expected)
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

    // in base units, exactly: the rules refuse an amount that would have to be cut
    private fun memo() =
        ThorchainWhitelistRequestRules.memo(fiatState.amount, nodeAddress, adapter.receiveAddress, wallet.decimal)

    /** Reads the node, the request's cost and the wallet's requests; [refresh] asks RUNEBond again. */
    fun load(refresh: Boolean) {
        loadJob?.cancel()
        viewState = ViewState.Loading
        emitState()

        loadJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val listed = runebond.listedNodes(refresh).firstOrNull { it.nodeAddress == nodeAddress }
                val nodeInfo = listed?.let { adapter.nodeInfo(nodeAddress) }
                if (listed == null || nodeInfo == null) throw ThorchainBondNodeViewModel.NodeNotListed()
                val requests = runebond.whitelistRequests(adapter.receiveAddress, adapter.sentWhitelistRequests, refresh)

                node = listed
                config = runebond.config()
                whitelisted = nodeInfo.canBond
                pending = ThorchainWhitelistRequestRules.isPending(requests, nodeAddress)
                viewState = ViewState.Success
            } catch (error: CancellationException) {
                throw error
            } catch (expected: Throwable) {
                viewState = ViewState.Error(expected)
            }
            emitState()
        }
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
    // set by a broadcast whose outcome is unknown: it is told in a caution, and sending stays off
    val cautions: List<CautionViewItem>,
    val sendEnabled: Boolean,
)
