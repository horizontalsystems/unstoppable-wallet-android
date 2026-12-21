package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.models.NodeStatus
import io.horizontalsystems.walletkit.modules.thorchainbond.title
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class ThorchainNodeStatusTextTest {

    // "Whitelisted" is THORChain's name for a node that is registered but not a validator. It is
    // never shown: beside a node that has just whitelisted the wallet it reads as the wallet's
    // own standing.
    @Test
    fun aRegisteredNodeAndOneOnStandby_readTheSame() {
        assertEquals(R.string.Thorchain_Bond_Status_NotActive, NodeStatus.Whitelisted.title)
        assertEquals(NodeStatus.Whitelisted.title, NodeStatus.Standby.title)
    }

    // each tells the provider something different: earning, about to (bonding closed), not
    // earning, switched off, not known yet
    @Test
    fun theOtherStatuses_eachHaveTheirOwnLabel() {
        val labels = listOf(NodeStatus.Active, NodeStatus.Ready, NodeStatus.Standby, NodeStatus.Disabled, NodeStatus.Unknown)
            .map { it.title }

        assertEquals(labels.size, labels.toSet().size)
        assertEquals(R.string.Thorchain_Bond_Status_Active, NodeStatus.Active.title)
        assertNotEquals(NodeStatus.Active.title, NodeStatus.Ready.title)
    }
}
