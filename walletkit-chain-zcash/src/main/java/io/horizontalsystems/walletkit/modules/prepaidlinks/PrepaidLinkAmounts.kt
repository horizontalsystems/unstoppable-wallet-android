package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.core.App
import java.math.BigDecimal
import java.math.RoundingMode

/** Amounts of prepaid links, in ZEC. */
internal object PrepaidLinkAmounts {

    const val ZEC_DECIMALS = 8
    private const val ZEC = "ZEC"

    // ZIP 317: 5,000 zats per logical action, and never fewer than two actions.
    val ACTION_FEE: BigDecimal = BigDecimal("0.00005")
    val MIN_TRANSFER_FEE: BigDecimal = BigDecimal("0.0001")

    // A redeem sweeps one note to one output, so it pays the two-action minimum.
    val REDEEM_FEE_RESERVE: BigDecimal = MIN_TRANSFER_FEE

    // The SDK reports a link holding 10,000 zats or less as empty; the reserve on top keeps a link above that.
    val MIN_AMOUNT: BigDecimal = BigDecimal("0.0001")

    fun format(amount: BigDecimal): String = App.numberFormatter.formatCoinFull(amount, ZEC, ZEC_DECIMALS)

    /** What the link wallet receives so the recipient is left with exactly [amount]. */
    fun fundingAmount(amount: BigDecimal): BigDecimal = amount + REDEEM_FEE_RESERVE

    /** The ZEC amount typed as [text], or null when it is not an amount a link can hold. */
    fun parse(text: String): BigDecimal? {
        val amount = text.trim().replace(',', '.').toBigDecimalOrNull() ?: return null
        return amount.takeIf { it >= MIN_AMOUNT && it.stripTrailingZeros().scale() <= ZEC_DECIMALS }
    }

    /** The units [prices] can convert from, ZEC first. */
    fun units(prices: PrepaidLinkPrices): List<PrepaidLinkAmountUnit> = buildList {
        add(PrepaidLinkAmountUnit.Zec)
        if (prices.zec != null) add(PrepaidLinkAmountUnit.Fiat)
        if (prices.zec != null && prices.payCoin != null) add(PrepaidLinkAmountUnit.PayCoin)
    }

    /**
     * The link's ZEC amount for [text] typed in [unit], rounded down to whole zats, or null when it
     * is no amount a link can hold.
     */
    fun toZec(text: String, unit: PrepaidLinkAmountUnit, prices: PrepaidLinkPrices): BigDecimal? {
        if (unit == PrepaidLinkAmountUnit.Zec) return parse(text)
        val value = text.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
        val price = unitPrice(unit, prices)
        val zecPrice = prices.zec
        return if (value != null && price != null && zecPrice != null) {
            (value * price).divide(zecPrice, ZEC_DECIMALS, RoundingMode.DOWN).takeIf { it >= MIN_AMOUNT }
        } else {
            null
        }
    }

    /** [zec] in [unit], rounded for display, or null without the prices to convert. */
    fun fromZec(zec: BigDecimal, unit: PrepaidLinkAmountUnit, prices: PrepaidLinkPrices): BigDecimal? {
        val price = unitPrice(unit, prices)
        val zecPrice = prices.zec
        if (price == null || zecPrice == null) return null
        val decimals = when (unit) {
            PrepaidLinkAmountUnit.Zec -> ZEC_DECIMALS
            PrepaidLinkAmountUnit.Fiat -> FIAT_DECIMALS
            PrepaidLinkAmountUnit.PayCoin -> PAY_COIN_DECIMALS
        }
        return (zec * zecPrice).divide(price, decimals, RoundingMode.HALF_UP).stripTrailingZeros()
    }

    // The price of one [unit] in the user's currency.
    private fun unitPrice(unit: PrepaidLinkAmountUnit, prices: PrepaidLinkPrices): BigDecimal? = when (unit) {
        PrepaidLinkAmountUnit.Zec -> prices.zec
        PrepaidLinkAmountUnit.Fiat -> BigDecimal.ONE
        PrepaidLinkAmountUnit.PayCoin -> prices.payCoin
    }?.takeIf { it.signum() > 0 }

    private const val FIAT_DECIMALS = 2
    private const val PAY_COIN_DECIMALS = 6
}

/** The units a link amount can be typed in. The link itself always holds ZEC. */
enum class PrepaidLinkAmountUnit { Zec, Fiat, PayCoin }

/** Prices in the user's currency; null where the market has none. */
data class PrepaidLinkPrices(val zec: BigDecimal?, val payCoin: BigDecimal?)
