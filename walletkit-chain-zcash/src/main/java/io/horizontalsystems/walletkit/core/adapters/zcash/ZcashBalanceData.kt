package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.ext.convertZatoshiToZec
import cash.z.ecc.android.sdk.model.AccountBalance
import io.horizontalsystems.walletkit.core.BalanceData

/**
 * The wallet's balance as the app shows it.
 *
 * Confirmed funds at the post-quantum address are spent like shielded ones, by a send, a swap
 * or a payment, so they count as available. They are public and cannot be shielded, which
 * keeps them out of unshielded. Post-quantum coins still confirming wait like any other
 * incoming funds.
 *
 * [BalanceData.postQuantum] repeats what the two sums already hold, for the token page's own
 * line: every coin at the post-quantum address, confirmed or not.
 */
fun AccountBalance.toBalanceData(decimals: Int): BalanceData = BalanceData(
    available = (available + tpq.spendable).convertZatoshiToZec(decimals),
    pending = (pending + tpq.pending).convertZatoshiToZec(decimals),
    unshielded = unshielded.convertZatoshiToZec(decimals),
    postQuantum = tpq.total.convertZatoshiToZec(decimals),
)
