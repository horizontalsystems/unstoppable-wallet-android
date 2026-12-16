package io.horizontalsystems.walletkit.modules.send.v2

import io.horizontalsystems.walletkit.entities.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SendSharedInputTest {

    private val first = SendRecipient(Address("first"), risky = false, owner = null)
    private val second = SendRecipient(Address("second"), risky = false, owner = null)

    private fun SendSharedInput.standard() = recipient(SendTab.Standard).value
    private fun SendSharedInput.private() = recipient(SendTab.Private).value

    @Test
    fun addressWithoutAttachmentReachesThePrivateTab() {
        val input = SendSharedInput(first, null)

        input.onSwitchTab(SendTab.Private)

        assertEquals(first, input.private())
    }

    @Test
    fun addressWithAttachmentStaysOffThePrivateTab() {
        val input = SendSharedInput(first, null)
        input.standardAttachment.value = true

        input.onSwitchTab(SendTab.Private)

        assertNull(input.private())
        assertEquals(first, input.standard())
    }

    @Test
    fun attachmentAddedLaterTakesTheAddressOffThePrivateTab() {
        val input = SendSharedInput(first, null)
        input.onSwitchTab(SendTab.Private)
        input.onSwitchTab(SendTab.Standard)
        input.standardAttachment.value = true

        input.onSwitchTab(SendTab.Private)

        assertNull(input.private())
    }

    @Test
    fun addressReachesThePrivateTabOnceTheAttachmentIsCleared() {
        val input = SendSharedInput(first, null)
        input.standardAttachment.value = true
        input.onSwitchTab(SendTab.Private)
        input.onSwitchTab(SendTab.Standard)
        input.standardAttachment.value = false

        input.onSwitchTab(SendTab.Private)

        assertEquals(first, input.private())
    }

    @Test
    fun standardFormIsKeptWhenNothingWasEnteredOnThePrivateTab() {
        val input = SendSharedInput(first, null)
        input.standardAttachment.value = true
        input.onSwitchTab(SendTab.Private)

        input.onSwitchTab(SendTab.Standard)

        assertEquals(first, input.standard())
        assertTrue(input.standardAttachment.value)
    }

    @Test
    fun addressEnteredOnThePrivateTabReachesTheStandardTab() {
        val input = SendSharedInput(first, null)
        input.onSwitchTab(SendTab.Private)
        input.recipient(SendTab.Private).value = second

        input.onSwitchTab(SendTab.Standard)

        assertEquals(second, input.standard())
    }

    @Test
    fun addressEnteredOnThePrivateTabEmptiesAStandardFormWithAttachment() {
        val input = SendSharedInput(first, null)
        input.standardAttachment.value = true
        input.onSwitchTab(SendTab.Private)
        input.recipient(SendTab.Private).value = second

        input.onSwitchTab(SendTab.Standard)

        assertNull(input.standard())
        assertFalse(input.standardAttachment.value)
    }

    @Test
    fun sameAddressEnteredOnThePrivateTabKeepsTheStandardForm() {
        val input = SendSharedInput(first, null)
        input.standardAttachment.value = true
        input.onSwitchTab(SendTab.Private)
        input.recipient(SendTab.Private).value = first.copy()

        input.onSwitchTab(SendTab.Standard)

        assertEquals(first, input.standard())
        assertTrue(input.standardAttachment.value)
    }
}
