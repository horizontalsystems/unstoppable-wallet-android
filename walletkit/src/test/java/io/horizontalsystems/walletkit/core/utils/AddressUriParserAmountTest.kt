package io.horizontalsystems.walletkit.core.utils

import io.horizontalsystems.walletkit.entities.AddressUri
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal

class AddressUriParserAmountTest {
    private val parser = AddressUriParser(null, null)
    private val bitcoin = "bitcoin:bc1qndm0dw0clq4ucr3gnrvpjdculf9xqje3g53gc7"
    private val ethereum = "ethereum:0x52908400098527886E0F7030069857D2E4169EE7"

    private fun amount(uri: String): AddressUri.Amount? {
        val result = parser.parse(uri)
        assertTrue("$uri should parse", result is AddressUriResult.Uri)
        return (result as AddressUriResult.Uri).addressUri.amount
    }

    private fun assertAmountIgnored(uri: String) {
        val result = parser.parse(uri)
        assertTrue("$uri should parse", result is AddressUriResult.Uri)
        val addressUri = (result as AddressUriResult.Uri).addressUri
        assertNull("$uri should carry no amount", addressUri.amount)
        assertTrue("$uri should keep its address", addressUri.address.isNotEmpty())
    }

    @Test
    fun plainAmount_isKept() {
        assertEquals(AddressUri.Amount.Decimals(BigDecimal("0.01")), amount("$bitcoin?amount=0.01"))
    }

    @Test
    fun exponentAmountInRange_isKept() {
        assertEquals(AddressUri.Amount.Points(BigDecimal("2.014e18")), amount("$ethereum?value=2.014e18"))
    }

    @Test
    fun widestUint256_isKept() {
        val max = BigDecimal(2).pow(256) - BigDecimal.ONE
        assertEquals(AddressUri.Amount.Points(max), amount("$ethereum?value=$max"))
    }

    @Test
    fun zeroAmount_isKept() {
        assertEquals(AddressUri.Amount.Decimals(BigDecimal.ZERO), amount("$bitcoin?amount=0"))
    }

    @Test
    fun unreadableAmount_isIgnored() {
        assertNull(amount("$bitcoin?amount=abc"))
    }

    @Test
    fun hugeExponent_isIgnored() {
        assertAmountIgnored("$bitcoin?amount=1e999999999")
        assertAmountIgnored("$ethereum?value=1e999999999")
        assertAmountIgnored("monero:44AFFq5kSiGBoZ4NMDwYtN18obc8AemS33DBLWs3H7otXft3XjrpDtQGv7SqSsaBYBb98uNbr2VBBEt7f2wfn3RVGQBEP3A?tx_amount=1e999999999")
    }

    @Test
    fun tinyExponent_isIgnored() {
        assertAmountIgnored("$bitcoin?amount=1e-999999999")
    }

    @Test
    fun moreDigitsThanUint256_isIgnored() {
        assertAmountIgnored("$bitcoin?amount=1e78")
        assertAmountIgnored("$bitcoin?amount=${"9".repeat(79)}")
    }

    @Test
    fun negativeAmount_isIgnored() {
        assertAmountIgnored("$bitcoin?amount=-1")
    }
}
