package io.horizontalsystems.walletkit.uiv3.components

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class PingStatesTest {

    private val fast = PingState.Reachable(80, PingState.Level.Good)

    @Test
    fun nodeThePingGaveNoResultForIsUnreachable() {
        val states = PingStates.of(listOf("a", "b"), mapOf("a" to fast))

        assertEquals(mapOf("a" to fast, "b" to PingState.Unreachable), states)
    }

    // The ping itself failed. That says nothing about the nodes, so none of them is shown as
    // unreachable. A request that failed and an answer that could not be read are told apart

    @Test
    fun pingWhoseRequestFailedLeavesEveryNodeNotCheckedForTheNetwork() {
        val states = PingStates.of(listOf("a", "b"), null, IOException("no route to host"))

        val notChecked = PingState.NotChecked(PingState.Cause.Network)
        assertEquals(mapOf("a" to notChecked, "b" to notChecked), states)
    }

    @Test
    fun pingWhoseAnswerCouldNotBeReadLeavesEveryNodeNotCheckedForTheAnswer() {
        val states = PingStates.of(listOf("a", "b"), null, IllegalStateException("Expected BEGIN_OBJECT"))

        val notChecked = PingState.NotChecked(PingState.Cause.InvalidResponse)
        assertEquals(mapOf("a" to notChecked, "b" to notChecked), states)
    }

    // The ping was made and no node answered it
    @Test
    fun pingNoNodeAnsweredLeavesEveryNodeUnreachable() {
        val states = PingStates.of(listOf("a", "b"), emptyMap())

        assertEquals(mapOf("a" to PingState.Unreachable, "b" to PingState.Unreachable), states)
    }
}
