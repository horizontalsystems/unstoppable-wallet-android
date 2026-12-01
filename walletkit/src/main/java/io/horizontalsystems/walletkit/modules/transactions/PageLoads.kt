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
 *
 * A load is begun for the history as it is then. When the history is replaced ([reset]), a
 * load that is still running belongs to the old one: what it brings is not the history any
 * more, and its end must not touch the loads of the new one.
 */
internal class PageLoads {
    private var history = 0
    private var loading = false
    private var asked = NONE

    /**
     * The history the caller is to load [page] of now, or null when a load is running: the
     * page is kept, and [end] gives it to that load. Several requests come to the furthest
     * page.
     */
    @Synchronized
    fun begin(page: Int): Int? {
        val start = !loading
        if (start) loading = true else asked = maxOf(asked, page)
        return history.takeIf { start }
    }

    /** Whether a load begun for [history] still loads the history there is. */
    @Synchronized
    fun isCurrent(history: Int): Boolean = history == this.history

    /**
     * The load begun for [history] is over, with [loaded] pages in. Returns the page to load
     * next, whose load counts as begun, or null when nothing was asked for. Never a page
     * before [loaded]: a request for an update of the history was made when fewer pages
     * were in. Null, and nothing changed, for a load of a history that was replaced.
     */
    @Synchronized
    fun end(history: Int, loaded: Int): Int? {
        if (history != this.history) return null

        val next = asked.takeIf { it != NONE }?.let { maxOf(it, loaded) }
        asked = NONE
        loading = next != null
        return next
    }

    /** The history is replaced: no load of the new one is running and nothing is asked for. */
    @Synchronized
    fun reset() {
        history++
        loading = false
        asked = NONE
    }

    private companion object {
        // Not a page: before the first page is in, an update asks for page 0
        const val NONE = -1
    }
}
