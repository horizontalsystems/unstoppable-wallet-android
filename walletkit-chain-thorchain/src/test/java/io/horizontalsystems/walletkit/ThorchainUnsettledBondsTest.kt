package io.horizontalsystems.walletkit

import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.walletkit.modules.thorchainbond.ThorchainUnsettledBonds
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThorchainUnsettledBondsTest {

    private val node = "thor1wd59r6pn0fdaxpu2vcgjypfzr9qh34rhml07ns"
    private val otherNode = "thor10czf2s89h79fsjmqqck85cdqeq536hw5ngz4lt"

    private val sentAt = 1_766_000_000L
    private val now = sentAt + 60

    // as the kit notes a transaction down when it broadcasts it
    private fun sent(type: String, memo: String?) =
        Transaction.sent("AB12", sentAt, type, memo, emptyList(), emptyList())

    @Test
    fun aBondOrUnbondJustSentToTheNode_isUnsettled() {
        assertTrue(ThorchainUnsettledBonds.exists(listOf(sent(Transaction.TYPE_BOND, "BOND:$node")), node, now))
        assertTrue(ThorchainUnsettledBonds.exists(listOf(sent(Transaction.TYPE_UNBOND, "UNBOND:$node:0")), node, now))
    }

    @Test
    fun whatDoesNotConcernTheNode_isNot() {
        assertFalse(ThorchainUnsettledBonds.exists(emptyList(), node, now))
        assertFalse(ThorchainUnsettledBonds.exists(listOf(sent(Transaction.TYPE_BOND, "BOND:$otherNode")), node, now))
        // an ordinary transfer, whatever its memo says
        assertFalse(ThorchainUnsettledBonds.exists(listOf(sent(Transaction.TYPE_SEND, "BOND:$node")), node, now))
        assertFalse(ThorchainUnsettledBonds.exists(listOf(sent(Transaction.TYPE_SEND, null)), node, now))
    }

    // Midgard's record of a pending action carries its block: it is on the chain, and the
    // node's bond already says what it did
    @Test
    fun aPendingRecordTheIndexerReported_isNot() {
        val reported = sent(Transaction.TYPE_BOND, "BOND:$node").copy(blockHeight = 29_000_000)

        assertFalse(ThorchainUnsettledBonds.exists(listOf(reported), node, now))
    }

    // an indexer outage must not hold the form for as long as it lasts
    @Test
    fun aTransactionSentOverAnHourAgo_noLongerHolds() {
        val pending = listOf(sent(Transaction.TYPE_BOND, "BOND:$node"))

        assertTrue(ThorchainUnsettledBonds.exists(pending, node, now = sentAt + 59 * 60))
        assertFalse(ThorchainUnsettledBonds.exists(pending, node, now = sentAt + 61 * 60))
    }
}
