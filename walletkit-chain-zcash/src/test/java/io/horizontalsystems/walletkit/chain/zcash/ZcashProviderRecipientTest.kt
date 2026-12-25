package io.horizontalsystems.walletkit.chain.zcash

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

// A recipient that a swap provider pays: a swap's destination, and a CrossPay recipient
class ZcashProviderRecipientTest {

    private fun refusal(
        paidByProvider: Boolean,
        sapling: Boolean = false,
        postQuantumOnly: Boolean = false,
    ) = runBlocking {
        providerRecipientRefusal(
            address = "address",
            paidByProvider = paidByProvider,
            isSapling = { sapling },
            isPostQuantumOnly = { postQuantumOnly },
        )
    }

    @Test
    fun aProviderIsNotAskedToPayAPostQuantumOnlyAddress() {
        assertEquals(ProviderRecipientRefusal.PostQuantumOnly, refusal(paidByProvider = true, postQuantumOnly = true))
    }

    @Test
    fun aProviderIsNotAskedToPayASaplingAddress() {
        assertEquals(ProviderRecipientRefusal.SaplingDepositsClosed, refusal(paidByProvider = true, sapling = true))
    }

    @Test
    fun aProviderMayPayAnyOtherAddress() {
        assertNull(refusal(paidByProvider = true))
    }

    // The wallet's own send pays a post-quantum address itself, and a Sapling one is judged
    // by the block height where the send is built
    @Test
    fun theWalletsOwnPaymentIsNotJudgedHere() {
        assertNull(refusal(paidByProvider = false, sapling = true, postQuantumOnly = true))
    }

    @Test
    fun anAddressTheWalletPaysItselfIsNotLookedAt() = runBlocking {
        var asked = false

        providerRecipientRefusal(
            address = "address",
            paidByProvider = false,
            isSapling = { asked = true; false },
            isPostQuantumOnly = { asked = true; false },
        )

        assertEquals(false, asked)
    }
}
