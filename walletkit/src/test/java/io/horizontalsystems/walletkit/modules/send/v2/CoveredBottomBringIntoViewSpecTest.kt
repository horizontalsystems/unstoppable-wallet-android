package io.horizontalsystems.walletkit.modules.send.v2

import org.junit.Assert.assertEquals
import org.junit.Test

class CoveredBottomBringIntoViewSpecTest {

    private var covered = 200
    private val spec = CoveredBottomBringIntoViewSpec { covered }

    @Test
    fun itemAboveTheOverlay_staysWhereItIs() {
        assertEquals(0f, spec.calculateScrollDistance(offset = 300f, size = 50f, containerSize = 1000f))
    }

    @Test
    fun itemBehindTheOverlay_scrollsUntilItsBottomMeetsTheOverlayTop() {
        // Fits in the container (850 + 50 <= 1000) but lies under the overlay, which starts at 800
        assertEquals(100f, spec.calculateScrollDistance(offset = 850f, size = 50f, containerSize = 1000f))
    }

    @Test
    fun itemAboveTheContainer_scrollsBackToTheTop() {
        assertEquals(-40f, spec.calculateScrollDistance(offset = -40f, size = 50f, containerSize = 1000f))
    }

    @Test
    fun coveredHeightIsReadOnEachRequest() {
        covered = 0
        assertEquals(0f, spec.calculateScrollDistance(offset = 850f, size = 50f, containerSize = 1000f))
        covered = 400
        assertEquals(300f, spec.calculateScrollDistance(offset = 850f, size = 50f, containerSize = 1000f))
    }

    @Test
    fun overlayTallerThanTheContainer_bringsTheItemToTheTop() {
        covered = 1500
        assertEquals(10f, spec.calculateScrollDistance(offset = 10f, size = 50f, containerSize = 1000f))
    }
}
