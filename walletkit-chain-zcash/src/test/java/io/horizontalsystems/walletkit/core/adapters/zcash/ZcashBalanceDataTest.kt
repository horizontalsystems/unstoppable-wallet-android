package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.model.AccountBalance
import cash.z.ecc.android.sdk.model.TPQBalance
import cash.z.ecc.android.sdk.model.WalletBalance
import cash.z.ecc.android.sdk.model.Zatoshi
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigDecimal

class ZcashBalanceDataTest {

    private val empty = pool(available = 0, incoming = 0)

    private fun pool(available: Long, incoming: Long) = WalletBalance(
        available = Zatoshi(available),
        changePending = Zatoshi(0),
        valuePending = Zatoshi(incoming),
    )

    private fun balance(
        orchard: WalletBalance = empty,
        ironwood: WalletBalance = empty,
        transparent: Long = 0,
        pqSpendable: Long = 0,
        pqPending: Long = 0,
    ) = AccountBalance(
        sapling = empty,
        orchard = orchard,
        ironwood = ironwood,
        unshielded = Zatoshi(transparent),
        tpq = TPQBalance(spendable = Zatoshi(pqSpendable), pending = Zatoshi(pqPending)),
    )

    @Test
    fun aWalletWithoutPostQuantumFundsHasNoSuchLine() {
        val data = balance(orchard = pool(available = 300_000, incoming = 100_000), transparent = 50_000)
            .toBalanceData(8)

        assertDecimal("0.003", data.available)
        assertDecimal("0.001", data.pending)
        assertDecimal("0.0005", data.unshielded)
        assertDecimal("0", data.postQuantum)
        assertDecimal("0.0045", data.total)
    }

    @Test
    fun confirmedPostQuantumFundsAreAvailableAndShownOnTheirOwnLine() {
        val data = balance(ironwood = pool(available = 300_000, incoming = 0), pqSpendable = 200_000)
            .toBalanceData(8)

        assertDecimal("0.005", data.available)
        assertDecimal("0.002", data.postQuantum)
    }

    @Test
    fun postQuantumFundsStillConfirmingArePendingAndOnTheLine() {
        val data = balance(pqSpendable = 200_000, pqPending = 100_000).toBalanceData(8)

        assertDecimal("0.002", data.available)
        assertDecimal("0.001", data.pending)
        assertDecimal("0.003", data.postQuantum)
    }

    // the line is a breakdown of what available and pending already hold
    @Test
    fun postQuantumFundsCountOnceInTheTotal() {
        val data = balance(
            orchard = pool(available = 300_000, incoming = 0),
            pqSpendable = 200_000,
            pqPending = 100_000,
        ).toBalanceData(8)

        assertDecimal("0.006", data.total)
    }

    // post-quantum funds cannot be shielded, so they never reach the line that offers it
    @Test
    fun postQuantumFundsAreNotUnshielded() {
        val data = balance(transparent = 50_000, pqSpendable = 200_000).toBalanceData(8)

        assertDecimal("0.0005", data.unshielded)
    }

    private fun assertDecimal(expected: String, actual: BigDecimal) {
        assertEquals("expected $expected, got $actual", 0, BigDecimal(expected).compareTo(actual))
    }
}
