package io.horizontalsystems.walletkit.modules.prepaidlinks

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrepaidLinkAwaitAdapterTest {

    @Test
    fun adapterAlreadyThere_isReturnedAtOnce() = runBlocking {
        var calls = 0
        assertEquals("adapter", awaitAdapter({ true }, { calls++; "adapter" }, TIMEOUT_MS, POLL_MS))
        assertEquals(1, calls)
    }

    @Test
    fun adapterBuiltLater_isReturnedAfterPolling() = runBlocking {
        var calls = 0
        assertEquals("adapter", awaitAdapter({ true }, { if (++calls < 3) null else "adapter" }, TIMEOUT_MS, POLL_MS))
        assertEquals(3, calls)
    }

    @Test
    fun adapterNeverBuilt_isNullAtTheTimeout() = runBlocking {
        assertNull(awaitAdapter<String>({ true }, { null }, timeoutMs = 50, pollMs = POLL_MS))
    }

    @Test
    fun noZcashWallet_isNullWithoutLookingForAnAdapter() = runBlocking {
        var calls = 0
        assertNull(awaitAdapter({ false }, { calls++; "adapter" }, TIMEOUT_MS, POLL_MS))
        assertEquals(0, calls)
    }

    private companion object {
        const val TIMEOUT_MS = 5_000L
        const val POLL_MS = 1L
    }
}
