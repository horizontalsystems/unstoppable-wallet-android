package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.models.NodeStatus
import io.horizontalsystems.walletkit.core.adapters.ThorchainBond
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainHiddenNodes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class ThorchainHiddenNodesTest {

    private val dead = "thor1dead"
    private val partner = "thor1partner"
    private val bonded = "thor1bonded"

    private fun bond(nodeAddress: String, amount: String) =
        ThorchainBond(nodeAddress, BigDecimal(amount), NodeStatus.Standby)

    @Test
    fun onlyANodeWithNoBond_canBeHidden() {
        assertTrue(ThorchainHiddenNodes.canHide(bond(dead, "0")))
        assertTrue(ThorchainHiddenNodes.canHide(bond(dead, "0.00000000")))
        assertFalse(ThorchainHiddenNodes.canHide(bond(bonded, "0.00000001")))
    }

    // bonded RUNE is part of the balance: a stored choice never takes it off the page
    @Test
    fun aNodeHoldingABond_isShown_evenIfItWasHidden() {
        val hidden = setOf(dead, bonded)

        assertTrue(ThorchainHiddenNodes.isHidden(bond(dead, "0"), hidden))
        assertFalse(ThorchainHiddenNodes.isHidden(bond(bonded, "3"), hidden))
        assertFalse(ThorchainHiddenNodes.isHidden(bond(partner, "0"), hidden))
    }

    @Test
    fun bondingToAHiddenNode_bringsItBackForGood() {
        val hidden = setOf(dead, partner)

        val afterBond = ThorchainHiddenNodes.withoutBonded(hidden, listOf(bond(dead, "0"), bond(partner, "5")))
        assertEquals(setOf(dead), afterBond)

        // the bond is returned later: the node is not hidden again
        assertFalse(ThorchainHiddenNodes.isHidden(bond(partner, "0"), afterBond))
    }

    // the list can be short while it loads; the choice must outlive that
    @Test
    fun aHiddenNodeMissingFromTheList_staysHidden() {
        val hidden = setOf(dead, partner)

        assertEquals(hidden, ThorchainHiddenNodes.withoutBonded(hidden, emptyList()))
        assertEquals(hidden, ThorchainHiddenNodes.withoutBonded(hidden, listOf(bond(dead, "0"))))
    }
}
