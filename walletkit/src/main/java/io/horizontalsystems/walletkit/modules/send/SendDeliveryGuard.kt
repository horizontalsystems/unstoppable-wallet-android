package io.horizontalsystems.walletkit.modules.send

import androidx.annotation.StringRes
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.modules.multiswap.DepositMaybeSentException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Keeps a confirmation screen from paying twice. Every press of Send makes a new transaction, on
 * CrossPay and Private Send for a new order with its own deposit. So a payment whose send failed
 * after it may have gone out must not be followed by another press: the first one can still
 * reach the chain, and both would be paid.
 *
 * Which failures those are is [failover]'s to say, as on the swap and send screens. The chain is
 * not moved for a failure that comes before the broadcast: a screen with this guard keeps its
 * send service, so such a failure is left to the caller as it is.
 */
class SendDeliveryGuard(
    private val failover: SendNodeFailover,
    private val string: (id: Int, args: Array<out Any>) -> String = { id, args -> Translator.getString(id, *args) },
    // The caution has changed and the screen's state must be published again
    private val onChange: () -> Unit,
) {
    /**
     * Set from the moment a payment may be out. While it is set the screen shows it.
     * Cleared only when the payment is found.
     */
    @Volatile
    var caution: CautionViewItem? = null
        private set

    // Set once a payment is out. The screen closes then, unless it was left in the meantime: its
    // view model can outlive that, and must not send again
    @Volatile
    private var paid = false

    // A send can go on after its screen was left, and a new screen knows nothing of it
    private val sending = AtomicBoolean(false)

    /** False while a payment is being sent, and once it is or may be out: nothing is sent or previewed then. */
    val sendAllowed: Boolean
        get() = caution == null && !paid && !sending.get()

    /** For the start of a send. Checked there and not only by the button. */
    fun requireNothingMaybeSent() {
        caution?.let { throw DepositMaybeSentException(it.text) }
        if (paid) throw maybeSent()
    }

    /**
     * Runs [send], which broadcasts the payment and gives its hash, where the chain names one.
     * A send that fails is passed to [deliveredHash], so this returns the hash the payment was
     * found by, or throws what [deliveredHash] throws.
     *
     * A send that is cancelled leaves the caution set, although it may have sent nothing.
     *
     * @throws DepositMaybeSentException without running [send] when a payment is or may be out,
     * or another one is being sent.
     */
    suspend fun hashOfPayment(send: suspend () -> String?): String? {
        if (!sending.compareAndSet(false, true)) throw maybeSent()
        try {
            requireNothingMaybeSent()
            onChange()
            val hash = sent(send)
            paid = true
            // The screen was left and will not say that the payment was sent
            if (!currentCoroutineContext().isActive) show(R.string.Send_MaybeSent_Description)
            return hash
        } finally {
            // Whatever keeps Send closed after this send is set by now
            sending.set(false)
            onChange()
        }
    }

    private fun maybeSent() =
        DepositMaybeSentException(string(R.string.Send_MaybeSent_Description, emptyArray()))

    private suspend fun sent(send: suspend () -> String?): String? = try {
        send()
    } catch (e: CancellationException) {
        // The screen was left while the payment was being signed or broadcast, and its view
        // model can outlive that. Nothing says which side of the broadcast the send was cut
        // on, and nothing names a transaction to look for, so the send stays closed.
        show(R.string.Send_MaybeSent_Description)
        throw e
    } catch (expected: Throwable) {
        deliveredHash(expected)
    }

    /**
     * For a payment whose send failed with [error]. Returns its hash when it turns out to be
     * delivered all the same, so it is recorded as sent.
     *
     * @throws DepositMaybeSentException when the payment may be out and was not found. The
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
    // another node and the payment is looked for there, and shows nothing while a chain that is
    // not moved is asked directly.
    private suspend fun lookFor(maybeSent: SendNodeFailover.Outcome.MaybeSent): SendNodeFailover.Delivery {
        failover.checkingText?.let { show(it) }
        return try {
            failover.confirmDelivery(maybeSent.transactionHash, maybeSent.partlySent)
        } catch (e: CancellationException) {
            // The screen was left before the answer came, and its view model can outlive that.
            // What became of the payment is as open as it was, so the send stays closed.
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
