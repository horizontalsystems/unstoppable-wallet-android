package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.managers.ZcashLightWalletEndpointManager.EndpointPingResult
import io.horizontalsystems.walletkit.core.managers.ZcashLightWalletEndpointManager.EndpointPingResult.Status
import io.horizontalsystems.walletkit.core.managers.ZcashLightWalletEndpointManager.ZcashEndpoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

// Auto-Select keeps a Zcash server that works, and leaves one that failed, is behind or is clearly slower
class ZcashEndpointProbeTest {

    private val a = endpoint("a")
    private val b = endpoint("b")
    private val c = endpoint("c")

    @Test
    fun aServerThatAnsweredHasItsTime() {
        val probe = ZcashLightWalletEndpointManager.probes(listOf(a), listOf(ok(a, 120.0))).single()

        assertEquals(a, probe.source)
        assertEquals(120.0, probe.responseTimeMs!!, 0.0)
    }

    @Test
    fun aServerWithoutAGoodAnswerIsNotHealthy() {
        val probes = ZcashLightWalletEndpointManager.probes(
            endpoints = listOf(a, b, c),
            results = listOf(
                EndpointPingResult(a.url, Status.Unreachable, Double.MAX_VALUE),
                EndpointPingResult(b.url, Status.NotSynced, 80.0),
            ),
        )

        assertEquals(3, probes.size)
        probes.forEach { assertFalse(it.isHealthy) }
    }

    @Test
    fun aServerThatWorksIsKeptThoughAnotherIsFaster() {
        // Twice as slow, and by less than a user would notice
        val results = listOf(ok(a, 250.0), ok(b, 90.0), ok(c, 150.0))

        assertNull(ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b, c), results))
    }

    @Test
    fun aServerThatIsSlowerByLessThanHalfIsKept() {
        val results = listOf(ok(a, 900.0), ok(b, 500.0))

        assertNull(ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b), results))
    }

    @Test
    fun aServerThatIsClearlySlowerIsLeftForTheFastest() {
        val results = listOf(ok(a, 700.0), ok(b, 90.0), ok(c, 150.0))

        assertEquals(b, ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b, c), results))
    }

    @Test
    fun aServerThatDidNotAnswerIsLeftForTheFastest() {
        val results = listOf(EndpointPingResult(a.url, Status.Unreachable, Double.MAX_VALUE), ok(b, 300.0), ok(c, 150.0))

        assertEquals(c, ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b, c), results))
    }

    @Test
    fun aServerThatIsBehindIsLeft() {
        val results = listOf(EndpointPingResult(a.url, Status.NotSynced, 60.0), ok(b, 300.0))

        assertEquals(b, ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b), results))
    }

    @Test
    fun aFasterServerThatIsBehindIsNotMovedTo() {
        val results = listOf(ok(a, 700.0), EndpointPingResult(b.url, Status.NotSynced, 60.0))

        assertNull(ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b), results))
    }

    // No server answering means the device has no network, not that the server is bad
    @Test
    fun nothingMovesWhenNoServerAnswered() {
        assertNull(ZcashLightWalletEndpointManager.endpointToMoveTo(a, listOf(a, b), emptyList()))
    }

    private fun endpoint(name: String) = ZcashEndpoint("https://$name.example:443", name)

    private fun ok(endpoint: ZcashEndpoint, responseTime: Double) = EndpointPingResult(endpoint.url, Status.Ok, responseTime)
}
