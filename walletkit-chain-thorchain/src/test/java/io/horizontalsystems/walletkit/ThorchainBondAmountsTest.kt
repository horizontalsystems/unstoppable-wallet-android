package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.models.NodeStatus
import io.horizontalsystems.walletkit.core.adapters.ThorchainBond
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainBondAmounts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.BigInteger

class ThorchainBondAmountsTest {

    private val decimals = 8

    private fun tooPrecise(amount: String?) = ThorchainBondAmounts.isTooPrecise(amount?.let(::BigDecimal), decimals)

    @Test
    fun anAmountWithinTheTokensDecimals_isFine() {
        assertFalse(tooPrecise("1"))
        assertFalse(tooPrecise("1000"))
        assertFalse(tooPrecise("0.00000001"))
        assertFalse(tooPrecise("12.34567891"))
        // zeros past the last digit are not precision
        assertFalse(tooPrecise("1.000000000000"))
        assertFalse(tooPrecise(null))
    }

    @Test
    fun anAmountWithMoreDecimals_isRefused() {
        assertTrue(tooPrecise("0.000000001"))
        assertTrue(tooPrecise("1.000000001"))
        assertTrue(tooPrecise("0.123456789"))
    }

    @Test
    fun baseUnits_areExact() {
        assertEquals(BigInteger("100000000"), ThorchainBondAmounts.baseUnits(BigDecimal("1"), decimals))
        assertEquals(BigInteger.ONE, ThorchainBondAmounts.baseUnits(BigDecimal("0.00000001"), decimals))
        assertEquals(BigInteger.ZERO, ThorchainBondAmounts.baseUnits(BigDecimal.ZERO, decimals))
    }

    // Cut to fit, this would be an unbond of zero base units, and zero asks THORChain for the
    // whole bond: the user would confirm a sliver and get everything back.
    @Test(expected = ArithmeticException::class)
    fun lessThanOneBaseUnit_isNeverTurnedIntoZero() {
        ThorchainBondAmounts.baseUnits(BigDecimal("0.000000001"), decimals)
    }

    @Test(expected = ArithmeticException::class)
    fun digitsBelowABaseUnit_areNeverCutOff() {
        ThorchainBondAmounts.baseUnits(BigDecimal("1.000000009"), decimals)
    }

    // checklist NET-1: nodes that were never read are not "nothing bonded"
    @Test
    fun total_isUnknown_untilTheWalletsNodesHaveBeenRead() {
        fun bond(amount: String) = ThorchainBond("thor1node", BigDecimal(amount), NodeStatus.Active)

        assertNull(ThorchainBondAmounts.total(emptyList(), known = false))
        assertEquals(0, BigDecimal.ZERO.compareTo(ThorchainBondAmounts.total(emptyList(), known = true)))
        assertEquals(0, BigDecimal("3.5").compareTo(ThorchainBondAmounts.total(listOf(bond("1.5"), bond("2")), known = true)))
        // a list with nodes in it was read at some time
        assertEquals(0, BigDecimal("1.5").compareTo(ThorchainBondAmounts.total(listOf(bond("1.5")), known = false)))
    }
}
