package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.managers.RecentAddressManager.Companion.keptRecentAddresses
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentAddressManagerTest {

    @Test
    fun newAddressLeavesRoomForTwoOlderOnes() {
        assertEquals(
            listOf("c", "b"),
            keptRecentAddresses(stored = listOf("c", "b", "a"), added = "d", ignoreCase = false)
        )
    }

    @Test
    fun addressSentToAgainIsNotKeptTwice() {
        assertEquals(
            listOf("c", "a"),
            keptRecentAddresses(stored = listOf("c", "b", "a"), added = "b", ignoreCase = false)
        )
    }

    @Test
    fun anotherSpellingIsTheSameAddressWhereCaseIsIgnored() {
        assertEquals(
            listOf("0xbbb"),
            keptRecentAddresses(stored = listOf("0xAAA", "0xbbb"), added = "0xaaa", ignoreCase = true)
        )
    }

    @Test
    fun anotherSpellingIsAnotherAddressWhereCaseMatters() {
        assertEquals(
            listOf("Abc", "xyz"),
            keptRecentAddresses(stored = listOf("Abc", "xyz"), added = "abc", ignoreCase = false)
        )
    }

    @Test
    fun firstAddressKeepsNothing() {
        assertEquals(
            listOf<String>(),
            keptRecentAddresses(stored = listOf(), added = "a", ignoreCase = false)
        )
    }
}
