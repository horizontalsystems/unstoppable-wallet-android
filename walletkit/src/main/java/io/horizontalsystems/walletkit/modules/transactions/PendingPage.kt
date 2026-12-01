package io.horizontalsystems.walletkit.modules.transactions

import java.util.concurrent.atomic.AtomicInteger

/**
 * The page of the history that was asked for while another load was running, to be loaded when
 * that load ends.
 *
 * The page is kept, not only the fact that something was asked for: loading the page that has
 * just come in again would leave a request for the next one unanswered. A list that shows no
 * rows cannot be scrolled to ask a second time.
 */
internal class PendingPage {
    private val asked = AtomicInteger(NONE)

    /** Several requests come to the furthest page among them. */
    fun ask(page: Int) {
        asked.accumulateAndGet(page, ::maxOf)
    }

    /**
     * The page to load now that the page [loaded] is in, or null when nothing was asked for
     * meanwhile. Never a page before [loaded]: a request for an update of the history was
     * made when fewer pages were in.
     */
    fun take(loaded: Int): Int? =
        asked.getAndSet(NONE).takeIf { it != NONE }?.let { maxOf(it, loaded) }

    private companion object {
        const val NONE = 0
    }
}
