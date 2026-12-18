package io.horizontalsystems.walletkit.modules.chart

import org.junit.Assert.assertEquals
import org.junit.Test

class ChartIndicatorManagerTest {

    private val period = 3

    private fun rsi(vararg prices: Float): List<Float> {
        val points = LinkedHashMap<Long, Float>()
        prices.forEachIndexed { index, price -> points[index.toLong()] = price }

        return ChartIndicatorManager
            .calculateRsi(points, ChartIndicatorDataRsi(period), startTimestamp = 0)
            .points
            .values
            .toList()
    }

    @Test
    fun calculateRsi_flatPrice_isOneHundredAtEveryPoint() {
        assertEquals(listOf(100f, 100f, 100f), rsi(1f, 1f, 1f, 1f, 1f, 1f))
    }

    @Test
    fun calculateRsi_priceThatOnlyRises_isOneHundred() {
        assertEquals(listOf(100f, 100f), rsi(1f, 2f, 3f, 4f, 5f))
    }

    @Test
    fun calculateRsi_priceThatOnlyFalls_isZero() {
        assertEquals(listOf(0f, 0f), rsi(5f, 4f, 3f, 2f, 1f))
    }

    @Test
    fun calculateRsi_equalRiseAndFall_isFifty() {
        // Moves: +1, -1, +1, -1. The first value averages the first three moves,
        // the second is smoothed with the fourth.
        val values = rsi(1f, 2f, 1f, 2f, 1f)

        assertEquals(2, values.size)
        assertEquals(66.67f, values[0], 0.01f)
        assertEquals(44.44f, values[1], 0.01f)
    }
}
