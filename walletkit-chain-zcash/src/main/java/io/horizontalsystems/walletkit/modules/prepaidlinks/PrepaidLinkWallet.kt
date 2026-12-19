package io.horizontalsystems.walletkit.modules.prepaidlinks

import android.content.Context
import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.internal.jni.RustGiftCardTool
import cash.z.ecc.android.sdk.model.GiftCard
import cash.z.ecc.android.sdk.model.ZcashNetwork
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashNu8
import java.io.File
import kotlinx.coroutines.sync.Mutex

/** The temporary wallet the SDK opens for a prepaid link. */
object PrepaidLinkWallet {

    // The SDK opens one temporary wallet per link at a time. The redeem screen holds this for as
    // long as it is open; background checks skip a turn instead of waiting.
    val lock = Mutex()

    /**
     * Deletes the files of link wallets a closed app left open. Every link wallet is opened under
     * [lock], so none is in use while this holds it; when it is busy, nothing is deleted.
     */
    fun eraseLeftovers(context: Context) {
        if (!lock.tryLock()) return
        try {
            File(context.noBackupFilesDir, SDK_DIR).listFiles { file -> file.name.startsWith(ALIAS_PREFIX) }
                ?.forEach { it.deleteRecursively() }
        } finally {
            lock.unlock()
        }
    }

    /** Opens the SDK's temporary wallet for [card]; call close() on it to delete that wallet. */
    internal fun openRedeemer(context: Context, card: GiftCard, endpoint: LightWalletEndpoint, torEnabled: Boolean): GiftCardRedeemer {
        // The SDK's replacement, GiftCardRedeemers, is in its incubator, which is not a dependency;
        // the link wallet is throwaway, so the engine it runs on does not matter.
        @Suppress("DEPRECATION")
        return GiftCardRedeemer.new(context, card, PREPAID_LINK_NETWORK, endpoint, torEnabled)
    }

    // The SDK keeps each wallet's files here, and names a link wallet's files after its alias.
    private const val SDK_DIR = "co.electricoin.zcash"
    private const val ALIAS_PREFIX = "giftcard_"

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
