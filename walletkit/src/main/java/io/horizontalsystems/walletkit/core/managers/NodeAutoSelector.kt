package io.horizontalsystems.walletkit.core.managers

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds

/**
 * Auto-Select for a chain that syncs from one node at a time: probes the candidate nodes and
 * moves the chain to another one, at startup and when the current node has stopped working.
 * Moving rebuilds the chain's kit, which [switchTo] triggers by saving the node.
 *
 * @param probe probes every candidate; an empty list when probing is not available yet.
 * @param startupChoice the node to move to at startup, or null to stay on [current].
 * @param lagThreshold how many blocks behind the best a node may be and still be picked.
 */
class NodeAutoSelector<T>(
    private val isEnabled: () -> Boolean,
    private val current: () -> T,
    private val probe: suspend () -> List<SourceProbe<T>>,
    private val switchTo: (T) -> Unit,
    private val startupChoice: (current: T, probes: List<SourceProbe<T>>) -> T?,
    private val lagThreshold: Long = Long.MAX_VALUE,
    private val timeout: Duration = PROBE_TIMEOUT,
) {
    private val reselectMutex = Mutex()

    /**
     * The startup pick. The chain's adapter has already started on the stored node and is not
     * waited on; a switch rebuilds it once. Any probe failure keeps the stored node.
     *
     * @param isInUse whether the chain has a wallet. A chain that has none is not probed: the
     * probe would show the device's address to every node, for a chain the user does not hold.
     */
    suspend fun pickOnStartup(isInUse: suspend () -> Boolean = { true }) {
        if (!isEnabled()) return
        if (!isInUse()) return
        // Asking may wait for the wallets to load; the switch may have been turned off since
        if (!isEnabled()) return

        try {
            // Capped so a probe that never returns cannot hold the startup hooks.
            withTimeoutOrNull(timeout) {
                val before = current()
                val winner = startupChoice(before, probe()) ?: return@withTimeoutOrNull
                switchIfUnchanged(before, winner)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // keep the stored node
        }
    }

    /** What [reselect] did. */
    enum class Reselection {
        /** The chain was moved to another node. */
        Switched,

        /** The probe ran and found nothing better: the current node stays. */
        Stayed,

        /**
         * Nothing was decided here: another probe is running, or the node or the setting was
         * changed while this one ran. Recovery belongs to whoever did that.
         */
        Skipped,

        /** Auto-Select is off: no node was looked at, and the node stays the user's choice. */
        Off;

        /**
         * Whether starting the chain again on its node is the recovery that is left: nothing
         * moved it, and nothing else is at work on it.
         */
        val leavesARestart: Boolean get() = this == Stayed || this == Off
    }

    /**
     * Moves to the fastest node that answers, for when the current one has died while the app
     * was running.
     *
     * @param restart starts the chain again on its node. Run when that is the recovery that is
     * left ([Reselection.leavesARestart]), and before another reselection can begin: a probe
     * started in between could move the chain while it is being restarted.
     */
    suspend fun reselect(restart: () -> Unit = {}): Reselection {
        // Not while another probe is in flight, whatever the setting says now: if Auto-Select
        // was turned off under that probe, the chain is still that probe's until it ends
        if (!reselectMutex.tryLock()) return Reselection.Skipped

        return try {
            val reselection = if (isEnabled()) moveToFastest() else Reselection.Off
            if (reselection.leavesARestart) restart()
            reselection
        } finally {
            reselectMutex.unlock()
        }
    }

    private suspend fun moveToFastest(): Reselection {
        val before = current()
        // Capped like the startup probe: one that never returned would hold the mutex forever
        // and block every later recovery. Every node failing means the device has no usable
        // network, not that the current node is bad, so nothing is switched.
        val fastest = withTimeoutOrNull(timeout) { SourceRepick.fastest(probe(), lagThreshold) }
        return when {
            // The user may have picked a node or turned Auto-Select off while the probe ran
            !isEnabled() || current() != before -> Reselection.Skipped
            fastest == null || fastest == before -> Reselection.Stayed
            // A move that was not made leaves the chain on its node, with a restart as the
            // recovery that is left
            else -> if (moved(fastest)) Reselection.Switched else Reselection.Stayed
        }
    }

    /**
     * Moves to the fastest other node that answers, for a node that failed a request (a send)
     * although it may still answer probes. A node that is behind is not moved to, and what
     * counts as behind is measured against every node that answered, the current one included.
     *
     * @return the node moved to, or null when Auto-Select is off or no other node will do.
     */
    suspend fun switchAway(): T? {
        // Not while another probe is in flight
        if (!isEnabled() || !reselectMutex.tryLock()) return null

        return try {
            val before = current()
            withTimeoutOrNull(timeout) { probe() }
                ?.let { SourceRepick.fastestOther(before, it, lagThreshold) }
                ?.takeIf { switchIfUnchanged(before, it) }
        } finally {
            reselectMutex.unlock()
        }
    }

    /**
     * Whether the current node fails [probeNode], for a chain whose kit cannot tell that its
     * node has died. False when Auto-Select is off or probing is not available: the node is
     * then not this class's business.
     */
    suspend fun isCurrentDown(probeNode: suspend (T) -> List<SourceProbe<T>>): Boolean {
        if (!isEnabled()) return false

        val node = current()
        // A probe that does not return in time is a node that does not answer.
        val probes = withTimeoutOrNull(timeout) { probeNode(node) }
        return probes == null || (probes.isNotEmpty() && probes.none { it.source == node && it.isHealthy })
    }

    // The user may have picked a node or turned Auto-Select off while the probe ran.
    private fun switchIfUnchanged(before: T, winner: T): Boolean {
        if (winner == before || !isEnabled() || current() != before) return false
        return moved(winner)
    }

    // [switchTo] may refuse: a node the user deleted while the probe ran is not saved again.
    // Only a chain that is on the node afterwards was moved to it.
    private fun moved(node: T): Boolean {
        switchTo(node)
        return current() == node
    }

    companion object {
        val PROBE_TIMEOUT = 8.seconds
    }
}
