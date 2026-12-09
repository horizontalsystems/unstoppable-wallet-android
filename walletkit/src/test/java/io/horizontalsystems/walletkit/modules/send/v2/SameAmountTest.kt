package io.horizontalsystems.walletkit.modules.send.v2

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class SameAmountTest {

    @Test
    fun amountsOfDifferentScaleAreTheSame() {
        assertTrue(sameAmount(BigDecimal("1"), BigDecimal("1.0")))
    }

    @Test
    fun differentAmountsAreNotTheSame() {
        assertFalse(sameAmount(BigDecimal("1"), BigDecimal("1.01")))
    }

    @Test
    fun noAmountIsTheSameOnlyAsNoAmount() {
        assertTrue(sameAmount(null, null))
        assertFalse(sameAmount(null, BigDecimal.ZERO))
        assertFalse(sameAmount(BigDecimal.ZERO, null))
    }
}
