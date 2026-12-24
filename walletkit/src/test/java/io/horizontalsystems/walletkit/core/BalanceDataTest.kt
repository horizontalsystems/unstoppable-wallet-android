package io.horizontalsystems.walletkit.core

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class BalanceDataTest {

    private val gson = Gson()

    @Test
    fun `bonded counts in the total`() {
        val balanceData = BalanceData(available = BigDecimal("1.5"), bonded = BigDecimal("10"))

        assertEquals(BigDecimal("11.5"), balanceData.total)
    }

    @Test
    fun `bonded survives the cache`() {
        val balanceData = BalanceData(available = BigDecimal("1.5"), bonded = BigDecimal("10"))

        val restored = BalanceData.deserialize(balanceData.serialize(gson), gson)

        assertEquals(balanceData, restored)
    }

    // every cached balance was written before the field existed; none of them may be lost
    @Test
    fun `a balance cached without bonded loads with none`() {
        val cached = """{"available":1.5,"timeLocked":0,"notRelayed":0,"pending":0.25,"minimumBalance":0,"unshielded":0}"""

        val restored = BalanceData.deserialize(cached, gson)!!

        assertEquals(0, BigDecimal("1.5").compareTo(restored.available))
        assertEquals(0, BigDecimal("0.25").compareTo(restored.pending))
        assertEquals(BigDecimal.ZERO, restored.bonded)
        assertEquals(BigDecimal.ZERO, restored.postQuantum)
        assertEquals(0, BigDecimal("1.75").compareTo(restored.total))
    }

    // post-quantum funds (Zcash) are already inside available and pending
    @Test
    fun `post-quantum funds are not added to the total a second time`() {
        val balanceData = BalanceData(
            available = BigDecimal("1.5"),
            pending = BigDecimal("0.25"),
            postQuantum = BigDecimal("0.75"),
        )

        assertEquals(BigDecimal("1.75"), balanceData.total)
    }

    @Test
    fun `post-quantum funds survive the cache`() {
        val balanceData = BalanceData(available = BigDecimal("1.5"), postQuantum = BigDecimal("0.75"))

        val restored = BalanceData.deserialize(balanceData.serialize(gson), gson)

        assertEquals(balanceData, restored)
    }

    @Test
    fun `a balance cached without post-quantum funds loads with none`() {
        val cached = """{"available":1.5,"timeLocked":0,"notRelayed":0,"pending":0,"minimumBalance":0,"unshielded":0,"bonded":2}"""

        val restored = BalanceData.deserialize(cached, gson)!!

        assertEquals(BigDecimal.ZERO, restored.postQuantum)
        assertEquals(0, BigDecimal("2").compareTo(restored.bonded))
        assertEquals(0, BigDecimal("3.5").compareTo(restored.total))
    }

    @Test
    fun `a malformed cached balance is still dropped`() {
        assertNull(BalanceData.deserialize("""{"a":1.5}""", gson))
    }
}
