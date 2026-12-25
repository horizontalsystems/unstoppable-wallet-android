package io.horizontalsystems.walletkit.modules.multiswap

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.modules.multiswap.sendtransaction.SendTransactionServiceState

/**
 * The warnings of a deposit built after the order was committed that the screen had not shown
 * when the user pressed the button.
 *
 * A transfer provider names its deposit address only with the order, so the deposit is built
 * again after the press: for another address than the stand-in the preview was estimated
 * against, or with no preview at all. A warning that only this build raises would be signed
 * over unseen. On Zcash that is a deposit spending PQ Transparent funds, which makes its
 * amount and the wallet's PQ address public. Such a deposit is not sent: the warning is put on
 * the screen and the user confirms again with it in view.
 *
 * A warning counts as shown by its title. Its text may differ in detail between two builds of
 * the same deposit, and what the user agreed to is the kind of warning.
 */
internal fun unseenWarnings(shown: List<CautionViewItem>, rebuilt: List<CautionViewItem>): List<CautionViewItem> {
    val shownTitles = shown.filter { it.type == CautionViewItem.Type.Warning }.map { it.title }.toSet()
    return rebuilt
        .filter { it.type == CautionViewItem.Type.Warning && it.title !in shownTitles }
        .distinctBy { it.title }
}

/**
 * Throws what keeps a deposit built after the order was committed from being signed: it is not
 * sendable, or it has warnings that are not among [shownCautions], which [onUnseenWarnings]
 * gets to put on the screen. The message is written for the user.
 */
internal fun checkSignable(
    state: SendTransactionServiceState,
    shownCautions: List<CautionViewItem>,
    onUnseenWarnings: (List<CautionViewItem>) -> Unit,
) {
    if (!state.sendable) {
        // A caution's text can be blank while its title carries the reason.
        val caution = state.cautions.firstOrNull { it.type == CautionViewItem.Type.Error }
        throw DepositNotSendableException(caution?.text?.ifBlank { null } ?: caution?.title ?: "Deposit cannot be sent")
    }
    val unseen = unseenWarnings(shown = shownCautions, rebuilt = state.cautions)
    if (unseen.isNotEmpty()) {
        onUnseenWarnings(unseen)
        throw DepositNotSendableException(Translator.getString(R.string.Send_DepositWarning_Review))
    }
}
