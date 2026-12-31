package io.horizontalsystems.walletkit.modules.zcashgiftcard

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.math.BigDecimal

/** Where the redeem screen is with a gift link, as the Zcash SDK reports it. */
sealed class GiftCardPhase {
    object Opened : GiftCardPhase()
    object Checking : GiftCardPhase()

    /** Nothing in the link's wallet: never funded, or already redeemed. */
    object Empty : GiftCardPhase()

    /** Funds seen but not spendable yet (waiting for confirmations). */
    data class Pending(val amount: BigDecimal) : GiftCardPhase()

    /** [receivable] can be moved to this wallet after the redemption [fee]. */
    data class Ready(val receivable: BigDecimal, val fee: BigDecimal) : GiftCardPhase()
    object Redeeming : GiftCardPhase()
    data class Redeemed(val txid: String) : GiftCardPhase()
    data class Failed(val reason: String?) : GiftCardPhase()

    companion object {
        /**
         * What the SDK's check found, in zatoshi: [readyZatoshi] spendable after [feeZatoshi],
         * or only [pendingZatoshi] still waiting for confirmations, or neither.
         */
        fun checked(readyZatoshi: Long?, feeZatoshi: Long, pendingZatoshi: Long?): GiftCardPhase = when {
            readyZatoshi != null && readyZatoshi > 0 -> Ready(zec(readyZatoshi), zec(feeZatoshi))
            pendingZatoshi != null && pendingZatoshi > 0 -> Pending(zec(pendingZatoshi))
            else -> Empty
        }

        private fun zec(zatoshi: Long): BigDecimal = BigDecimal(zatoshi).movePointLeft(8).stripTrailingZeros()
    }
}

/**
 * The gift link a deep link or a scan brought, held in memory until the redeem screen takes it:
 * the link carries a spending key, so it is never put in the navigation state Android saves.
 */
object GiftCardInbox {
    private val _pending = MutableStateFlow<GiftCardLink?>(null)
    val pending: StateFlow<GiftCardLink?> = _pending

    fun put(link: GiftCardLink) {
        _pending.value = link
    }

    /** Hands the pending link over once; null when there is none. */
    fun take(): GiftCardLink? = _pending.value.also { _pending.value = null }
}
