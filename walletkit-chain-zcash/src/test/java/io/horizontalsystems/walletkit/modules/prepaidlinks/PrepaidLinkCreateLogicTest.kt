package io.horizontalsystems.walletkit.modules.prepaidlinks

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class PrepaidLinkCreateLogicTest {

    private val prices = PrepaidLinkPrices(zec = BigDecimal("30"), payCoin = BigDecimal("150"))

    private fun assertAmount(expected: String, actual: BigDecimal?) = assertEquals(0, BigDecimal(expected).compareTo(actual))

    @Test
    fun anAmountWhoseFundingAndFeeFit_hasNoError() {
        // 0.001 + 0.0001 reserve + 0.0001 minimum network fee.
        assertNull(amountErrorOf("0.001", BigDecimal("0.001"), BigDecimal("0.0012")))
    }

    @Test
    fun anAmountThatOnlyFitsWithoutTheNetworkFee_isTooMuch() {
        assertEquals(PrepaidLinkAmountError.InsufficientBalance, amountErrorOf("0.001", BigDecimal("0.001"), BigDecimal("0.00115")))
    }

    @Test
    fun anotherCoinPaying_skipsTheZecBalanceCheck() {
        assertNull(amountErrorOf("5", BigDecimal("5"), null))
    }

    @Test
    fun textThatIsNoAmount_isInvalid_andBlankTextIsNoError() {
        assertEquals(PrepaidLinkAmountError.Invalid, amountErrorOf("abc", null, BigDecimal.ONE))
        assertNull(amountErrorOf(" ", null, BigDecimal.ONE))
    }

    @Test
    fun theTextASwitchPutInTheField_keepsTheExactZec() {
        val exact = BigDecimal("0.00123457")
        assertAmount("0.00123457", typedZecOf("0.04", "0.04" to exact, PrepaidLinkAmountUnit.Fiat, prices))
    }

    @Test
    fun editedText_isConvertedAgain() {
        assertAmount("0.002", typedZecOf("0.06", "0.04" to BigDecimal("0.00123457"), PrepaidLinkAmountUnit.Fiat, prices))
    }

    @Test
    fun max_isTheBalanceLessTheReserveAndTheFee() = runBlocking {
        assertAmount("0.0008", maxLinkAmount(BigDecimal("0.001")) { BigDecimal("0.0001") })
    }

    @Test
    fun max_reproposesUntilTheFeeAgrees() = runBlocking {
        // The first proposal spends more notes and costs more, so the amount shrinks by the difference.
        val fees = mutableListOf(BigDecimal("0.00015"), BigDecimal("0.00015"))
        assertAmount("0.00075", maxLinkAmount(BigDecimal("0.001")) { fees.removeFirst() })
    }

    @Test
    fun max_raisesTheFeeAfterAFailedProposal() = runBlocking {
        val fees = mutableListOf<BigDecimal?>(null, BigDecimal("0.00015"))
        assertAmount("0.00075", maxLinkAmount(BigDecimal("0.001")) { fees.removeFirst() })
    }

    @Test
    fun max_isNullWhenTheBalanceCoversNoLink() = runBlocking {
        assertNull(maxLinkAmount(BigDecimal("0.00025")) { BigDecimal("0.0001") })
    }
}
