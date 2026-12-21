package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.thorchainkit.models.Transaction
import io.horizontalsystems.thorchainkit.transaction.BondMemo

/**
 * Bonds and unbonds this wallet sent whose outcome the chain has not told yet.
 *
 * The kit notes a transaction down when it broadcasts it, also when the answer was lost and the
 * transaction only may have gone out. Until the indexer reports it or the node says it failed,
 * a second one to the same node is not a retry but a second transaction: bonded twice, the
 * RUNE cannot be taken back while the node is active (checklist TX-4). The form that showed the
 * first one's outcome may be long closed, so the rule is read from the wallet's history.
 */
object ThorchainUnsettledBonds {

    // The kit gives up on a transaction the node does not know after half an hour. One the node
    // has but the indexer does not report, as in an indexer outage, would stay pending for as
    // long as the outage lasts; by then the node's own figures show what became of it.
    private const val HOLD_SECONDS = 60 * 60L

    /**
     * True when [pending], the wallet's pending transactions, hold one of its own to
     * [nodeAddress] sent within the last hour before [now], in seconds.
     */
    fun exists(pending: List<Transaction>, nodeAddress: String, now: Long): Boolean = pending.any {
        it.isSentLocally &&
            it.timestamp > now - HOLD_SECONDS &&
            (it.type == Transaction.TYPE_BOND || it.type == Transaction.TYPE_UNBOND) &&
            BondMemo.parse(it.memo)?.nodeAddress == nodeAddress
    }
}
