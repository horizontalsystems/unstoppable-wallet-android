package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.managers.RecentAddressManager.Companion.keptRecentAddresses
import io.horizontalsystems.walletkit.core.managers.RecentAddressManager.Companion.nextTimestamp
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

    @Test
    fun timestampIsTheClockWhenItIsAheadOfTheStoredRows() {
        assertEquals(5000L, nextTimestamp(now = 5000, newestStored = 3000))
        assertEquals(5000L, nextTimestamp(now = 5000, newestStored = null))
    }

    @Test
    fun timestampStaysAheadOfTheStoredRowsWhenTheClockWentBack() {
        assertEquals(3001L, nextTimestamp(now = 500, newestStored = 3000))
        assertEquals(3001L, nextTimestamp(now = 3000, newestStored = 3000))
    }
}
