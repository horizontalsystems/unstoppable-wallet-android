package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.internal.jni.RustBackend
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.android.sdk.type.AddressType

// NU8 on the wallet's side. The Zcash SDK build the wallet ships carries the activation height
// of ZIP 280 itself (block 3,685,000 on mainnet), so the wallet sets nothing: it only asks the
// SDK which rules a block falls under.
internal object ZcashNu8 {
    const val BRANCH_ID = 0x42e13092L

    /** Whether a transaction built after block [latestHeight] is signed for NU8. */
    suspend fun isActiveAfter(latestHeight: Long): Boolean {
        RustBackend.loadLibrary()
        return RustBackend.nu8BranchForHeight(ZcashNetwork.Mainnet.id, latestHeight + 1) == BRANCH_ID
    }

    /**
     * [address] reduced to its Orchard receiver: the form of the wallet's own address it hands
     * out, so that no sender is steered into a Sapling deposit, which NU8 closes (ZIP 219). An
     * address without an Orchard receiver is returned as it is.
     */
    suspend fun orchardOnly(address: String): String {
        RustBackend.loadLibrary()
        return RustBackend.orchardOnlyUnifiedAddress(address) ?: address
    }
}

/**
 * ZIP 219: from NU8 no new value may enter the Sapling pool. The wallet pays from Orchard,
 * Ironwood or transparent funds, so a recipient it can reach only through a Sapling receiver
 * would get a transaction no block accepts. Judged for the next block after [tip], the earliest
 * one a new transaction can be mined in; while the tip is unknown nothing is refused.
 */
internal suspend fun saplingDepositsClosedFor(
    recipient: AddressType,
    address: String,
    tip: Long?,
    isSaplingOnlyUnified: (String) -> Boolean = RustBackend::isSaplingOnlyUnifiedAddress,
    isNu8ActiveAfter: suspend (Long) -> Boolean = ZcashNu8::isActiveAfter,
): Boolean {
    // A Unified Address with a Sapling receiver and no Orchard one is paid through Sapling
    // even when it has a transparent receiver too.
    val saplingOnly = when (recipient) {
        is AddressType.Shielded -> true
        AddressType.Unified -> isSaplingOnlyUnified(address)
        else -> false
    }
    return saplingOnly && tip != null && isNu8ActiveAfter(tip)
}
