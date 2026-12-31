package io.horizontalsystems.walletkit.modules.send

import androidx.annotation.StringRes
import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.App
import io.horizontalsystems.walletkit.core.IAdapter
import io.horizontalsystems.walletkit.core.chain.ChainPlugin
import io.horizontalsystems.walletkit.core.chain.ChainRegistry
import io.horizontalsystems.walletkit.core.chain.NodeError
import io.horizontalsystems.walletkit.core.chain.NodeSwitchUnfinishedException
import io.horizontalsystems.walletkit.entities.transactionrecords.TransactionRecord
import io.horizontalsystems.walletkit.modules.transactions.FilterTransactionType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import timber.log.Timber
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** The chain is being moved to another node, and the send service cannot follow it yet. */
class NodeSwitchInProgressException : Exception("The chain is being moved to another node")

/**
 * What a confirmation screen does when the chain's node fails a fee estimate or a send, on a
 * chain that syncs from one node at a time (Monero, Zcash, Zano).
 *
 * A failure known to come before the broadcast sent nothing, so the chain is moved to another
 * node and the screen estimates again there; the user reviews and sends again. A failure that
 * may have delivered the transaction is never retried, because a second send could pay twice:
 * the screen says so and calls [confirmDelivery], which changes the node and looks for the
 * transfer in the wallet's list there.
 *
 * The node is changed at most once per screen. A second failure is shown as it is.
 */
class SendNodeFailover(
    private val token: Token,
    private val classify: (Throwable) -> NodeError?,
    private val switchNode: suspend (Token) -> String?,
    private val backgroundScope: CoroutineScope,
    // The ids of the newest transfers the wallet lists as sent, on the node the chain runs on now
    private val sentTransferIds: suspend () -> List<String> = { emptyList() },
    private val lookupTimeMs: Long = LOOKUP_TIME_MS,
    private val lookupIntervalMs: Long = LOOKUP_INTERVAL_MS,
    private val now: () -> Long = System::currentTimeMillis,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    // The adapter the chain runs on now; a node change replaces it
    private val currentAdapter: () -> Any? = { null },
    // Whether the chain has another node to be moved to at all
    private val switchesNode: Boolean = true,
    // Whether the chain's nodes hold the transaction with this id, asked of them directly
    private val sentOnChain: suspend (String) -> Boolean = { false },
) {
    /**
     * What the screen says while [confirmDelivery] looks for the transfer, on a chain that is
     * moved to another node for that: the wallet has to sync there, which takes a while.
     *
     * Null on a chain that is not moved. There the lookup asks the nodes directly and is over
     * in seconds, most often with the transfer found, so the screen stays in its sending
     * state and shows a warning only if the transfer is not found.
     */
    @get:StringRes
    val checkingText: Int?
        get() = if (switchesNode) R.string.Send_MaybeSent_Checking else null

    sealed class Outcome {
        /** Not a node failure, or no other node to move to: the error stands as it is. */
        object Unhandled : Outcome()

        /**
         * Nothing was sent and the chain now runs on [nodeName]. The adapter was rebuilt, so the
         * send service must be created again and the transfer estimated again.
         */
        data class Switched(val nodeName: String) : Outcome()

        /**
         * The transaction may have reached the network. It must not be sent again from here;
         * [confirmDelivery] finds out what can be found out.
         *
         * @param transactionHash the transaction's id, when the chain named it.
         * @param partlySent a part of the transfer is out and the rest was refused.
         */
        data class MaybeSent(val transactionHash: String? = null, val partlySent: Boolean = false) : Outcome()
    }

    sealed class Delivery {
        /** The wallet lists the transfer: it was sent. */
        data class Found(val transactionHash: String) : Delivery()

        /**
         * The wallet does not list it. [nodeName] is the node the chain was moved to to look,
         * null if it was not moved. It may still have been sent.
         */
        data class NotFound(val nodeName: String?) : Delivery()
    }

    private val switched = AtomicBoolean(false)

    // A node change whose new adapter was not there in time: the node moved to, and the
    // adapter that was in use, which the screen's send service still holds
    private class UnfinishedSwitch(val nodeName: String, val staleAdapter: Any?)

    private val unfinishedSwitch = AtomicReference<UnfinishedSwitch?>(null)

    /**
     * [moveChain] is false for a screen that cannot replace its send service after a node
     * change. There a failure before the broadcast stands as it is, and the chain stays on its
     * node; a failure that may have delivered the transaction is told apart all the same.
     */
    suspend fun handle(error: Throwable, moveChain: Boolean = true): Outcome {
        val nodeError = classify(error)
        return when {
            nodeError == null -> Outcome.Unhandled
            !nodeError.preBroadcast -> Outcome.MaybeSent(nodeError.transactionHash, nodeError.partlySent)
            !moveChain -> Outcome.Unhandled
            !switched.compareAndSet(false, true) -> Outcome.Unhandled
            else -> switchForCaller() ?: Outcome.Unhandled
        }
    }

    // The chain is moved to the end whether or not the caller waits that long. A caller that
    // is cancelled meanwhile, as a quote that another one replaces, would leave the chain on
    // another node and the screen's send service on the adapter that was stopped, with nothing
    // to say so. So the node change is recorded by the move itself, and stays recorded until
    // the send service has followed it: see adopt
    private suspend fun switchForCaller(): Outcome.Switched? {
        // Before the move starts, and replaced by its outcome in one step when it ends: there
        // is no moment at which a move is neither running nor recorded
        unfollowed.set(Unfollowed.Moving)
        val moving = backgroundScope.async {
            val switched = switchQuietly()?.let { Outcome.Switched(it) }
            unfollowed.set(switched?.let { Unfollowed.Moved(it) })
            switched
        }
        return moving.await()
    }

    /**
     * A node change that [handle] reported as [Outcome.Unhandled] because the chain's new
     * adapter was not there in time, once that adapter is there. Until the screen acts on it,
     * its send service holds the adapter that was stopped. Given once.
     */
    fun lateSwitch(): Outcome.Switched? =
        unfinishedSwitch.get()
            ?.takeIf { unfinished ->
                val adapter = currentAdapter()
                adapter != null && adapter !== unfinished.staleAdapter
            }
            // claimed by one caller only: two that ask at once must not both replace the service
            ?.takeIf { unfinished -> unfinishedSwitch.compareAndSet(unfinished, null) }
            ?.let { unfinished -> Outcome.Switched(unfinished.nodeName) }

    /** What became of a node change the screen had not followed: see [adoptPendingSwitch]. */
    sealed class Adoption {
        /** There was none. */
        object None : Adoption()

        /** The send service was replaced; the chain runs on [nodeName]. */
        data class Adopted(val nodeName: String) : Adoption()

        /**
         * The send service could not be replaced and still holds the adapter that was stopped:
         * nothing may be estimated or sent through it. The change is kept for the next call.
         */
        data class Failed(val error: Throwable) : Adoption()
    }

    // A node change the screen's send service has not followed yet
    private sealed class Unfollowed {
        /** The chain is being moved. The move goes on when the caller of [handle] is cancelled. */
        object Moving : Unfollowed()

        /** The chain was moved: the change has just been made, or replacing the service failed. */
        data class Moved(val switched: Outcome.Switched) : Unfollowed()
    }

    // One value for both, so that "being moved" turns into "moved" in a single step and
    // adoptPendingSwitch reads the two together
    private val unfollowed = AtomicReference<Unfollowed?>(null)

    // One replacement at a time. A second caller, such as a swap commit that overlaps a quote,
    // waits until the first has put the new service in place: told that there is nothing to
    // follow while the service was still being replaced, it would go on with the old one
    private val adoption = Any()

    /**
     * Has the screen follow [switched]: [replaceService] puts a send service on the chain's
     * new adapter in place of the one that holds the stopped adapter. If that fails, the
     * change is kept and [adoptPendingSwitch] tries again. Returns what it failed with, or
     * null when the service was replaced.
     */
    fun adopt(switched: Outcome.Switched, replaceService: () -> Unit): Throwable? = synchronized(adoption) {
        try {
            replaceService()
            val state = unfollowed.get()
            if (state == Unfollowed.Moved(switched)) unfollowed.compareAndSet(state, null)
            null
        } catch (e: CancellationException) {
            throw e
        } catch (expected: Throwable) {
            unfollowed.set(Unfollowed.Moved(switched))
            expected
        }
    }

    /**
     * Has the screen follow a node change it has not followed yet: one whose send service
     * could not be replaced, or one that finished after the screen stopped waiting
     * ([lateSwitch]). To be called before anything is estimated or sent; on
     * [Adoption.Failed] the caller must do neither.
     *
     * A node change whose adapter is not there yet is a failure too: there is nothing to put a
     * new send service on, and the one in use holds the adapter that was stopped. So is a
     * node change that is still being made, after the caller that asked for it was cancelled.
     */
    fun adoptPendingSwitch(replaceService: () -> Unit): Adoption = synchronized(adoption) {
        when (val state = unfollowed.get()) {
            // The caller of handle was cancelled and the chain is still being moved
            Unfollowed.Moving -> Adoption.Failed(NodeSwitchInProgressException())
            is Unfollowed.Moved -> follow(state.switched, replaceService)
            null -> lateSwitch()?.let { follow(it, replaceService) }
                ?: unfinishedSwitch.get()?.let { Adoption.Failed(NodeSwitchUnfinishedException(it.nodeName)) }
                ?: Adoption.None
        }
    }

    private fun follow(switched: Outcome.Switched, replaceService: () -> Unit): Adoption =
        adopt(switched, replaceService)?.let { Adoption.Failed(it) } ?: Adoption.Adopted(switched.nodeName)

    /**
     * After [Outcome.MaybeSent]: moves the chain to another node, where the wallet syncs and
     * shows what happened, and looks there for the transfer.
     *
     * [transactionHash] is the id of the transfer, when the chain named it. Only that
     * transfer counts. It is looked for in the wallet's list and asked of the chain's nodes,
     * where the chain can do that: the list may lag behind, or not move at all while its
     * node does not answer.
     *
     * A transfer the chain did not name is not looked for. Its amount and time would be all
     * there is to go by, and another payment of the same amount, made elsewhere a moment
     * before, would pass for it. The chain is still moved, and the user is left to check the
     * history.
     *
     * [partlySent] is a transfer of several transactions of which a later one was refused
     * after an earlier one was taken. Nothing is looked for then, and the transfer is never
     * reported as found.
     *
     * The node is changed even if the caller stops waiting, as when the screen is closed.
     */
    suspend fun confirmDelivery(transactionHash: String? = null, partlySent: Boolean = false): Delivery {
        // A transaction of the transfer that is out is only a part of it: finding one would
        // not show that the transfer was sent. Nothing is looked for, so the chain is not
        // moved for it either; a node that has stopped answering is left by Auto-Select.
        if (partlySent) return Delivery.NotFound(null)

        val nodeName = if (switched.compareAndSet(false, true)) {
            backgroundScope.async { switchQuietly() }.await()
        } else {
            null
        }
        val found = transactionHash?.let { deliveredTransfer(it) }
        // Only a transfer that was looked for can be said not to be on the new node
        return found?.let { Delivery.Found(it) } ?: Delivery.NotFound(nodeName.takeIf { transactionHash != null })
    }

    // Looks until the wallet lists the transfer, or a node has it, or the lookup time is over.
    // Gives the transfer's id as the wallet lists it.
    private suspend fun deliveredTransfer(transactionHash: String): String? {
        val deadline = now() + lookupTimeMs
        while (true) {
            val found = sentTransferIdsOrNull()?.firstOrNull { it.equals(transactionHash, ignoreCase = true) }
                ?: transactionHash.takeIf { sentOnChainOrNot(it) }
            if (found != null || now() >= deadline) return found
            wait(lookupIntervalMs)
        }
    }

    // Nodes that cannot be asked do not have it, as far as anyone knows
    private suspend fun sentOnChainOrNot(transactionHash: String): Boolean = try {
        sentOnChain(transactionHash)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        false
    }

    // A list that cannot be read is a list that is not known
    private suspend fun sentTransferIdsOrNull(): List<String>? = try {
        sentTransferIds()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Throwable) {
        null
    }

    private suspend fun switchQuietly(): String? = try {
        val adapterBefore = currentAdapter()
        try {
            switchNode(token)
        } catch (e: NodeSwitchUnfinishedException) {
            unfinishedSwitch.set(UnfinishedSwitch(e.nodeName, adapterBefore))
            null
        }
    } catch (e: CancellationException) {
        throw e
    } catch (expected: Throwable) {
        // Whatever the node change fails with, the send's own error is what the user is shown
        Timber.e(expected, "Node switch for a send failed on %s", token.blockchainType.uid)
        null
    }

    companion object {
        private val backgroundScope = CoroutineScope(Dispatchers.Default)

        // The node change ends with a synced wallet, so the transfer is listed soon after
        private const val LOOKUP_TIME_MS = 15_000L
        private const val LOOKUP_INTERVAL_MS = 1_000L

        // The transfer looked for is the newest one
        private const val SENT_LIST_SIZE = 20

        /**
         * [classifyOwn] is asked before the chain, for a screen whose transaction does not go
         * out through the chain's own node, so that the chain cannot know its failures.
         */
        fun forToken(token: Token, classifyOwn: (Throwable) -> NodeError? = { null }): SendNodeFailover {
            val plugin = ChainRegistry[token.blockchainType]
            return SendNodeFailover(
                token = token,
                classify = { error -> classifyOwn(error) ?: plugin?.classifyNodeError(error) },
                switchNode = { plugin?.failoverForSend(it) },
                backgroundScope = backgroundScope,
                sentTransferIds = { sentTransferIds(token, plugin) },
                currentAdapter = { App.adapterManager.getAdapterForToken<IAdapter>(token) },
                switchesNode = plugin?.switchesNodeForSend ?: false,
                sentOnChain = { hash -> plugin?.isTransactionSent(hash) ?: false },
            )
        }

        // Read anew on every call: the chain's adapter is rebuilt when its node changes
        private suspend fun sentTransferIds(token: Token, plugin: ChainPlugin?): List<String> =
            App.walletManager.activeWallets.firstOrNull { it.token == token }
                ?.let { App.transactionAdapterManager.getAdapter(it.transactionSource) }
                ?.getTransactions(null, token, SENT_LIST_SIZE, FilterTransactionType.Outgoing, null)
                ?.let { records -> idsOfTransfersThatAreOut(records) { plugin?.listedTransferIsOut(it) ?: true } }
                ?: emptyList()

        /**
         * The ids of the listed transfers that show a send as delivered. One the wallet lists
         * as failed was not delivered, and one [isOut] turns down is only the wallet's own
         * copy of a transaction that no node is known to have taken.
         */
        internal fun idsOfTransfersThatAreOut(
            records: List<TransactionRecord>,
            isOut: (TransactionRecord) -> Boolean,
        ): List<String> =
            records.filter { !it.failed && isOut(it) }.map { it.transactionHash }
    }
}
