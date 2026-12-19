package io.horizontalsystems.walletkit.modules.prepaidlinks

import cash.z.ecc.android.sdk.internal.jni.RustGiftCardTool
import cash.z.ecc.android.sdk.model.ZcashNetwork
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashNu8
import kotlinx.coroutines.sync.Mutex

/** The temporary wallet the SDK opens for a prepaid link. */
object PrepaidLinkWallet {

    // The SDK opens one temporary wallet per link at a time. The redeem screen holds this for as
    // long as it is open; background checks skip a turn instead of waiting.
    val lock = Mutex()

    /**
     * Where [link] is paid: the funding address the SDK's redeemer reads the link's funds from,
     * kept to its Orchard receiver. Null unless the SDK reads [link] on [network] and the link
     * carries exactly [secret], so the code shared always opens the wallet that was paid.
     */
    suspend fun fundingAddressOf(link: String, secret: ByteArray, network: ZcashNetwork): String? {
        val card = RustGiftCardTool.new().parse(link)
        return try {
            val carriesSecret = PrepaidLinkBuilder.secretOf(link)?.contentEquals(secret) == true
            if (card.networkId == network.id && carriesSecret) ZcashNu8.orchardOnly(card.fundingAddress) else null
        } finally {
            card.seed.fill(0)
        }
    }
}
