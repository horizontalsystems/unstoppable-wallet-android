package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkAmountsTest {

    @Test
    fun fundingAddsTheRedeemFeeReserve() {
        assertEquals(0, BigDecimal("0.0011").compareTo(PrepaidLinkAmounts.fundingAmount(BigDecimal("0.001"))))
        assertEquals(0, BigDecimal("1.0001").compareTo(PrepaidLinkAmounts.fundingAmount(BigDecimal.ONE)))
    }

    @Test
    fun parse_acceptsDotOrCommaAndTrims() {
        assertEquals(0, BigDecimal("0.5").compareTo(PrepaidLinkAmounts.parse(" 0.5 ")))
        assertEquals(0, BigDecimal("0.5").compareTo(PrepaidLinkAmounts.parse("0,5")))
    }

    @Test
    fun parse_acceptsTheMinimumAndEightDecimals() {
        assertEquals(0, PrepaidLinkAmounts.MIN_AMOUNT.compareTo(PrepaidLinkAmounts.parse("0.0001")))
        assertEquals(0, BigDecimal("0.12345678").compareTo(PrepaidLinkAmounts.parse("0.12345678")))
        assertEquals(0, BigDecimal("2").compareTo(PrepaidLinkAmounts.parse("2.000000000")))
    }

    @Test
    fun parse_rejectsBelowMinimumTooPreciseAndNonNumbers() {
        assertNull(PrepaidLinkAmounts.parse("0.00009999"))
        assertNull(PrepaidLinkAmounts.parse("0"))
        assertNull(PrepaidLinkAmounts.parse("-1"))
        assertNull(PrepaidLinkAmounts.parse("0.123456789"))
        assertNull(PrepaidLinkAmounts.parse("abc"))
        assertNull(PrepaidLinkAmounts.parse(""))
    }
}
