package io.horizontalsystems.walletkit.modules.enteraddress

import io.horizontalsystems.walletkit.core.address.AddressCheckResult
import io.horizontalsystems.walletkit.core.address.AddressCheckType
import io.horizontalsystems.walletkit.entities.Address
import io.horizontalsystems.walletkit.entities.DataState
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InvalidInputTest {

    private val error = DataState.Error(Exception())

    private fun checked(result: AddressCheckResult) =
        mapOf(AddressCheckType.Phishing to AddressCheckData(inProgress = false, disabled = false, checkResult = result))

    @Test
    fun errorWithoutAFindingIsAnInvalidInput() {
        assertTrue(isInvalid(error, mapOf()))
        assertTrue(isInvalid(error, checked(AddressCheckResult.Clear)))
    }

    @Test
    fun errorOfAFlaggedAddressIsNotAnInvalidInput() {
        assertFalse(isInvalid(error, checked(AddressCheckResult.Detected)))
    }

    @Test
    fun inputWithoutAnErrorIsNotInvalid() {
        assertFalse(isInvalid(null, mapOf()))
        assertFalse(isInvalid(DataState.Success(Address("0xAAA")), mapOf()))
    }
}
