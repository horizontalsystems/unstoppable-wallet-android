package io.horizontalsystems.walletkit.modules.transactions

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingPageTest {

    private val pending = PendingPage()

    @Test
    fun nothingToLoadWhenNothingWasAskedFor() {
        assertNull(pending.take(loaded = 2))
    }

    // The update of a list that shows only hidden transfers asks for the next page while the
    // page it has just seen is still being finished. That request must not turn into a second
    // load of the same page: nothing would be new in it, and nobody would ask again
    @Test
    fun nextPageAskedForDuringALoadIsTheOneLoadedAfterIt() {
        pending.ask(3)

        assertEquals(3, pending.take(loaded = 2))
    }

    // An update of the history asks for the pages that were in when it came
    @Test
    fun updateAskedForDuringALoadReloadsWhatIsInByThen() {
        pending.ask(1)

        assertEquals(2, pending.take(loaded = 2))
    }

    @Test
    fun severalRequestsComeToTheFurthestPage() {
        pending.ask(2)
        pending.ask(3)
        pending.ask(2)

        assertEquals(3, pending.take(loaded = 2))
    }

    @Test
    fun requestIsAnsweredOnce() {
        pending.ask(3)
        pending.take(loaded = 2)

        assertNull(pending.take(loaded = 3))
    }
}
