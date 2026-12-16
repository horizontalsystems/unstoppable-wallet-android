package io.horizontalsystems.walletkit.modules.enteraddress

import io.horizontalsystems.designkit.components.InputState
import io.horizontalsystems.walletkit.core.address.AddressCheckResult
import io.horizontalsystems.walletkit.core.address.AddressCheckType
import io.horizontalsystems.walletkit.entities.Address
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhishingCheckTest {

    private val address = Address("0x95222290dd7278aa3ddd389cc1e1d165cc4bafe5")
    private val running = AddressCheckData(inProgress = true, disabled = false)
    private val flagged = AddressCheckData(inProgress = false, disabled = false, checkResult = AddressCheckResult.Detected)
    private val switchedOff = AddressCheckData(inProgress = false, disabled = true)

    private fun results(data: AddressCheckData) = mapOf(AddressCheckType.Phishing to data)

    @Test
    fun checkOfAValidAddressIsShown() {
        assertEquals(running, phishingCheck(address, results(running)))
        assertEquals(flagged, phishingCheck(address, results(flagged)))
    }

    @Test
    fun nothingIsShownUntilTheAddressIsValid() {
        assertNull(phishingCheck(null, results(running)))
    }

    @Test
    fun nothingIsShownWhereTheCheckDoesNotApply() {
        assertNull(phishingCheck(address, mapOf()))
    }

    @Test
    fun nothingIsShownWhenTheCheckIsSwitchedOff() {
        assertNull(phishingCheck(address, results(switchedOff)))
    }

    @Test
    fun frameIsRedForAWrongOrFlaggedAddress() {
        assertEquals(InputState.Error, inputFrameState(invalid = true, risky = false, phishingCheck = null))
        assertEquals(InputState.Error, inputFrameState(invalid = false, risky = true, phishingCheck = flagged))
    }

    @Test
    fun frameIsGreenOnlyOnceTheCheckClearedTheAddress() {
        val cleared = AddressCheckData(inProgress = false, disabled = false, checkResult = AddressCheckResult.Clear)
        val notAvailable = AddressCheckData(inProgress = false, disabled = false)

        assertEquals(InputState.Success, inputFrameState(invalid = false, risky = false, phishingCheck = cleared))
        assertEquals(InputState.Default, inputFrameState(invalid = false, risky = false, phishingCheck = running))
        assertEquals(InputState.Default, inputFrameState(invalid = false, risky = false, phishingCheck = notAvailable))
        assertEquals(InputState.Default, inputFrameState(invalid = false, risky = false, phishingCheck = null))
    }
}
