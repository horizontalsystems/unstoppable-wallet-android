package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.walletkit.core.managers.EvmSourcePinger.UriAnswer
import io.horizontalsystems.walletkit.entities.EvmSyncSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.URI

class EvmSourcePingerTest {

    private fun source(vararg urls: String) =
        EvmSyncSource(id = "source", name = "source", uris = urls.map { URI(it) })

    private val twoUris = source("https://first.example", "https://second.example")

    private val down = UriAnswer.Failed(ProbeFailure.Network)

    // The kit goes on to a source's next URI when one fails, so a source whose first URI is
    // down still works, and must be able to win the pick
    @Test
    fun sourceWhoseFirstUriFailsIsAsGoodAsItsSecond() {
        val probe = EvmSourcePinger.sourceProbe(twoUris, listOf(down, UriAnswer.Height(120.0, 1_000)))

        assertTrue(probe.isHealthy)
        assertEquals(SourceProbe(twoUris, 120.0, 1_000L), probe)
    }

    // The kit starts with the first URI, so that one is what the source is measured by
    @Test
    fun sourceIsMeasuredByItsFirstUriThatAnswers() {
        val answers = listOf(UriAnswer.Height(300.0, 1_000), UriAnswer.Height(50.0, 1_001))

        assertEquals(SourceProbe(twoUris, 300.0, 1_000L), EvmSourcePinger.sourceProbe(twoUris, answers))
    }

    @Test
    fun sourceHasFailedOnlyWhenNoneOfItsUrisAnswers() {
        val answers = listOf(UriAnswer.Failed(ProbeFailure.InvalidResponse), down)

        val probe = EvmSourcePinger.sourceProbe(twoUris, answers)

        assertFalse(probe.isHealthy)
        // for the reason its first URI gave
        assertEquals(ProbeFailure.InvalidResponse, probe.failure)
    }

    // An HTTP error, an answer that cannot be read and an answer without a height are told
    // apart. None of them makes the source one that can be picked

    @Test
    fun httpErrorIsANetworkFailure() {
        assertEquals(UriAnswer.Failed(ProbeFailure.Network), EvmSourcePinger.answer(false, "Too Many Requests", 10.0))
    }

    @Test
    fun answerThatIsNotJsonIsAnInvalidResponse() {
        listOf("<html>503</html>", "[]", """{"result":"0xzz"}""").forEach { body ->
            assertEquals(body, UriAnswer.Failed(ProbeFailure.InvalidResponse), EvmSourcePinger.answer(true, body, 10.0))
        }
    }

    @Test
    fun answerWithoutAHeightIsNoData() {
        listOf(
            """{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"method not found"}}""",
            """{"jsonrpc":"2.0","id":1,"result":null}""",
            null,
        ).forEach { body ->
            assertEquals(body, UriAnswer.Failed(ProbeFailure.NoData), EvmSourcePinger.answer(true, body, 10.0))
        }
    }

    @Test
    fun heightIsReadFromTheHexResult() {
        val answer = EvmSourcePinger.answer(true, """{"jsonrpc":"2.0","id":1,"result":"0x3e8"}""", 42.0)

        assertEquals(UriAnswer.Height(42.0, 1_000L), answer)
    }

    @Test
    fun everyUriGetsTheSourcesAuth() {
        val keyed = EvmSyncSource(
            id = "keyed", name = "keyed", auth = "secret",
            uris = listOf(URI("https://k1.example"), URI("https://k2.example")),
        )

        val request = EvmSourcePinger.request(keyed, keyed.uris[1])

        assertEquals("https://k2.example/", request.url.toString())
        assertTrue(request.header("Authorization") != null)
    }
}
