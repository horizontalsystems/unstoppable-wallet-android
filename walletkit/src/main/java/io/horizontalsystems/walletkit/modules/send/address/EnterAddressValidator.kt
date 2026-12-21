package io.horizontalsystems.walletkit.modules.send.address

import io.horizontalsystems.walletkit.entities.Address

interface EnterAddressValidator {
    @Throws
    suspend fun validate(address: Address)
}


class EvmAddressValidator : EnterAddressValidator {
    override suspend fun validate(address: Address) {
        io.horizontalsystems.walletkit.core.address.EvmAddressValidator.validate(address.hex)
    }
}









sealed class AddressValidationError : Throwable() {
    class NoAdapter : AddressValidationError() {
        override val message = "Send adapter is not found"
    }
    class SendToSelfForbidden(override val message: String) : AddressValidationError()
    class InvalidAddress(override val message: String) : AddressValidationError()
}