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

    /** Null when the address is not a node. */
    suspend fun nodeInfo(nodeAddress: String): ThorchainNode?
    suspend fun bond(nodeAddress: String, amount: BigDecimal): String

    /** Amount zero returns the whole bond. */
    suspend fun unbond(nodeAddress: String, amount: BigDecimal): String
}
