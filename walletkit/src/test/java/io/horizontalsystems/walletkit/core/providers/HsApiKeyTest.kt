package io.horizontalsystems.walletkit.core.providers

import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.URI

class HsApiKeyTest {

    private val keyHeader = mapOf("X-API-Key" to "key")

    private fun headers(url: String) = HsApiKey.headers(URI(url), "key")

    @Test
    fun ownHostsReceiveTheKey() {
        assertEquals(keyHeader, headers("https://ethereum-rpc.unstoppable.money"))
        assertEquals(keyHeader, headers("https://robinhood-rpc.unstoppable.money"))
        assertEquals(keyHeader, headers("https://api.blocksdecoded.com/v1/ethereum-rpc/sepolia"))
        assertEquals(keyHeader, headers("https://API.Blocksdecoded.com"))
        assertEquals(keyHeader, headers("https://unstoppable.money"))
    }

    @Test
    fun otherHostsReceiveNothing() {
        assertEquals(emptyMap<String, String>(), headers("https://ethereum-rpc.publicnode.com"))
        assertEquals(emptyMap<String, String>(), headers("https://mainnet.infura.io/v3/id"))
        assertEquals(emptyMap<String, String>(), headers("https://unstoppable.bsc.blockrazor.xyz"))
    }

    @Test
    fun hostThatOnlyEndsLikeOursReceivesNothing() {
        assertEquals(emptyMap<String, String>(), headers("https://notunstoppable.money"))
        assertEquals(emptyMap<String, String>(), headers("https://unstoppable.money.example.com"))
        assertEquals(emptyMap<String, String>(), headers("https://example.com/unstoppable.money"))
        assertEquals(emptyMap<String, String>(), headers("https://unstoppable.money@example.com"))
    }

    @Test
    fun unencryptedOwnHostReceivesNothing() {
        assertEquals(emptyMap<String, String>(), headers("http://ethereum-rpc.unstoppable.money"))
    }

    @Test
    fun urlWithoutAHostReceivesNothing() {
        assertEquals(emptyMap<String, String>(), headers("ethereum-rpc.unstoppable.money"))
    }
}
