package io.horizontalsystems.walletkit.modules.zcashgiftcard

import android.content.Context
import cash.z.ecc.android.sdk.GiftCardRedeemer
import cash.z.ecc.android.sdk.model.GiftCard
import cash.z.ecc.android.sdk.model.RecipientAddress
import cash.z.ecc.android.sdk.model.TransactionSubmitResult
import cash.z.ecc.android.sdk.model.ZcashNetwork
import co.electriccoin.lightwallet.client.model.LightWalletEndpoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Checks and redeems a gift link with the Zcash SDK's own gift-card code: `GiftCard.parse` reads
 * the link (ZIP 324 or a legacy payment link), `GiftCardRedeemer` opens the link's one-account
 * wallet from its birthday, and its `redeem` moves the funds to this wallet's shielded address.
 * One redeemer is kept per link while the screen shows it.
 */
class GiftCardRedeemService(
    private val context: Context,
    private val endpoint: LightWalletEndpoint,
    private val torEnabled: Boolean,
    private val network: ZcashNetwork = ZcashNetwork.Mainnet,
) {
    private var current: Pair<GiftCardLink, GiftCardRedeemer>? = null

    suspend fun check(link: GiftCardLink): GiftCardPhase {
        val status = withContext(Dispatchers.IO) { open(link).check() }
        return when (status) {
            is GiftCardRedeemer.Status.Ready -> GiftCardPhase.checked(status.redeemable.value, status.fee.value, null)
            is GiftCardRedeemer.Status.Pending -> GiftCardPhase.checked(null, 0, status.balance.pending.value)
            else -> GiftCardPhase.Empty
        }
    }

    /** Sweeps the link to [recipient]; returns the txid of the first transaction sent. */
    suspend fun redeem(link: GiftCardLink, recipient: String): String = withContext(Dispatchers.IO) {
        val redemption = open(link).redeem(RecipientAddress.new(recipient, network))
        val sent = redemption.results.filterIsInstance<TransactionSubmitResult.Success>()
        check(redemption.isSubmitted && sent.isNotEmpty()) { "the redemption was not sent" }
        sent.first().txIdString()
    }

    suspend fun close() {
        current?.second?.let { withContext(Dispatchers.IO) { it.close() } }
        current = null
    }

    private suspend fun open(link: GiftCardLink): GiftCardRedeemer {
        current?.takeIf { it.first == link }?.let { return it.second }
        close()
        val card = withContext(Dispatchers.IO) { GiftCard.parse(link.sdkLink()) }
        val redeemer = GiftCardRedeemer.new(context, card, network, endpoint, torEnabled)
        current = link to redeemer
        return redeemer
    }
}
