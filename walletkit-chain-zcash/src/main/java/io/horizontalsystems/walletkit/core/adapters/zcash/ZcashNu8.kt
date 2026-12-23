package io.horizontalsystems.walletkit.core.adapters.zcash

import cash.z.ecc.android.sdk.internal.jni.RustBackend
import cash.z.ecc.android.sdk.model.Proposal
import cash.z.ecc.android.sdk.model.ZcashNetwork
import cash.z.ecc.android.sdk.type.AddressType
import cash.z.wallet.sdk.internal.ffi.ProposalOuterClass
import timber.log.Timber

// NU8 on the wallet's side. The Zcash SDK carries the activation height of ZIP 280 itself
// (block 3,685,000 on mainnet), so the wallet sets nothing: it only asks the SDK which rules a
// block falls under.
internal object ZcashNu8 {
    const val BRANCH_ID = 0x42e13092L

    /** Whether a transaction built after block [latestHeight] is signed for NU8. */
    suspend fun isActiveAfter(latestHeight: Long): Boolean {
        RustBackend.loadLibrary()
        return RustBackend.consensusBranchIdForHeight(latestHeight + 1, ZcashNetwork.Mainnet.id) == BRANCH_ID
    }
}

/**
 * ZIP 219: from NU8 no new value may enter the Sapling pool. The wallet pays from Orchard,
 * Ironwood or transparent funds, so a Sapling address would get a transaction no block accepts.
 * Judged for the next block after [tip], the earliest one a new transaction can be mined in;
 * while the tip is unknown nothing is refused.
 *
 * A unified address is not judged here: the SDK cannot say whether it has an Orchard receiver.
 * Its proposal names the pool it pays, see [saplingDepositsClosedFor] over a proposal.
 */
internal suspend fun saplingDepositsClosedFor(
    recipient: AddressType,
    tip: Long?,
    isNu8ActiveAfter: suspend (Long) -> Boolean = ZcashNu8::isActiveAfter,
): Boolean = recipient is AddressType.Shielded && tip != null && isNu8ActiveAfter(tip)

/**
 * The same rule for a proposal: whether one of its payments goes into the Sapling pool, which
 * is how the SDK pays a unified address with a Sapling receiver and no Orchard one. Without
 * this the SDK refuses such a payment only when the transaction is built, after the user
 * confirmed it.
 */
internal suspend fun saplingDepositsClosedFor(
    proposal: Proposal,
    tip: Long?,
): Boolean = saplingDepositsClosedForProposal(proposal.toByteArray(), tip)

/** Throws [ZcashAdapter.ZcashError.SaplingDepositsClosed] for a recipient ZIP 219 closes after [tip]. */
internal suspend fun AddressType.checkSaplingDeposit(tip: Long?) {
    if (saplingDepositsClosedFor(this, tip)) throw ZcashAdapter.ZcashError.SaplingDepositsClosed
}

/** The proposal itself, or [ZcashAdapter.ZcashError.SaplingDepositsClosed] when ZIP 219 refuses it. */
internal suspend fun Proposal.checkedForSaplingDeposit(tip: Long?): Proposal {
    if (saplingDepositsClosedFor(this, tip)) throw ZcashAdapter.ZcashError.SaplingDepositsClosed
    return this
}

/** [saplingDepositsClosedFor] over a proposal in the form the SDK passes to its Rust core. */
internal suspend fun saplingDepositsClosedForProposal(
    encoded: ByteArray,
    tip: Long?,
    isNu8ActiveAfter: suspend (Long) -> Boolean = ZcashNu8::isActiveAfter,
): Boolean = ZcashProposalPools.paysIntoSapling(encoded) && tip != null && isNu8ActiveAfter(tip)

/**
 * The pools a proposal pays into, read from the message the SDK passes to its Rust core. The
 * SDK's own API does not expose them, so this depends on an internal format of the SDK: its
 * test is run again on every SDK update.
 */
internal object ZcashProposalPools {
    /**
     * Whether a payment of the proposal in [encoded] goes into the Sapling pool. Change and
     * inputs do not count: they add no value to the pool from outside the wallet's own notes
     * there. A proposal that cannot be read refuses nothing; the SDK still judges it when the
     * transaction is built.
     */
    fun paysIntoSapling(encoded: ByteArray): Boolean = try {
        ProposalOuterClass.Proposal.parseFrom(encoded).stepsList.any { step ->
            step.paymentOutputPoolsList.any { it.valuePool == ProposalOuterClass.ValuePool.Sapling }
        }
    } catch (expected: Exception) {
        Timber.w(expected, "Zcash proposal could not be read for its payment pools")
        false
    }
}
