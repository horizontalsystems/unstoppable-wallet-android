package io.horizontalsystems.bankwallet

import androidx.test.ext.junit.runners.AndroidJUnit4
import cash.z.ecc.android.sdk.model.GiftCard
import cash.z.ecc.android.sdk.model.ZcashNetwork
import io.horizontalsystems.walletkit.modules.prepaidlinks.PrepaidLinkBuilder
import io.horizontalsystems.walletkit.modules.prepaidlinks.PrepaidLinkWallet
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A prepaid link is paid to the address the SDK's redeemer reads, and only to that. */
@RunWith(AndroidJUnit4::class)
class PrepaidLinkWalletTest {

    // Fixed test patterns, never funded.
    private val secret = ByteArray(PrepaidLinkBuilder.SECRET_BYTES) { (it * 11 + 3).toByte() }
    private val otherSecret = ByteArray(PrepaidLinkBuilder.SECRET_BYTES) { (it * 5 + 2).toByte() }
    private val link = PrepaidLinkBuilder.build(secret, HEIGHT, null, null)

    @Test
    fun thePaidAddressIsTheOneTheRedeemerReads_fromTheSdksPrivateField() = runBlocking {
        val address = PrepaidLinkWallet.fundingAddressOf(link, secret, ZcashNetwork.Mainnet)!!
        assertTrue(address.startsWith("u1"))
        val card = GiftCard.parse(link)
        try {
            // The card keeps its funding address private, so an SDK update that renames it fails here.
            val sdkAddress = GiftCard::class.java.getDeclaredField("fundingAddress")
                .apply { isAccessible = true }.get(card) as String
            assertEquals(sdkAddress, address)
        } finally {
            card.wipe()
        }
    }

    @Test
    fun aLinkWithoutTheSecretOrOnAnotherNetwork_hasNoAddress() = runBlocking {
        assertNull(PrepaidLinkWallet.fundingAddressOf(link, otherSecret, ZcashNetwork.Mainnet))
        assertNull(PrepaidLinkWallet.fundingAddressOf(link, secret, ZcashNetwork.Testnet))
    }

    private companion object {
        const val HEIGHT = 3_000_000L
    }
}
