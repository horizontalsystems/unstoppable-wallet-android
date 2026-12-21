package io.horizontalsystems.walletkit.modules.thorchainbond

import io.horizontalsystems.thorchainkit.transaction.TransactionSender
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.HSCaution
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.modules.send.SendResult
import io.horizontalsystems.walletkit.ui.compose.TranslatableString
import java.net.UnknownHostException

/**
 * What a confirmation screen shows when a bond, an unbond or a whitelist request did not come
 * back as sent. One per confirmation view model.
 *
 * A broadcast whose answer was lost is not a failure: the transaction may be on its way, and the
 * kit has already put it in the history as pending. Sending again would build a second
 * transaction, a second bond of the user's RUNE. So that outcome is shown as a caution that
 * stays, and [sendEnabled] turns false for as long as the screen lives. The user sends again
 * only by starting over, after the history has shown what became of the first (checklist TX-4).
 */
class ThorchainSendFailures(private val decimals: Int) {

    var maybeSentCaution: CautionViewItem? = null
        private set

    val sendEnabled: Boolean
        get() = maybeSentCaution == null

    fun result(error: Throwable): SendResult.Failed = when {
        isOutcomeUnknown(error) -> {
            val text = Translator.getString(R.string.Send_MaybeSent_Description)
            maybeSentCaution = CautionViewItem(
                title = Translator.getString(R.string.Send_MaybeSent_Title),
                text = text,
                type = CautionViewItem.Type.Warning,
            )
            // the caution above says it, and stays; it is not announced a second time
            SendResult.Failed(HSCaution(TranslatableString.PlainString(text)), expected = true, shownOnScreen = true)
        }

        // not signed: the node no longer allows it, and the form now says why
        error is BondRefusedException -> SendResult.Failed(
            HSCaution(
                error.error.message(decimals)
                    ?: TranslatableString.ResString(R.string.Swap_ErrorInsufficientBalance)
            ),
            expected = true,
        )

        // not sent: the node added the wallet meanwhile, and the form now says so
        error is RequestNotNeededException -> SendResult.Failed(
            HSCaution(TranslatableString.ResString(R.string.Thorchain_Bond_Request_Error_AlreadyWhitelisted)),
            expected = true,
        )

        error is UnknownHostException ->
            SendResult.Failed(HSCaution(TranslatableString.ResString(R.string.Hud_Text_NoInternet)))

        else ->
            SendResult.Failed(HSCaution(TranslatableString.PlainString(error.message ?: error.javaClass.simpleName)))
    }

    companion object {
        /** True when the transaction may have been accepted although the broadcast did not say so. */
        fun isOutcomeUnknown(error: Throwable): Boolean = error is TransactionSender.SendError.PossiblyAccepted
    }
}
