package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkPendingAmountTest {

    private fun assertAmount(expected: String, actual: BigDecimal) = assertEquals(0, BigDecimal(expected).compareTo(actual))

    @Test
    fun aFullyFundedLink_showsTheStatedAmount() {
        assertAmount("0.0002", pendingAmount(BigDecimal("0.0003"), BigDecimal("0.0002")))
    }

    @Test
    fun anUnderfundedLink_showsWhatItHoldsLessTheFee() {
        assertAmount("0.00015", pendingAmount(BigDecimal("0.00025"), BigDecimal("0.0002")))
    }

    @Test
    fun aLinkWithoutAStatedAmount_showsItsFundsLessTheFee() {
        assertAmount("0.0002", pendingAmount(BigDecimal("0.0003"), null))
    }

    @Test
    fun fundsBelowTheFee_showZero() {
        assertAmount("0", pendingAmount(BigDecimal("0.00005"), BigDecimal("0.0002")))
    }
}
