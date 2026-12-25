package io.horizontalsystems.walletkit.modules.crosspay

import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailedException
import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailure

/**
 * Remembers the preview a commit has consumed. A preview's token is good for one commit, whether
 * that commit creates an order or fails, and the screen keeps the preview's numbers while its
 * replacement loads. Until the replacement is there Send stays closed: a press would cancel the
 * request for it and commit the used token again.
 *
 * Nothing has to be cleared. The preview is told by identity, so the one that takes its place is
 * open for a send from the moment it is on screen.
 */
internal class CrossPaySpentPreview {
    @Volatile
    private var spent: Any? = null

    fun mark(preview: Any?) {
        spent = preview
    }

    /** False for no preview at all: there is nothing to send then, which is not this class's to say. */
    fun isSpent(preview: Any?): Boolean = preview != null && preview === spent

    /**
     * For the start of a send. Checked there and not only by the button, which follows the
     * screen's state a moment late.
     *
     * @throws SwapCommitFailedException as for a preview the server found expired: nothing was
     * sent and a fresh preview is being loaded, so the screen shows a passing notice.
     */
    fun requireFresh(preview: Any) {
        if (isSpent(preview)) throw SwapCommitFailedException(SwapCommitFailure.RefreshRequired)
    }
}
