package io.horizontalsystems.walletkit.uiv3.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PingStatesTest {

    private val fast = PingState.Reachable(80, PingState.Level.Good)

    @Test
    fun nodeThePingGaveNoResultForIsUnreachable() {
        val states = PingStates.of(listOf("a", "b"), mapOf("a" to fast))

        assertEquals(mapOf("a" to fast, "b" to PingState.Unreachable), states)
    }

    // The ping itself failed, as on a request or a parse error. That says nothing about the
    // nodes, so none of them is shown as unreachable
    @Test
    fun pingThatCouldNotBeMadeLeavesEveryNodeNotChecked() {
        val states = PingStates.of(listOf("a", "b"), null)

        assertEquals(mapOf("a" to PingState.NotChecked, "b" to PingState.NotChecked), states)
    }

    // The ping was made and no node answered it
    @Test
    fun pingNoNodeAnsweredLeavesEveryNodeUnreachable() {
        val states = PingStates.of(listOf("a", "b"), emptyMap())

        assertEquals(mapOf("a" to PingState.Unreachable, "b" to PingState.Unreachable), states)
    }
}
