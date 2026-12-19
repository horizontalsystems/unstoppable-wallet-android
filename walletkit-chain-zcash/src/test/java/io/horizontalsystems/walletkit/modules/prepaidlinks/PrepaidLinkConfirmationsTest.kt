package io.horizontalsystems.walletkit.modules.prepaidlinks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test
    fun minutesLeft_usesTheMeasuredBlockTime() {
        assertEquals(4, PrepaidLinkConfirmations.minutesLeft(0, blockSeconds = 21))
        assertEquals(1, PrepaidLinkConfirmations.minutesLeft(8, blockSeconds = 21))
    }

    @Test
    fun averageBlockSeconds_needsEnoughBlocks() {
        assertEquals(21, PrepaidLinkConfirmations.averageBlockSeconds(heightSpan = 10, timeSpan = 210))
        assertNull(PrepaidLinkConfirmations.averageBlockSeconds(heightSpan = 2, timeSpan = 40))
        assertNull(PrepaidLinkConfirmations.averageBlockSeconds(heightSpan = 10, timeSpan = 0))
        assertEquals(1, PrepaidLinkConfirmations.averageBlockSeconds(heightSpan = 10, timeSpan = 3))
    }
}
