package io.horizontalsystems.walletkit.core.adapters.zcash

import io.horizontalsystems.walletkit.entities.transactionrecords.zcash.ShieldDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val FEE = 10_000L

class ZcashTransactionKindTest {

    private fun kind(
        isSent: Boolean = true,
        isShielding: Boolean = false,
        isIronwoodMigration: Boolean = false,
        totalSpent: Long = 0,
        totalReceived: Long = 0,
        netValue: Long = 0,
        postQuantumReceived: Long? = null,
        ownRecipientsOnly: Boolean = false,
        hasTransparentOutput: Boolean = false,
    ) = ZcashTransactionKind.of(
        isSent = isSent,
        isShielding = isShielding,
        isIronwoodMigration = isIronwoodMigration,
        totalSpent = totalSpent,
        totalReceived = totalReceived,
        netValue = netValue,
        postQuantumReceived = postQuantumReceived,
        ownRecipientsOnly = ownRecipientsOnly,
        hasTransparentOutput = hasTransparentOutput,
    )

    @Test
    fun `a move to the wallet's own post-quantum address is an unshield of what arrived there`() {
        // 100 spent: 9 to the post-quantum address, the rest back as shielded change
        val move = kind(
            totalSpent = 100 + FEE,
            totalReceived = 100,
            netValue = FEE,
            postQuantumReceived = 9,
            ownRecipientsOnly = true,
            hasTransparentOutput = true,
        )

        assertEquals(ShieldDirection.Unshield, move.shieldDirection)
        assertFalse(move.sentToSelf)
        assertEquals(9L, move.value)
    }

    @Test
    fun `a move outranks the send-to-self reading when no transparent output is reported`() {
        val move = kind(
            totalSpent = 100 + FEE,
            totalReceived = 100,
            netValue = FEE,
            postQuantumReceived = 9,
            ownRecipientsOnly = true,
            hasTransparentOutput = false,
        )

        assertEquals(ShieldDirection.Unshield, move.shieldDirection)
        assertEquals(9L, move.value)
    }

    @Test
    fun `post-quantum change of a payment to someone else is an ordinary send`() {
        val send = kind(
            totalSpent = 100,
            totalReceived = 40,
            netValue = 60,
            postQuantumReceived = 40,
            ownRecipientsOnly = false,
            hasTransparentOutput = true,
        )

        assertNull(send.shieldDirection)
        assertFalse(send.sentToSelf)
        assertEquals(60L, send.value)
    }

    @Test
    fun `a payment received at the post-quantum address is an ordinary receipt`() {
        val receipt = kind(isSent = false, totalReceived = 50, netValue = 50, postQuantumReceived = 50)

        assertNull(receipt.shieldDirection)
        assertFalse(receipt.sentToSelf)
        assertEquals(50L, receipt.value)
    }

    @Test
    fun `a payment that spends post-quantum coins is an ordinary send`() {
        val spend = kind(totalSpent = 50, netValue = 50)

        assertNull(spend.shieldDirection)
        assertEquals(50L, spend.value)
    }

    @Test
    fun `the rows the wallet had before keep their reading`() {
        val unshield = kind(totalSpent = 100, totalReceived = 90, ownRecipientsOnly = true, hasTransparentOutput = true)
        assertEquals(ShieldDirection.Unshield, unshield.shieldDirection)
        assertEquals(90L, unshield.value)

        val toSelf = kind(totalSpent = 100, totalReceived = 90, ownRecipientsOnly = true)
        assertNull(toSelf.shieldDirection)
        assertTrue(toSelf.sentToSelf)
        assertEquals(90L, toSelf.value)

        val shielding = kind(isShielding = true, totalSpent = 100, totalReceived = 90, postQuantumReceived = 5)
        assertEquals(ShieldDirection.Shield, shielding.shieldDirection)
        assertEquals(90L, shielding.value)

        val migration = kind(isIronwoodMigration = true, totalSpent = 100, totalReceived = 90, ownRecipientsOnly = true)
        assertEquals(ShieldDirection.MigrateToIronwood, migration.shieldDirection)
        assertEquals(90L, migration.value)
    }

    @Test
    fun `the wallet's own post-quantum change is not named as the recipient`() {
        assertEquals("other", zcashRecipientAddress(listOf("own-pq" to true, "other" to false)))
        assertEquals("other", zcashRecipientAddress(listOf("other" to false, "own-pq" to true)))
    }

    @Test
    fun `a transaction to the wallet itself names its own address`() {
        assertEquals("own", zcashRecipientAddress(listOf("own" to true)))
        assertNull(zcashRecipientAddress(emptyList()))
    }
}
