package io.horizontalsystems.walletkit.modules.multiswap

import java.math.BigDecimal
import java.math.RoundingMode

object PriceImpactCalculator {
    private val HUNDRED = BigDecimal(100)

    fun getPriceImpactData(
        amountOut: BigDecimal?,
        amountIn: BigDecimal?,
        minLevel: PriceImpactLevel
    ): PriceImpactData? {
        val priceImpact = calculateDiff(amountOut, amountIn) ?: return null
        if (priceImpact > BigDecimal.ZERO) return null

        val priceImpactAbs = priceImpact.abs()
        if (priceImpactAbs < minLevel.lowerInclusive.toBigDecimal()) return null

        return PriceImpactLevel.valuesSorted().firstOrNull {
            priceImpactAbs >= it.lowerInclusive.toBigDecimal() && priceImpactAbs < it.upperExclusive.toBigDecimal()
        }?.let {
            PriceImpactData(priceImpact, it)
        }
    }

    private fun calculateDiff(amountOut: BigDecimal?, amountIn: BigDecimal?): BigDecimal? {
        if (amountOut == null || amountIn == null || amountIn.compareTo(BigDecimal.ZERO) == 0) return null

        // Decimal arithmetic on purpose: an amount outside the range of a floating point
        // number becomes zero or infinite there, and the division then gives no number.
        return (amountOut - amountIn)
            .multiply(HUNDRED)
            .divide(amountIn, 2, RoundingMode.DOWN)
            .stripTrailingZeros()
    }
}

data class PriceImpactData(
    val priceImpact: BigDecimal,
    val priceImpactLevel: PriceImpactLevel? = null
)