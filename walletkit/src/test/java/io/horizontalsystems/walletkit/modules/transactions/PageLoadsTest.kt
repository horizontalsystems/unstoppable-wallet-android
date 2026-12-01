package io.horizontalsystems.walletkit.modules.transactions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLoadsTest {

    private val loads = PageLoads()

    @Test
    fun firstRequestLoadsAtOnce() {
        assertTrue(loads.begin(1))
        assertNull(loads.end(loaded = 1))
    }

    // The update of a list that shows only hidden transfers asks for the next page while the
    // page it has just seen is still being finished. That request must not turn into a second
    // load of the same page: nothing would be new in it, and nobody would ask again
    @Test
    fun nextPageAskedForDuringALoadIsLoadedAfterIt() {
        loads.begin(2)

        assertFalse(loads.begin(3))
        assertEquals(3, loads.end(loaded = 2))
    }

    // The load that end() hands on is running: a request that comes now is queued behind it
    // and is not left without a load to take it up
    @Test
    fun requestAfterALoadWasHandedOnIsQueuedBehindThatLoad() {
        loads.begin(1)
        loads.begin(2)
        assertEquals(2, loads.end(loaded = 1))

        assertFalse(loads.begin(3))
        assertEquals(3, loads.end(loaded = 2))
        assertNull(loads.end(loaded = 3))
    }

    // Once a load has ended with nothing asked for, the next request starts a load itself
    @Test
    fun requestAfterTheLastLoadEndedLoadsAtOnce() {
        loads.begin(1)
        assertNull(loads.end(loaded = 1))

        assertTrue(loads.begin(2))
    }

    // An update of the history asks for the pages that were in when it came
    @Test
    fun updateAskedForDuringALoadReloadsWhatIsInByThen() {
        loads.begin(2)
        loads.begin(1)

        assertEquals(2, loads.end(loaded = 2))
    }

    // Before the first page is in, an update asks for the pages that are in: none. It is a
    // request all the same, and the first page is loaded again after it
    @Test
    fun updateDuringTheFirstLoadIsNotDropped() {
        loads.begin(1)

        assertFalse(loads.begin(0))
        assertEquals(1, loads.end(loaded = 1))
    }

    @Test
    fun severalRequestsComeToTheFurthestPage() {
        loads.begin(2)
        loads.begin(2)
        loads.begin(3)
        loads.begin(2)

        assertEquals(3, loads.end(loaded = 2))
    }

    @Test
    fun resetLeavesNoLoadRunningAndNothingAskedFor() {
        loads.begin(1)
        loads.begin(2)
        loads.reset()

        assertTrue(loads.begin(1))
        assertNull(loads.end(loaded = 1))
    }
}
