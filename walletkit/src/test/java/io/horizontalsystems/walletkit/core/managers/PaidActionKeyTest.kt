package io.horizontalsystems.walletkit.core.managers

import io.horizontalsystems.subscriptions.core.ScamProtection
import io.horizontalsystems.subscriptions.core.SecureSend
import io.horizontalsystems.subscriptions.core.SwapProtection
import io.horizontalsystems.walletkit.core.address.AddressCheckType
import org.junit.Assert.assertEquals
import org.junit.Test

class PaidActionKeyTest {

    @Test
    fun secureSendIsStoredAsThePhishingCheck() {
        assertEquals(AddressCheckType.Phishing.name, paidActionKey(SecureSend))
        assertEquals("Phishing", paidActionKey(SecureSend))
    }

    @Test
    fun otherActionsAreStoredUnderTheirOwnName() {
        assertEquals("ScamProtection", paidActionKey(ScamProtection))
        assertEquals("SwapProtection", paidActionKey(SwapProtection))
    }
}
