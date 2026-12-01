package io.horizontalsystems.walletkit.modules.transactions

/**
 * Which load of the history is running, and which page was asked for meanwhile.
 *
 * One load runs at a time. A request that comes while one is running is kept as a page, to be
 * loaded when that load ends: loading the page that has just come in again would leave a
 * request for the next one unanswered, and a list that shows no rows cannot be scrolled to ask
 * a second time.
 *
 * Seeing that a load is running and leaving the request for it are one step, as are ending a
 * load and taking the request up. A request can therefore not be left behind by a load that
 * ends in between.
 */
internal class PageLoads {
    private var loading = false
    private var asked = NONE

    /**
     * True when the caller is to load [page] now. False when a load is running: the page is
     * kept, and [end] gives it to that load. Several requests come to the furthest page.
     */
    @Synchronized
    fun begin(page: Int): Boolean {
        val start = !loading
        if (start) loading = true else asked = maxOf(asked, page)
        return start
    }

    /**
     * The running load is over, with [loaded] pages in. Returns the page to load next, whose
     * load counts as begun, or null when nothing was asked for. Never a page before [loaded]:
     * a request for an update of the history was made when fewer pages were in.
     */
    @Synchronized
    fun end(loaded: Int): Int? {
        val next = asked.takeIf { it != NONE }?.let { maxOf(it, loaded) }
        asked = NONE
        loading = next != null
        return next
    }

    /** No load is running and nothing is asked for, as when the adapters are replaced. */
    @Synchronized
    fun reset() {
        loading = false
        asked = NONE
    }

    private companion object {
        // Not a page: before the first page is in, an update asks for page 0
        const val NONE = -1
    }
}
