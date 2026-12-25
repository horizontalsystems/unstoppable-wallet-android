package io.horizontalsystems.walletkit.modules.multiswap

import io.horizontalsystems.walletkit.core.ethereum.CautionViewItem
import org.junit.Assert.assertEquals
import org.junit.Test

// A swap or CrossPay deposit is built again after the press, for the provider's real address.
// A warning that only that build raises must not be signed over unseen
class DepositWarningsTest {

    private fun warning(title: String, text: String = "text") =
        CautionViewItem(title, text, CautionViewItem.Type.Warning)

    private fun error(title: String) = CautionViewItem(title, "text", CautionViewItem.Type.Error)

    private val postQuantum = warning("This Send Uses PQ Transparent Funds")

    // The preview had no stand-in address, so nothing was estimated and nothing warned
    @Test
    fun aWarningOfTheRebuiltDepositThatWasNotOnScreenIsUnseen() {
        assertEquals(listOf(postQuantum), unseenWarnings(shown = emptyList(), rebuilt = listOf(postQuantum)))
    }

    @Test
    fun aWarningThatWasOnScreenIsSeen() {
        assertEquals(emptyList<CautionViewItem>(), unseenWarnings(shown = listOf(postQuantum), rebuilt = listOf(postQuantum)))
    }

    // "Part of this send" on the preview and "this send" on the rebuilt deposit are the same
    // warning: a second press for it would only lapse another order
    @Test
    fun theSameWarningWithAnotherTextIsSeen() {
        val part = postQuantum.copy(text = "part of this send")
        val whole = postQuantum.copy(text = "this send")

        assertEquals(emptyList<CautionViewItem>(), unseenWarnings(shown = listOf(part), rebuilt = listOf(whole)))
    }

    @Test
    fun anotherWarningOnScreenDoesNotStandForThisOne() {
        val other = warning("High network fee")

        assertEquals(listOf(postQuantum), unseenWarnings(shown = listOf(other), rebuilt = listOf(postQuantum)))
    }

    // An error on screen with the warning's title is not the warning
    @Test
    fun anErrorOnScreenDoesNotStandForAWarning() {
        assertEquals(
            listOf(postQuantum),
            unseenWarnings(shown = listOf(error(postQuantum.title)), rebuilt = listOf(postQuantum)),
        )
    }

    // An error of the rebuilt deposit stops it by another road: it is not sendable
    @Test
    fun errorsOfTheRebuiltDepositAreNotWarnings() {
        assertEquals(emptyList<CautionViewItem>(), unseenWarnings(shown = emptyList(), rebuilt = listOf(error("Error"))))
    }

    // The second press: the warning the first one put on the screen is among what is shown
    @Test
    fun aWarningPutOnScreenByTheFirstPressLetsTheSecondOneThrough() {
        val afterFirstPress = emptyList<CautionViewItem>() + unseenWarnings(emptyList(), listOf(postQuantum))

        assertEquals(emptyList<CautionViewItem>(), unseenWarnings(shown = afterFirstPress, rebuilt = listOf(postQuantum)))
    }

    @Test
    fun aWarningRaisedTwiceIsListedOnce() {
        assertEquals(listOf(postQuantum), unseenWarnings(shown = emptyList(), rebuilt = listOf(postQuantum, postQuantum)))
    }
}
