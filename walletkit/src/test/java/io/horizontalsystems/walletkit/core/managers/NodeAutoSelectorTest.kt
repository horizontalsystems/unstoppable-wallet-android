package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.managers.NodeAutoSelector.Reselection
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import kotlin.time.Duration.Companion.milliseconds

class NodeAutoSelectorTest {

    private var enabled = true
    private var current = "a"
    private var probes: suspend () -> List<SourceProbe<String>> = { emptyList() }
    private var probeCount = 0
    private val switches = mutableListOf<String>()

    private fun up(node: String, ms: Double, height: Long = 1000) = SourceProbe(node, ms, height)
    private fun down(node: String) = SourceProbe<String>(node, null, null)

    // Leaves the current node only when it failed or is behind, as Zano does
    private val selector = NodeAutoSelector(
        isEnabled = { enabled },
        current = { current },
        probe = {
            probeCount++
            probes()
        },
        switchTo = {
            switches.add(it)
            current = it
        },
        startupChoice = { current, probes -> SourceRepick.choose(current, probes, lagThreshold = 5, switchForSpeed = false) },
        lagThreshold = 5,
        timeout = 200.milliseconds,
    )

    // Startup

    @Test
    fun startupDoesNotProbeWhenOff() = runBlocking {
        enabled = false
        probes = { listOf(down("a"), up("b", 100.0)) }

        selector.pickOnStartup()

        assertEquals(0, probeCount)
        assertTrue(switches.isEmpty())
    }

    @Test
    fun startupDoesNotProbeAChainWithoutAWallet() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }

        selector.pickOnStartup(isInUse = { false })

        assertEquals(0, probeCount)
        assertTrue(switches.isEmpty())
    }

    @Test
    fun startupProbesAChainWithAWallet() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }

        selector.pickOnStartup(isInUse = { true })

        assertEquals(1, probeCount)
        assertEquals(listOf("b"), switches)
    }

    @Test
    fun startupDoesNotAskForAWalletWhenOff() = runBlocking {
        enabled = false
        var asked = false

        selector.pickOnStartup(isInUse = { asked = true; true })

        assertFalse(asked)
        assertEquals(0, probeCount)
    }

    @Test
    fun startupDoesNotProbeWhenTurnedOffWhileWaitingForWallets() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }

        selector.pickOnStartup(isInUse = { enabled = false; true })

        assertEquals(0, probeCount)
        assertTrue(switches.isEmpty())
    }

    @Test
    fun startupLeavesADeadNode() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }

        selector.pickOnStartup()

        assertEquals(listOf("b"), switches)
    }

    @Test
    fun startupLeavesANodeThatIsBehind() = runBlocking {
        probes = { listOf(up("a", 50.0, height = 900), up("b", 400.0, height = 1000)) }

        selector.pickOnStartup()

        assertEquals(listOf("b"), switches)
    }

    @Test
    fun startupKeepsASlowerNodeThatWorks() = runBlocking {
        probes = { listOf(up("a", 3000.0), up("b", 100.0)) }

        selector.pickOnStartup()

        assertTrue(switches.isEmpty())
    }

    @Test
    fun startupKeepsTheNodeWhenProbingFails() = runBlocking {
        probes = { throw IOException("no network") }

        selector.pickOnStartup()

        assertTrue(switches.isEmpty())
    }

    @Test
    fun startupKeepsTheNodeWhenProbingTakesTooLong() = runBlocking {
        probes = {
            delay(60_000)
            listOf(down("a"), up("b", 100.0))
        }

        selector.pickOnStartup()

        assertTrue(switches.isEmpty())
    }

    @Test
    fun startupKeepsTheNodeWhenProbingIsNotAvailable() = runBlocking {
        selector.pickOnStartup()

        assertTrue(switches.isEmpty())
    }

    @Test
    fun nodePickedByTheUserDuringTheProbeIsKept() = runBlocking {
        probes = {
            current = "c"
            listOf(down("a"), up("b", 100.0))
        }

        selector.pickOnStartup()

        assertTrue(switches.isEmpty())
        assertEquals("c", current)
    }

    @Test
    fun switchTurnedOffDuringTheProbeIsRespected() = runBlocking {
        probes = {
            enabled = false
            listOf(down("a"), up("b", 100.0))
        }

        assertEquals(Reselection.Skipped, selector.reselect())
        assertTrue(switches.isEmpty())
    }

    // Reselect

    @Test
    fun reselectDoesNothingWhenOff() = runBlocking {
        enabled = false
        probes = { listOf(down("a"), up("b", 100.0)) }

        assertEquals(Reselection.Off, selector.reselect())
        assertEquals(0, probeCount)
    }

    // A sync that stalled for good is started again on its node when nothing moved it and
    // nothing else is at work: also on a node the user picked, with Auto-Select off
    @Test
    fun aRestartIsLeftWhenTheNodeStayedOrAutoSelectIsOff() {
        assertEquals(true, Reselection.Stayed.leavesARestart)
        assertEquals(true, Reselection.Off.leavesARestart)
        assertEquals(false, Reselection.Switched.leavesARestart)
        assertEquals(false, Reselection.Skipped.leavesARestart)
    }

    @Test
    fun reselectMovesToTheFastestNodeThatAnswers() = runBlocking {
        probes = { listOf(down("a"), up("b", 900.0), up("c", 300.0)) }

        assertEquals(Reselection.Switched, selector.reselect())
        assertEquals(listOf("c"), switches)
    }

    @Test
    fun reselectNeverPicksANodeThatIsBehind() = runBlocking {
        probes = { listOf(down("a"), up("b", 10.0, height = 900), up("c", 800.0, height = 1000)) }

        assertEquals(Reselection.Switched, selector.reselect())
        assertEquals(listOf("c"), switches)
    }

    @Test
    fun reselectReportsNoSwitchWhenTheCurrentNodeIsTheFastest() = runBlocking {
        probes = { listOf(up("a", 100.0), up("b", 500.0)) }

        assertEquals(Reselection.Stayed, selector.reselect())
        assertTrue(switches.isEmpty())
    }

    // Every node failing means the device has no usable network
    @Test
    fun reselectKeepsTheNodeWhenNothingAnswers() = runBlocking {
        probes = { listOf(down("a"), down("b")) }

        assertEquals(Reselection.Stayed, selector.reselect())
        assertTrue(switches.isEmpty())
    }

    @Test
    fun reselectKeepsTheNodeWhenProbingTakesTooLong() = runBlocking {
        probes = {
            delay(60_000)
            listOf(down("a"), up("b", 100.0))
        }

        assertEquals(Reselection.Stayed, selector.reselect())
        assertTrue(switches.isEmpty())

        // and the next attempt is not blocked by the one that timed out
        probes = { listOf(down("a"), up("b", 100.0)) }
        assertEquals(Reselection.Switched, selector.reselect())
    }

    @Test
    fun secondReselectWhileOneIsRunningDoesNothing() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        probes = {
            started.complete(Unit)
            release.await()
            listOf(down("a"), up("b", 100.0))
        }
        val slow = NodeAutoSelector(
            isEnabled = { true },
            current = { current },
            probe = { probes() },
            switchTo = { switches.add(it); current = it },
            startupChoice = { _, _ -> null },
        )

        val first = async { slow.reselect() }
        started.await()

        assertEquals(Reselection.Skipped, slow.reselect())
        release.complete(Unit)
        assertEquals(Reselection.Switched, first.await())
        assertEquals(listOf("b"), switches)
    }

    // The restart that is left when no node was moved to

    @Test
    fun restartRunsWhenTheNodeStayed() = runBlocking {
        probes = { listOf(up("a", 50.0), up("b", 100.0)) }
        var restarts = 0

        assertEquals(Reselection.Stayed, selector.reselect { restarts++ })
        assertEquals(1, restarts)
    }

    @Test
    fun restartRunsWhenAutoSelectIsOff() = runBlocking {
        enabled = false
        var restarts = 0

        assertEquals(Reselection.Off, selector.reselect { restarts++ })
        assertEquals(1, restarts)
        assertEquals(0, probeCount)
    }

    @Test
    fun noRestartAfterAMoveToAnotherNode() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }
        var restarts = 0

        assertEquals(Reselection.Switched, selector.reselect { restarts++ })
        assertEquals(0, restarts)
    }

    // The probe's winner is a node the user deleted while the probe ran, so the move to it is
    // refused. The chain is still on its node, and is restarted there
    private fun selectorThatRefuses(refused: String) = NodeAutoSelector(
        isEnabled = { enabled },
        current = { current },
        probe = { probes() },
        switchTo = {
            if (it != refused) {
                switches.add(it)
                current = it
            }
        },
        startupChoice = { current, probes -> SourceRepick.choose(current, probes, lagThreshold = 5, switchForSpeed = false) },
        lagThreshold = 5,
    )

    @Test
    fun moveThatWasRefusedLeavesARestart() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }
        var restarts = 0

        assertEquals(Reselection.Stayed, selectorThatRefuses("b").reselect { restarts++ })
        assertEquals(1, restarts)
        assertEquals("a", current)
    }

    @Test
    fun moveForASendThatWasRefusedIsNotReportedAsAMove() = runBlocking {
        probes = { listOf(down("a"), up("b", 100.0)) }

        assertEquals(null, selectorThatRefuses("b").switchAway())
        assertEquals("a", current)
    }

    // A reselection that begins while the chain is being restarted could move it under the
    // restart, so none can begin until the restart has run
    @Test
    fun noReselectionCanBeginWhileTheRestartRuns() = runBlocking {
        probes = { listOf(up("a", 50.0)) }
        var duringRestart: Reselection? = null

        selector.reselect { duringRestart = runBlocking { selector.reselect() } }

        assertEquals(Reselection.Skipped, duringRestart)
        assertEquals(1, probeCount)
    }

    // Auto-Select is turned off under a probe that is still running. The chain is that
    // probe's until it ends, so a second recovery does not restart it meanwhile
    @Test
    fun recoveryWithAutoSelectTurnedOffWaitsForARunningProbe() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        probes = {
            started.complete(Unit)
            release.await()
            listOf(down("a"), up("b", 100.0))
        }
        val slow = NodeAutoSelector(
            isEnabled = { enabled },
            current = { current },
            probe = { probes() },
            switchTo = { switches.add(it); current = it },
            startupChoice = { _, _ -> null },
        )
        var restarts = 0

        val first = async { slow.reselect { restarts++ } }
        started.await()
        enabled = false

        assertEquals(Reselection.Skipped, slow.reselect { restarts++ })
        release.complete(Unit)
        assertEquals(Reselection.Skipped, first.await())
        assertEquals(0, restarts)
        assertTrue(switches.isEmpty())

        // The probe has ended: the next recovery restarts the chain on the user's node
        assertEquals(Reselection.Off, slow.reselect { restarts++ })
        assertEquals(1, restarts)
    }

    // The caller restarts the kit after a reselection that stayed; not after one where the
    // user changed the node meanwhile
    @Test
    fun reselectIsSkippedWhenTheUserPicksANodeDuringTheProbe() = runBlocking {
        probes = {
            current = "c"
            listOf(down("a"), up("b", 100.0))
        }

        assertEquals(Reselection.Skipped, selector.reselect())
        assertTrue(switches.isEmpty())
        assertEquals("c", current)
    }

    // Asking the current node directly, for a kit that does not notice its node dying

    @Test
    fun currentNodeThatAnswersIsNotDown() = runBlocking {
        assertFalse(selector.isCurrentDown { listOf(up(it, 100.0)) })
    }

    @Test
    fun currentNodeThatFailsIsDown() = runBlocking {
        assertTrue(selector.isCurrentDown { listOf(down(it)) })
    }

    @Test
    fun currentNodeThatNeverAnswersIsDown() = runBlocking {
        assertTrue(selector.isCurrentDown {
            delay(60_000)
            listOf(up(it, 100.0))
        })
    }

    @Test
    fun currentNodeIsNotAskedWhenOff() = runBlocking {
        enabled = false
        var asked = false

        assertFalse(selector.isCurrentDown { asked = true; listOf(down(it)) })
        assertFalse(asked)
    }

    @Test
    fun currentNodeIsNotDownWhenProbingIsNotAvailable() = runBlocking {
        assertFalse(selector.isCurrentDown { emptyList() })
    }

    // Leaving a node that failed a send although it answers probes

    @Test
    fun switchAwayLeavesTheCurrentNodeEvenWhenItIsTheFastest() = runBlocking {
        probes = { listOf(up("a", 50.0), up("b", 900.0), up("c", 300.0)) }

        assertEquals("c", selector.switchAway())
        assertEquals(listOf("c"), switches)
    }

    @Test
    fun switchAwayNeverPicksANodeThatIsBehind() = runBlocking {
        probes = { listOf(up("a", 50.0), up("b", 10.0, height = 900), up("c", 800.0, height = 1000)) }

        assertEquals("c", selector.switchAway())
    }

    // The current node counts when deciding who is behind: leaving it for a node far behind
    // it would stall the wallet
    @Test
    fun switchAwayStaysWhenTheOnlyOtherNodeIsBehindTheCurrentOne() = runBlocking {
        probes = { listOf(up("a", 50.0, height = 1000), up("b", 10.0, height = 900)) }

        assertEquals(null, selector.switchAway())
        assertTrue(switches.isEmpty())
    }

    @Test
    fun switchAwayTakesANodeAFewBlocksBehindTheCurrentOne() = runBlocking {
        probes = { listOf(up("a", 50.0, height = 1000), up("b", 10.0, height = 998)) }

        assertEquals("b", selector.switchAway())
    }

    // A dead current node has no height to compare with
    @Test
    fun switchAwayFromADeadNodeTakesTheBestOfTheOthers() = runBlocking {
        probes = { listOf(down("a"), up("b", 10.0, height = 900), up("c", 800.0, height = 1000)) }

        assertEquals("c", selector.switchAway())
    }

    @Test
    fun switchAwayStaysWhenNoOtherNodeAnswers() = runBlocking {
        probes = { listOf(up("a", 50.0), down("b")) }

        assertEquals(null, selector.switchAway())
        assertTrue(switches.isEmpty())
    }

    @Test
    fun switchAwayDoesNothingWhenOff() = runBlocking {
        enabled = false
        probes = { listOf(up("a", 50.0), up("b", 100.0)) }

        assertEquals(null, selector.switchAway())
        assertEquals(0, probeCount)
    }
}
