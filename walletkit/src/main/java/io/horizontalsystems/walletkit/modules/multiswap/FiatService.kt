package io.horizontalsystems.walletkit.modules.multiswap

import io.horizontalsystems.walletkit.core.ServiceState
import io.horizontalsystems.walletkit.core.managers.MarketKitWrapper
import io.horizontalsystems.walletkit.entities.Currency
import io.horizontalsystems.marketkit.models.CoinPrice
import io.horizontalsystems.marketkit.models.Token
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.math.BigDecimal
import java.math.RoundingMode
import io.horizontalsystems.walletkit.core.Clearable
import kotlinx.coroutines.cancel

class FiatService(private val marketKit: MarketKitWrapper) : ServiceState<FiatService.State>(), Clearable {
    private var currency: Currency? = null
    private var token: Token? = null
    private var amount: BigDecimal? = null
    private var coinPrice: CoinPrice? = null

    private var fiatAmount: BigDecimal? = null
    private var coinPriceUpdatesJob: Job? = null
    private var coroutineScope = CoroutineScope(Dispatchers.IO)

    override fun createState() = State(
        coinPrice = coinPrice,
        amount = amount,
        fiatAmount = fiatAmount
    )

    private fun refreshCoinPrice() {
        coinPrice = token?.let { token ->
            currency?.code?.let { currency ->
                marketKit.coinPrice(token.coin.uid, currency)
            }
        }
        resubscribeForCoinPrice()
    }

    private fun refreshFiatAmount() {
        fiatAmount = amount?.let { amount ->
            coinPrice?.let { coinPrice ->
                currency?.let { currency ->
                    fiatAmountOf(amount, coinPrice.value, currency.decimal)
                }
            }
        }
    }

    private fun refreshAmount() {
        amount = fiatAmount?.let { fiatAmount ->
            coinPrice?.let { coinPrice ->
                token?.let { token ->
                    coinAmountOf(fiatAmount, coinPrice.value, token.decimals)
                }
            }
        }
    }

    private fun resubscribeForCoinPrice() {
        coinPriceUpdatesJob?.cancel()
        val currency = currency ?: return

        token?.let { platformCoin ->
            coinPriceUpdatesJob = coroutineScope.launch {
                marketKit.coinPriceObservable("swap", platformCoin.coin.uid, currency.code)
                    .collect {
                        coinPrice = it

                        refreshFiatAmount()
                        emitState()
                    }
            }
        }
    }

    /** Stops the price subscription; the owner calls this when it is done with the service. */
    override fun clear() {
        coroutineScope.cancel()
    }

    fun setCurrency(currency: Currency) {
        if (this.currency == currency) return

        this.currency = currency

        refreshCoinPrice()
        refreshFiatAmount()

        emitState()
    }

    fun setToken(token: Token?) {
        if (this.token == token) return

        this.token = token

        refreshCoinPrice()
        refreshFiatAmount()

        emitState()
    }

    fun setAmount(amount: BigDecimal?) {
        if (this.amount == amount) return

        this.amount = amount
        refreshFiatAmount()

        emitState()
    }

    fun setFiatAmount(fiatAmount: BigDecimal?) {
        if (this.fiatAmount == fiatAmount) return

        this.fiatAmount = fiatAmount
        refreshAmount()

        emitState()
    }

    data class State(
        val amount: BigDecimal?,
        val fiatAmount: BigDecimal?,
        val coinPrice: CoinPrice?
    )
}

// An amount can be any number BigDecimal holds, and one with a huge exponent (1e999999999)
// or a zero price makes the conversion throw. Such an amount has no value to show.
internal fun fiatAmountOf(amount: BigDecimal, price: BigDecimal, decimals: Int): BigDecimal? = try {
    (amount * price).setScale(decimals, RoundingMode.DOWN).stripTrailingZeros()
} catch (_: ArithmeticException) {
    null
}

internal fun coinAmountOf(fiatAmount: BigDecimal, price: BigDecimal, decimals: Int): BigDecimal? = try {
    fiatAmount.divide(price, decimals, RoundingMode.DOWN).stripTrailingZeros()
} catch (_: ArithmeticException) {
    null
}
