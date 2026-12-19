package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Test

class PrepaidLinkConfirmationsTest {

    @Test
    fun minutesLeft_roundsUpAtTargetBlockTime() {
        assertEquals(13, PrepaidLinkConfirmations.minutesLeft(0))
        assertEquals(5, PrepaidLinkConfirmations.minutesLeft(6))
        assertEquals(2, PrepaidLinkConfirmations.minutesLeft(9))
    }

    @Test
    fun minutesLeft_isZeroOnceSpendable() {
        assertEquals(0, PrepaidLinkConfirmations.minutesLeft(PrepaidLinkConfirmations.REQUIRED))
        assertEquals(0, PrepaidLinkConfirmations.minutesLeft(PrepaidLinkConfirmations.REQUIRED + 3))
    }
}
