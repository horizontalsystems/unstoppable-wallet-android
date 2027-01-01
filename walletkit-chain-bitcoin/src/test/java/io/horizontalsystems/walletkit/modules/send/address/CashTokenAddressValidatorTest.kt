package io.horizontalsystems.walletkit.modules.send.address

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The hash of the CashAddr test vectors in every type of address. */
class CashTokenAddressValidatorTest {

    @Test
    fun tokenAddresses_supportTokens() {
        assertTrue(CashTokenAddressValidator.supportsTokens("bitcoincash:zr6m7j9njldwwzlg9v7v53unlr4jkmx6eycnjehshe"))
        assertTrue(CashTokenAddressValidator.supportsTokens("zr6m7j9njldwwzlg9v7v53unlr4jkmx6eycnjehshe"))
        assertTrue(CashTokenAddressValidator.supportsTokens("bitcoincash:rr6m7j9njldwwzlg9v7v53unlr4jkmx6ey0k0ksnvy"))
    }

    @Test
    fun otherAddresses_doNotSupportTokens() {
        assertFalse(CashTokenAddressValidator.supportsTokens("bitcoincash:qr6m7j9njldwwzlg9v7v53unlr4jkmx6eylep8ekg2"))
        assertFalse(CashTokenAddressValidator.supportsTokens("bitcoincash:pr6m7j9njldwwzlg9v7v53unlr4jkmx6eyguug74nh"))
        assertFalse(CashTokenAddressValidator.supportsTokens("1BpEi6DfDAUFd7GtittLSdBeYJvcoaVggu"))
        assertFalse(CashTokenAddressValidator.supportsTokens(""))
    }
}
