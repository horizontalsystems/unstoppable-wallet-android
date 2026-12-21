package io.horizontalsystems.walletkit.modules.send.address

import io.horizontalsystems.tonkit.FriendlyAddress
import io.horizontalsystems.walletkit.entities.Address

class TonAddressValidator : EnterAddressValidator {
    override suspend fun validate(address: Address) {
        FriendlyAddress.parse(address.hex)
    }
}
