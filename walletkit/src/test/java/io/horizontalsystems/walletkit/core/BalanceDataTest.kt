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
        assertEquals(0, BigDecimal("1.75").compareTo(restored.total))
    }

    @Test
    fun `a malformed cached balance is still dropped`() {
        assertNull(BalanceData.deserialize("""{"a":1.5}""", gson))
    }
}
