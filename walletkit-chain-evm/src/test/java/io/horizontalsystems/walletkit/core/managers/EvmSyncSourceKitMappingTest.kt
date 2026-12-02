package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.ethereumkit.models.RpcSource
import io.horizontalsystems.walletkit.entities.EvmSyncSource
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI

class EvmSyncSourceKitMappingTest {

    private val uris = listOf(URI("https://first.example.com"), URI("https://second.example.com"))

    @Test
    fun headersReachEveryEndpoint() {
        val headers = mapOf("X-API-Key" to "key")
        val syncSource = EvmSyncSource(id = "id", name = "name", uris = uris, auth = "secret", headers = headers)

        val rpcSource = syncSource.rpcSource as RpcSource.Http

        assertEquals(uris.map { RpcSource.Endpoint(it, "secret", headers) }, rpcSource.endpoints)
    }

    @Test
    fun sourceWithoutHeadersSendsNone() {
        val syncSource = EvmSyncSource(id = "id", name = "name", uris = uris)

        val rpcSource = syncSource.rpcSource as RpcSource.Http

        assertEquals(uris.map { RpcSource.Endpoint(it) }, rpcSource.endpoints)
    }

    @Test
    fun combinedSourceKeepsEachSourcesHeadersWithItsOwnUrls() {
        val headers = mapOf("X-API-Key" to "key")
        val own = EvmSyncSource(id = "own", name = "own", uris = uris, headers = headers)
        val other = EvmSyncSource(id = "other", name = "other", uris = listOf(URI("https://other.example.com")))

        val rpcSource = listOf(own, other).failoverRpcSource as RpcSource.Http

        assertEquals(
            uris.map { RpcSource.Endpoint(it, headers = headers) } + RpcSource.Endpoint(URI("https://other.example.com")),
            rpcSource.endpoints
        )
    }

    @Test
    fun probeSendsASourceItsHeadersOnEveryUri() {
        val headers = mapOf("X-API-Key" to "key")
        val own = EvmSyncSource(id = "own", name = "own", uris = uris, headers = headers)
        val other = EvmSyncSource(id = "other", name = "other", uris = uris)

        assertEquals("key", EvmSourcePinger.request(own).header("X-API-Key"))
        assertEquals("key", EvmSourcePinger.request(own, uris[1]).header("X-API-Key"))
        assertEquals(null, EvmSourcePinger.request(other).header("X-API-Key"))
    }
}
