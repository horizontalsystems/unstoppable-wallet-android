package io.horizontalsystems.walletkit.core.adapters

import kotlinx.coroutines.flow.Flow
import java.math.BigDecimal

/**
 * What the bond form needs from the wallet's THORChain adapter.
 *
 * An interface so the form's rules can be tested without a kit, a database and a network behind
 * them: [ThorchainAdapter] is the only implementation the app has.
 */
interface IThorchainBondAdapter {
    val availableBalance: BigDecimal
    val fee: BigDecimal
    val bonds: List<ThorchainBond>
    val balanceUpdatedFlow: Flow<Unit>

    /** Emits when the wallet's history changed: a sent transaction was confirmed, failed or added. */
    val transactionsUpdatedFlow: Flow<Unit>

    /**
     * True while a bond or an unbond this wallet sent to the node is neither confirmed nor failed.
     * Reads the stored history: not to be called on the main thread.
     */
    fun hasUnsettledBond(nodeAddress: String): Boolean

    /** Null when the address is not a node. */
    suspend fun nodeInfo(nodeAddress: String): ThorchainNode?
    suspend fun bond(nodeAddress: String, amount: BigDecimal): String

    /** Amount zero returns the whole bond. */
    suspend fun unbond(nodeAddress: String, amount: BigDecimal): String
}
