package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.managers.RecentAddressManager.Companion.keptRecentAddresses
import org.junit.Assert.assertEquals
import org.junit.Test

class RecentAddressManagerTest {

    @Test
    fun newAddressLeavesRoomForTwoOlderOnes() {
        assertEquals(
            listOf("c", "b"),
            keptRecentAddresses(stored = listOf("c", "b", "a"), added = "d")
        )
    }

    @Test
    fun addressSentToAgainIsNotKeptTwice() {
        assertEquals(
            listOf("c", "a"),
            keptRecentAddresses(stored = listOf("c", "b", "a"), added = "b")
        )
    }

    @Test
    fun anotherSpellingIsTheSameAddress() {
        assertEquals(
            listOf("0xbbb"),
            keptRecentAddresses(stored = listOf("0xAAA", "0xbbb"), added = "0xaaa")
        )
    }

    @Test
    fun firstAddressKeepsNothing() {
        assertEquals(
            listOf<String>(),
            keptRecentAddresses(stored = listOf(), added = "a")
        )
    }
}
