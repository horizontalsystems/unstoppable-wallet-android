package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkAmountUnitsTest {

    // One ZEC at 40.00 and one pay coin at 200.00 in the user's currency.
    private val prices = PrepaidLinkPrices(zec = BigDecimal("40"), payCoin = BigDecimal("200"))

    @Test
    fun units_offerOnlyWhatThePricesConvert() {
        assertEquals(
            listOf(PrepaidLinkAmountUnit.Zec, PrepaidLinkAmountUnit.Fiat, PrepaidLinkAmountUnit.PayCoin),
            PrepaidLinkAmounts.units(prices),
        )
        assertEquals(
            listOf(PrepaidLinkAmountUnit.Zec, PrepaidLinkAmountUnit.Fiat),
            PrepaidLinkAmounts.units(prices.copy(payCoin = null)),
        )
        assertEquals(listOf(PrepaidLinkAmountUnit.Zec), PrepaidLinkAmounts.units(PrepaidLinkPrices(null, BigDecimal("200"))))
    }

    @Test
    fun toZec_convertsFiatAndPayCoinAtMarketPrices() {
        assertEquals(0, BigDecimal("0.25").compareTo(PrepaidLinkAmounts.toZec("10", PrepaidLinkAmountUnit.Fiat, prices)))
        assertEquals(0, BigDecimal("0.5").compareTo(PrepaidLinkAmounts.toZec("0,1", PrepaidLinkAmountUnit.PayCoin, prices)))
    }

    @Test
    fun toZec_roundsDownToWholeZats() {
        // 1.00 / 3.00 is 0.333… ZEC, which the link can hold only to the zat.
        val zec = PrepaidLinkAmounts.toZec("1", PrepaidLinkAmountUnit.Fiat, prices.copy(zec = BigDecimal("3")))
        assertEquals(0, BigDecimal("0.33333333").compareTo(zec))
    }

    @Test
    fun toZec_refusesAmountsBelowTheMinimumOrWithoutPrices() {
        assertNull(PrepaidLinkAmounts.toZec("0.001", PrepaidLinkAmountUnit.Fiat, prices))
        assertNull(PrepaidLinkAmounts.toZec("10", PrepaidLinkAmountUnit.Fiat, prices.copy(zec = null)))
        assertNull(PrepaidLinkAmounts.toZec("10", PrepaidLinkAmountUnit.PayCoin, prices.copy(payCoin = BigDecimal.ZERO)))
        assertNull(PrepaidLinkAmounts.toZec("-1", PrepaidLinkAmountUnit.Fiat, prices))
    }

    @Test
    fun fromZec_roundsForDisplay() {
        assertEquals(0, BigDecimal("10").compareTo(PrepaidLinkAmounts.fromZec(BigDecimal("0.25"), PrepaidLinkAmountUnit.Fiat, prices)))
        assertEquals(0, BigDecimal("0.05").compareTo(PrepaidLinkAmounts.fromZec(BigDecimal("0.25"), PrepaidLinkAmountUnit.PayCoin, prices)))
        assertEquals(0, BigDecimal("0.33").compareTo(
            PrepaidLinkAmounts.fromZec(BigDecimal("0.0083333"), PrepaidLinkAmountUnit.Fiat, prices),
        ))
        assertNull(PrepaidLinkAmounts.fromZec(BigDecimal.ONE, PrepaidLinkAmountUnit.PayCoin, prices.copy(payCoin = null)))
    }

    @Test
    fun switchingUnitsKeepsTheZecAmount() {
        val zec = PrepaidLinkAmounts.toZec("0.4", PrepaidLinkAmountUnit.Zec, prices)!!
        val fiat = PrepaidLinkAmounts.fromZec(zec, PrepaidLinkAmountUnit.Fiat, prices)!!
        assertEquals(0, zec.compareTo(PrepaidLinkAmounts.toZec(fiat.toPlainString(), PrepaidLinkAmountUnit.Fiat, prices)))
    }
}
