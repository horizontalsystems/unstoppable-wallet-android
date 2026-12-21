package io.horizontalsystems.walletkit

import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondYield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class ThorchainBondYieldTest {

    private fun apr(reward: String, bond: String, seconds: Long) =
        ThorchainBondYield.apr(BigDecimal(reward), BigDecimal(bond), seconds)

    // mainnet, 2026-12-18: 672.05 RUNE due on 191,380.6 bonded, 36.45 hours after the churn
    @Test
    fun apr_stretchesThePeriodToAYear() {
        assertEquals(BigDecimal("84.4"), apr("672.05230618", "191380.60453659", 131_214))
    }

    @Test
    fun apr_isZero_forABondThatEarnsNothing() {
        assertEquals(0, BigDecimal.ZERO.compareTo(apr("0", "4", 131_214)))
    }

    @Test
    fun apr_isNotGiven_withoutABond_orRightAfterAChurn() {
        assertNull(apr("1", "0", 131_214))
        assertNull(apr("0.001", "1000", 3_599))
        assertNull(apr("1", "1000", -5))
        assertEquals(BigDecimal("876.0"), apr("1", "1000", 3_600))
    }

    // A reward read an hour after the churn, then not refreshed for another hour: the rate is
    // that of the hour it covers. Measured to "now" it would have halved, from 876.0 to 438.0.
    @Test
    fun aRewardThatCouldNotBeRefreshed_keepsItsRate() {
        val churn = 1_000_000L
        val readAt = churn + 3_600

        val period = ThorchainBondYield.period(churn, readAt)!!
        assertEquals(3_600L, period)
        assertEquals(BigDecimal("876.0"), ThorchainBondYield.apr(BigDecimal("1"), BigDecimal("1000"), period))
    }

    @Test
    fun period_isUnknown_untilBothTimesAre() {
        assertNull(ThorchainBondYield.period(null, 1_003_600))
        assertNull(ThorchainBondYield.period(1_000_000, null))
    }
}
