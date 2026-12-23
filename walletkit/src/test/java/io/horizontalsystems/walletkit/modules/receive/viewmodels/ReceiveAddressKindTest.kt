package io.horizontalsystems.walletkit.modules.receive.viewmodels

import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.modules.receive.ReceiveAddressKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReceiveAddressKindTest {

    @Test
    fun onlyThePostQuantumAddressCarriesAWarning() {
        assertNull(receiveAlertRes(ReceiveAddressKind.Default))
        assertNull(receiveAlertRes(ReceiveAddressKind.Transparent))
        assertEquals(
            ReceiveAlertRes(
                title = R.string.Balance_Receive_ZcashPostQuantumBadge,
                text = R.string.Balance_Receive_ZcashPostQuantumAlert,
            ),
            receiveAlertRes(ReceiveAddressKind.PostQuantum)
        )
    }

    @Test
    fun onlyThePostQuantumAddressHasItsOwnPageTitle() {
        assertNull(receiveTitleRes(ReceiveAddressKind.Default))
        assertNull(receiveTitleRes(ReceiveAddressKind.Transparent))
        assertEquals(
            R.string.Balance_Receive_ZcashPostQuantumTitle,
            receiveTitleRes(ReceiveAddressKind.PostQuantum)
        )
    }

    @Test
    fun eachZcashAddressKindHasItsOwnName() {
        assertEquals(R.string.Balance_Zcash_Shielded, zcashAddressTypeRes(ReceiveAddressKind.Default))
        assertEquals(R.string.Balance_Zcash_Transparent, zcashAddressTypeRes(ReceiveAddressKind.Transparent))
        assertEquals(R.string.Balance_Zcash_PostQuantum, zcashAddressTypeRes(ReceiveAddressKind.PostQuantum))
    }
}
