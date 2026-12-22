package io.horizontalsystems.walletkit.modules.walletconnect.list

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DappHostTest {

    @Test
    fun `returns the host of a plain url`() {
        assertEquals("testlab.invalid", dappHost("https://testlab.invalid"))
    }

    @Test
    fun `drops port, path and query`() {
        assertEquals("app.example.com", dappHost("https://app.example.com:8443/path?q=1"))
    }

    @Test
    fun `lowercases the host`() {
        assertEquals("app.example.com", dappHost("https://App.Example.COM"))
    }

    @Test
    fun `blank url has no host`() {
        assertNull(dappHost(""))
        assertNull(dappHost("   "))
    }

    @Test
    fun `url without a scheme has no host`() {
        assertNull(dappHost("testlab.invalid"))
    }
}
