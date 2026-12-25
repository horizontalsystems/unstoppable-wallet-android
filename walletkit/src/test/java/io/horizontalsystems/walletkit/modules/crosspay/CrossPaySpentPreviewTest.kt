package io.horizontalsystems.walletkit.modules.crosspay

import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailedException
import io.horizontalsystems.walletkit.modules.multiswap.SwapCommitFailure
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class CrossPaySpentPreviewTest {

    // Stands for a preview: two of the same route can be equal and are still two previews
    private data class Preview(val route: String)

    private val spentPreview = CrossPaySpentPreview()
    private val onScreen = Preview("ZEC to USDT")

    @Test
    fun previewNoCommitHasConsumedIsOpenForASend() {
        assertFalse(spentPreview.isSpent(onScreen))
        spentPreview.requireFresh(onScreen)
    }

    // From the commit until the replacement lands the screen still shows this preview
    @Test
    fun previewACommitHasConsumedIsClosedForASend() {
        spentPreview.mark(onScreen)

        assertTrue(spentPreview.isSpent(onScreen))
        try {
            spentPreview.requireFresh(onScreen)
            fail("A second commit of the same preview was let through")
        } catch (expected: SwapCommitFailedException) {
            // What the screen shows as a passing notice, not as an error sheet
            assertEquals(SwapCommitFailure.RefreshRequired, expected.failure)
        }
    }

    @Test
    fun previewThatTakesItsPlaceIsOpenAlthoughItEqualsTheSpentOne() {
        spentPreview.mark(onScreen)
        val fresh = onScreen.copy()

        assertEquals(onScreen, fresh)
        assertFalse(spentPreview.isSpent(fresh))
        spentPreview.requireFresh(fresh)
    }

    // A second commit failing too: the replacement is the spent one now
    @Test
    fun onlyThePreviewConsumedLastIsRemembered() {
        val fresh = onScreen.copy()
        spentPreview.mark(onScreen)
        spentPreview.mark(fresh)

        assertTrue(spentPreview.isSpent(fresh))
        assertFalse(spentPreview.isSpent(onScreen))
    }

    // The error screen's refresh drops the preview: nothing is on screen, so nothing is spent
    @Test
    fun noPreviewIsNeverSpent() {
        assertFalse(spentPreview.isSpent(null))

        spentPreview.mark(null)
        assertFalse(spentPreview.isSpent(null))
        assertFalse(spentPreview.isSpent(onScreen))
    }
}
