package io.horizontalsystems.walletkit.modules.thorchainbond

import androidx.lifecycle.viewModelScope
import io.horizontalsystems.walletkit.core.AppLogger
import io.horizontalsystems.walletkit.core.ViewModelUiState
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.adapters.ThorchainNode
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.walletkit.entities.CurrencyValue
import io.horizontalsystems.walletkit.entities.Wallet
import io.horizontalsystems.walletkit.modules.multiswap.FiatService
import io.horizontalsystems.walletkit.modules.send.SendConfirmationData
import io.horizontalsystems.walletkit.modules.send.SendResult
import io.horizontalsystems.walletkit.modules.xrate.XRateService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode

class ThorchainBondViewModel(
    val wallet: Wallet,
    val action: BondAction,
    private val nodeEditable: Boolean,
    initialAmount: BigDecimal?,
    private val service: ThorchainBondService,
    private val fiatService: FiatService,
    private val xRateService: XRateService,
    private val currency: Currency,
) : ViewModelUiState<ThorchainBondUiState>() {

    private val logger = AppLogger("Thorchain-Bond")

    private var serviceState = service.stateFlow.value
    private var fiatState = fiatService.stateFlow.value
    private var coinRate = xRateService.getRate(wallet.coin.uid)
    private var sendResult: SendResult? = null
    private val sendFailures = ThorchainSendFailures(wallet.decimal)

    init {
        fiatService.setCurrency(currency)
        fiatService.setToken(wallet.token)
        // an approved whitelist request names the bond it was made for
        initialAmount?.let { fiatService.setAmount(it) }
        service.start(viewModelScope)

        viewModelScope.launch {
            service.stateFlow.collect {
                serviceState = it
                emitState()
            }
        }
        viewModelScope.launch {
            fiatService.stateFlow.collect {
                fiatState = it
                service.setAmount(it.amount)
                emitState()
            }
        }
        viewModelScope.launch {
            xRateService.getRateFlow(wallet.coin.uid).collect {
                coinRate = it
                emitState()
            }
        }
    }

    override fun createState() = ThorchainBondUiState(
        nodeAddress = serviceState.nodeAddress,
        nodeEditable = nodeEditable,
        node = serviceState.node,
        nodeLoading = serviceState.nodeLoading,
        availableBalance = serviceState.availableBalance,
        amount = fiatState.amount,
        fiatAmount = fiatState.fiatAmount,
        fiatAmountInputEnabled = fiatState.coinPrice != null,
        currency = currency,
        error = serviceState.error,
        canProceed = serviceState.canProceed,
        fee = serviceState.fee,
        coinRate = coinRate,
        sendResult = sendResult,
        cautions = listOfNotNull(sendFailures.maybeSentCaution),
        sendEnabled = sendFailures.sendEnabled,
    )

    fun onSelectNode(nodeAddress: String) {
        service.setNodeAddress(nodeAddress)
    }

    fun onEnterAmount(amount: BigDecimal?) {
        fiatService.setAmount(amount)
    }

    fun onEnterFiatAmount(fiatAmount: BigDecimal?) {
        fiatService.setFiatAmount(fiatAmount)
    }

    fun onEnterAmountPercentage(percentage: Int) {
        val availableBalance = serviceState.availableBalance ?: return
        val amount = availableBalance
            .multiply(BigDecimal(percentage))
            .divide(BigDecimal(100), wallet.token.decimals, RoundingMode.DOWN)
            .stripTrailingZeros()

        fiatService.setAmount(amount)
    }

    /**
     * Confirmation data for the current input, or null when there is none.
     *
     * Nothing here survives process death, so a confirmation screen restored from the saved back
     * stack finds an empty form. Null sends the user back to it instead of confirming nothing.
     */
    fun getConfirmationData(): SendConfirmationData? {
        val nodeAddress = serviceState.nodeAddress
        val amount = serviceState.amount

        return if (!serviceState.canProceed || nodeAddress == null || amount == null) {
            null
        } else {
            SendConfirmationData(
                amount = amount,
                fee = serviceState.fee,
                address = Address(nodeAddress),
                contact = null,
                token = wallet.token,
                feeCoin = wallet.coin,
                memo = null,
            )
        }
    }

    fun onClickSend() {
        if (sendResult is SendResult.Sending || !sendFailures.sendEnabled) return

        sendResult = SendResult.Sending
        emitState()

        viewModelScope.launch(Dispatchers.IO) {
            val logger = logger.getScopedUnique()
            logger.info("click $action")

            sendResult = try {
                service.send()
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

    override fun onCleared() {
        fiatService.clear()
    }
}

data class ThorchainBondUiState(
    val nodeAddress: String?,
    val nodeEditable: Boolean,
    val node: ThorchainNode?,
    val nodeLoading: Boolean,
    val availableBalance: BigDecimal?,
    val amount: BigDecimal?,
    val fiatAmount: BigDecimal?,
    val fiatAmountInputEnabled: Boolean,
    val currency: Currency,
    val error: BondError?,
    val canProceed: Boolean,
    val fee: BigDecimal,
    val coinRate: CurrencyValue?,
    val sendResult: SendResult?,
    // set by a broadcast whose outcome is unknown: it is told in a caution, and sending stays off
    val cautions: List<CautionViewItem>,
    val sendEnabled: Boolean,
)
