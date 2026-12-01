package io.horizontalsystems.walletkit.modules.transactions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PageLoadsTest {

    private val loads = PageLoads()

    // A load that was begun, for the history it was begun for
    private fun begun(page: Int): Int = loads.begin(page) ?: error("a load is running")

    @Test
    fun firstRequestLoadsAtOnce() {
        val history = begun(1)

        assertNull(loads.end(history, loaded = 1))
    }

    // The update of a list that shows only hidden transfers asks for the next page while the
    // page it has just seen is still being finished. That request must not turn into a second
    // load of the same page: nothing would be new in it, and nobody would ask again
    @Test
    fun nextPageAskedForDuringALoadIsLoadedAfterIt() {
        val history = begun(2)

        assertNull(loads.begin(3))
        assertEquals(3, loads.end(history, loaded = 2))
    }

    // The load that end() hands on is running: a request that comes now is queued behind it
    // and is not left without a load to take it up
    @Test
    fun requestAfterALoadWasHandedOnIsQueuedBehindThatLoad() {
        val history = begun(1)
        loads.begin(2)
        assertEquals(2, loads.end(history, loaded = 1))

        assertNull(loads.begin(3))
        assertEquals(3, loads.end(history, loaded = 2))
        assertNull(loads.end(history, loaded = 3))
    }

    // Once a load has ended with nothing asked for, the next request starts a load itself
    @Test
    fun requestAfterTheLastLoadEndedLoadsAtOnce() {
        loads.end(begun(1), loaded = 1)

        assertNotNull(loads.begin(2))
    }

    // An update of the history asks for the pages that were in when it came
    @Test
    fun updateAskedForDuringALoadReloadsWhatIsInByThen() {
        val history = begun(2)
        loads.begin(1)

        assertEquals(2, loads.end(history, loaded = 2))
    }

    // Before the first page is in, an update asks for the pages that are in: none. It is a
    // request all the same, and the first page is loaded again after it
    @Test
    fun updateDuringTheFirstLoadIsNotDropped() {
        val history = begun(1)

        assertNull(loads.begin(0))
        assertEquals(1, loads.end(history, loaded = 1))
    }

    @Test
    fun severalRequestsComeToTheFurthestPage() {
        val history = begun(2)
        loads.begin(2)
        loads.begin(3)
        loads.begin(2)

        assertEquals(3, loads.end(history, loaded = 2))
    }

    // The adapters are replaced while a load is running. That load belongs to the history
    // that is gone: its records are not taken, and its end neither stops the load of the new
    // history nor takes the page that was asked of it
    @Test
    fun loadOfAReplacedHistoryLeavesTheNewOneAlone() {
        val old = begun(2)
        loads.reset()

        val new = begun(1)
        loads.begin(2)

        assertFalse(loads.isCurrent(old))
        assertTrue(loads.isCurrent(new))
        assertNull(loads.end(old, loaded = 2))
        // the new history's load is still running, with its request kept
        assertNull(loads.begin(1))
        assertEquals(2, loads.end(new, loaded = 1))
    }

    @Test
    fun replacedHistoryStartsWithNoLoadRunningAndNothingAskedFor() {
        begun(1)
        loads.begin(2)
        loads.reset()

        val history = begun(1)
        assertNull(loads.end(history, loaded = 1))
    }
}
