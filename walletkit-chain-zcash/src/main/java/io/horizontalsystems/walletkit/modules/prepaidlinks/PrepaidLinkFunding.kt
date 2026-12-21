package io.horizontalsystems.walletkit.modules.prepaidlinks

import io.horizontalsystems.walletkit.core.adapters.zcash.ZcashAdapter
import timber.log.Timber

/**
 * Saves the link as Sending, then broadcasts its funding. The saved key is never deleted: a send
 * the wallet reports as not made marks the link NotSent, and any other failure may still have
 * reached the network, so the link stays Sending and the user is taken to it.
 */
internal suspend fun fund(
    adapter: ZcashAdapter,
    store: PrepaidLinkStore,
    confirm: PrepaidLinkCreateStep.Confirm,
): PrepaidLinkCreateStep {
    val record = confirm.record.copy(
        state = PrepaidLinkState.Sending,
        networkFee = confirm.fee.toPlainString(),
        paidAt = System.currentTimeMillis(),
    )
    // Unsaved means unsent: without its stored key a paid link could not be recovered.
    if (attempt { store.save(record) }.isFailure) {
        return PrepaidLinkCreateStep.Failed(createErrorOf(PrepaidLinkCreateException.NotSaved))
    }
    val result = attempt { adapter.sendProposal(confirm.proposal) }
    return when (val outcome = fundingOutcomeOf(result.getOrNull(), result.exceptionOrNull())) {
        is FundingOutcome.Sent -> {
            attempt { store.update(record.id) { it.copy(state = PrepaidLinkState.Funded, fundingTxId = outcome.txId) } }
            PrepaidLinkCreateStep.Funded(record.id)
        }

        FundingOutcome.NotSent -> {
            attempt { store.update(record.id) { it.copy(state = PrepaidLinkState.NotSent) } }
            PrepaidLinkCreateStep.Failed(PrepaidLinkCreateError.NotSent)
        }

        is FundingOutcome.Unknown -> {
            attempt { store.update(record.id) { it.copy(fundingTxId = outcome.txId) } }
            PrepaidLinkCreateStep.Funded(record.id)
        }
    }
}

internal sealed interface FundingOutcome {
    data class Sent(val txId: String) : FundingOutcome
    data object NotSent : FundingOutcome
    data class Unknown(val txId: String?) : FundingOutcome
}

/**
 * What a funding send's [txId] or [error] says about the network. The adapter wraps its
 * ZcashSubmitException, so the cause chain is searched for it.
 */
internal fun fundingOutcomeOf(txId: String?, error: Throwable?): FundingOutcome {
    val submit = generateSequence(error) { it.cause }.filterIsInstance<ZcashAdapter.ZcashSubmitException>().firstOrNull()
    return when {
        txId != null -> FundingOutcome.Sent(txId)
        error == null -> FundingOutcome.NotSent
        submit != null && !submit.grpcError && !submit.partlySent -> FundingOutcome.NotSent
        submit != null -> FundingOutcome.Unknown(submit.transactionHash)
        // An invalid proposal is refused before anything is built or sent.
        error is IllegalArgumentException -> FundingOutcome.NotSent
        else -> {
            Timber.w("Prepaid link funding outcome unknown: %s", error::class.java.simpleName)
            FundingOutcome.Unknown(null)
        }
    }
}
