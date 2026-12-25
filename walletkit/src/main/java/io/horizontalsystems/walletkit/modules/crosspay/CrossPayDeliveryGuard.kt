package io.horizontalsystems.walletkit.modules.crosspay

import androidx.annotation.StringRes
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.modules.multiswap.DepositMaybeSentException
import io.horizontalsystems.walletkit.modules.send.SendNodeFailover
import kotlinx.coroutines.CancellationException

/**
 * Keeps a CrossPay deposit from being paid twice. Every press of Send creates a new order with
 * its own deposit, so a deposit whose send failed after a node may have taken it must not be
 * followed by another press: the first deposit can still reach the chain, and both orders would
 * be paid.
 *
 * Which failures those are is [failover]'s to say, as on the swap and send screens. The chain is
 * not moved for a failure that comes before the broadcast: this screen keeps its send service,
 * so such a failure is left to the caller as it is.
 */
internal class CrossPayDeliveryGuard(
    private val failover: SendNodeFailover,
    private val string: (id: Int, args: Array<out Any>) -> String = { id, args -> Translator.getString(id, *args) },
    // The caution has changed and the screen's state must be published again
    private val onChange: () -> Unit,
) {
    /**
     * Set from the moment a deposit may be out. While it is set the screen shows it, and
     * neither sends nor asks for a new preview. Cleared only when the deposit is found.
     */
    @Volatile
    var caution: CautionViewItem? = null
        private set

    /** For the start of a send. Checked there and not only by the button. */
    fun requireNothingMaybeSent() {
        caution?.let { throw DepositMaybeSentException(it.text) }
    }

    /**
     * Runs [send], which broadcasts the deposit and gives its hash, where the chain names one.
     * A send that fails is passed to [deliveredHash], so this returns the hash the deposit was
     * found by, or throws what [deliveredHash] throws.
     *
     * A send that is cancelled leaves the caution set, although it may have sent nothing.
     */
    suspend fun hashOfDeposit(send: suspend () -> String?): String? = try {
        send()
    } catch (e: CancellationException) {
        // The screen was left while the deposit was being signed or broadcast, and its view
        // model can outlive that. Nothing says which side of the broadcast the send was cut
        // on, and nothing names a transaction to look for, so the send stays closed.
        show(R.string.Send_MaybeSent_Description)
        throw e
    } catch (expected: Throwable) {
        deliveredHash(expected)
    }

    /**
     * For a deposit whose send failed with [error]. Returns the deposit's hash when it turns out
     * to be delivered all the same, so the payment is recorded as sent.
     *
     * @throws DepositMaybeSentException when the deposit may be out and was not found. The
     * caution is set by then and stays.
     * @throws Throwable [error] itself when nothing can have been sent, or the chain cannot tell.
     */
    suspend fun deliveredHash(error: Throwable): String {
        val maybeSent = failover.handle(error, moveChain = false) as? SendNodeFailover.Outcome.MaybeSent
            ?: throw error

        return when (val delivery = lookFor(maybeSent)) {
            is SendNodeFailover.Delivery.Found -> {
                caution = null
                onChange()
                delivery.transactionHash
            }

            is SendNodeFailover.Delivery.NotFound -> {
                val text = delivery.nodeName
                    ?.let { string(R.string.Send_MaybeSent_NotFound, arrayOf(it)) }
                    ?: string(R.string.Send_MaybeSent_Description, emptyArray())
                show(text)
                throw DepositMaybeSentException(text)
            }
        }
    }

    // As on the swap screen: the screen says what is being done while the chain is moved to
    // another node and the deposit is looked for there, and shows nothing while a chain that is
    // not moved is asked directly.
    private suspend fun lookFor(maybeSent: SendNodeFailover.Outcome.MaybeSent): SendNodeFailover.Delivery {
        failover.checkingText?.let { show(it) }
        return try {
            failover.confirmDelivery(maybeSent.transactionHash, maybeSent.partlySent)
        } catch (e: CancellationException) {
            // The screen was left before the answer came, and its view model can outlive that.
            // What became of the deposit is as open as it was, so the send stays closed.
            show(R.string.Send_MaybeSent_Description)
            throw e
        }
    }

    private fun show(@StringRes textRes: Int) = show(string(textRes, emptyArray()))

    private fun show(text: String) {
        caution = CautionViewItem(
            title = string(R.string.Send_MaybeSent_Title, emptyArray()),
            text = text,
            type = CautionViewItem.Type.Error,
        )
        onChange()
    }
}
