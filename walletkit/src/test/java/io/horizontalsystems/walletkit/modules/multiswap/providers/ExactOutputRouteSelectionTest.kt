package io.horizontalsystems.walletkit.modules.multiswap.providers

import com.google.gson.Gson
import io.horizontalsystems.walletkit.modules.crosspay.CrossPayManager
import io.horizontalsystems.walletkit.modules.privatesend.PrivateSendManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

/**
 * Pins which exact-output route CrossPay and Private Send pay with. `sellAmount` is the most a
 * venue may take and `expectedSellAmount` what it expects to take, so a venue whose ceiling
 * carries a refundable buffer must not lose to a fixed price that costs more.
 */
class ExactOutputRouteSelectionTest {

    private val gson = Gson()

    // ETH for exactly 0.5 SOL: NEAR's ceiling is above StealthEX's fixed price, its expectation below.
    private val buffered = route("NEAR", sellAmount = "0.022245707", expectedSellAmount = "0.022023250")
    private val fixed = route("STEALTHEX", sellAmount = "0.02221835", expectedSellAmount = "0.02221835")

    private val transferOnly: (String) -> String? = { SwapProviderIds.TRANSFER_EXECUTION_TYPE }

    @Test
    fun `expectedSellAmount is read from the rate route`() {
        assertEquals(BigDecimal("0.022023250"), buffered.expectedSellAmount)
        assertEquals(BigDecimal("0.022245707"), buffered.sellAmount)
    }

    @Test
    fun `CrossPay picks the lower expected input over the lower maximum`() {
        val best = CrossPayManager.bestTransferRoute(listOf(fixed, buffered), transferOnly)

        assertEquals("NEAR", best?.providerId)
        // The amount to send stays the route's maximum.
        assertEquals(BigDecimal("0.022245707"), best?.sellAmount)
    }

    @Test
    fun `a route without an expected input competes with its maximum`() {
        val noExpectation = route("EXOLIX", sellAmount = "0.0221", expectedSellAmount = null)

        assertEquals("NEAR", CrossPayManager.bestTransferRoute(listOf(noExpectation, buffered), transferOnly)?.providerId)

        val cheaperMaximum = route("EXOLIX", sellAmount = "0.0219", expectedSellAmount = null)

        assertEquals("EXOLIX", CrossPayManager.bestTransferRoute(listOf(cheaperMaximum, buffered), transferOnly)?.providerId)
    }

    @Test
    fun `a non-positive expected input is ignored in favour of the maximum`() {
        val zeroExpectation = route("EXOLIX", sellAmount = "0.03", expectedSellAmount = "0")

        assertEquals("NEAR", CrossPayManager.bestTransferRoute(listOf(zeroExpectation, buffered), transferOnly)?.providerId)
    }

    @Test
    fun `CrossPay skips routes that do not settle as a transfer or state no deposit`() {
        val signed = route("ONEINCH", sellAmount = "0.01", expectedSellAmount = "0.01")
        val noDeposit = route("EXOLIX", sellAmount = null, expectedSellAmount = "0.01")
        val executionType: (String) -> String? = { id ->
            if (id == "ONEINCH") "signed_transaction" else SwapProviderIds.TRANSFER_EXECUTION_TYPE
        }

        val best = CrossPayManager.bestTransferRoute(listOf(signed, noDeposit, fixed), executionType)

        assertEquals("STEALTHEX", best?.providerId)
        assertNull(CrossPayManager.bestTransferRoute(listOf(signed, noDeposit), executionType))
    }

    @Test
    fun `Private Send picks the lower expected input among the venues that list the token`() {
        val unlisted = route("OTHER", sellAmount = "0.01", expectedSellAmount = "0.01")

        val venueId = PrivateSendManager.cheapestVenueId(listOf(fixed, buffered, unlisted), listOf("stealthex", "near"))

        assertEquals("NEAR", venueId)
        assertNull(PrivateSendManager.cheapestVenueId(listOf(unlisted), listOf("stealthex", "near")))
    }

    private fun route(provider: String, sellAmount: String?, expectedSellAmount: String?): UnstoppableAPI.Response.Route {
        val fields = listOfNotNull(
            """"providers": ["$provider"]""",
            sellAmount?.let { """"sellAmount": "$it"""" },
            expectedSellAmount?.let { """"expectedSellAmount": "$it"""" },
            """"expectedBuyAmount": "0.5"""",
        )
        return gson.fromJson(fields.joinToString(prefix = "{", postfix = "}"), UnstoppableAPI.Response.Route::class.java)
    }
}
