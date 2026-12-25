package io.horizontalsystems.walletkit.core.adapters.zcash

import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter.TransferOutput
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter.ZcashError
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.math.BigDecimal

// The payment request a swap or CrossPay deposit is proposed from. Its addresses come from a
// server
class ZcashPaymentUriTest {

    private val transparent = "t1Hsc1LR8yKnbbe3twRp88p6vFfC5t7DLbs"
    private val unified = "u1l9f0l4348negsncgr9pxd9d3qaxagmqv3lnexcplmufpq7muffvfaue6ksevfvd7wrz7xrvn95rc5zjtn7ugkmgh5rnxswmcj30y0pw52pn0zjvy38rn2esfgve64rj5pcmazxgpyuj"

    @Test
    fun onePaymentIsWrittenWithoutAnIndex() {
        val uri = zcashPaymentUri(listOf(TransferOutput(BigDecimal("0.0159"), transparent)))

        assertEquals("zcash:?address=$transparent&amount=0.0159", uri)
    }

    @Test
    fun aMemoOutputFollowsWithItsIndex() {
        val uri = zcashPaymentUri(
            listOf(
                TransferOutput(BigDecimal("1.5"), transparent),
                TransferOutput(BigDecimal.ZERO, unified, memo = "=:ETH.ETH:0xabc"),
            )
        )

        assertEquals(
            "zcash:?address=$transparent&amount=1.5&address.1=$unified&amount.1=0&memo.1=PTpFVEguRVRIOjB4YWJj",
            uri,
        )
    }

    // What a hostile swap server could send as a deposit address: the request would read as
    // two payments, the second one never shown
    @Test
    fun anAddressThatAddsAPaymentIsRefused() {
        val crafted = "$transparent&address.1=$unified&amount.1=5"

        assertThrows(ZcashError.InvalidAddress::class.java) {
            zcashPaymentUri(listOf(TransferOutput(BigDecimal("0.0159"), crafted)))
        }
    }

    @Test
    fun anAddressWithAnyCharacterOfTheRequestSyntaxIsRefused() {
        listOf("&", "=", "?", "#", "%26", " ", ".", "\n", "é").forEach { extra ->
            assertThrows("with '$extra'", ZcashError.InvalidAddress::class.java) {
                zcashPaymentUri(listOf(TransferOutput(BigDecimal.ONE, transparent + extra)))
            }
        }
    }

    @Test
    fun anEmptyAddressIsRefused() {
        assertThrows(ZcashError.InvalidAddress::class.java) {
            zcashPaymentUri(listOf(TransferOutput(BigDecimal.ONE, "")))
        }
    }

    @Test
    fun theAddressOfALaterOutputIsCheckedToo() {
        assertThrows(ZcashError.InvalidAddress::class.java) {
            zcashPaymentUri(
                listOf(
                    TransferOutput(BigDecimal.ONE, transparent),
                    TransferOutput(BigDecimal.ZERO, "$unified&amount.1=5", memo = "m"),
                )
            )
        }
    }
}
