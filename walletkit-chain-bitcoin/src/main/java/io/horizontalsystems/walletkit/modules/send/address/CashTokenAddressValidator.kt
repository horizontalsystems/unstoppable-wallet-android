package io.horizontalsystems.walletkit.modules.send.address

import io.horizontalsystems.bitcoincash.MainNetBitcoinCash
import io.horizontalsystems.bitcoincore.exceptions.AddressFormatException
import io.horizontalsystems.bitcoincore.utils.CashAddressConverter
import io.horizontalsystems.walletkit.R
import io.horizontalsystems.walletkit.core.providers.Translator
import io.horizontalsystems.walletkit.entities.Address

/**
 * An address says itself whether the wallet behind it knows tokens. Tokens sent to any other address may get stuck in a
 * wallet that does not see them, so they are not sent there.
 */
class CashTokenAddressValidator : EnterAddressValidator {
    override suspend fun validate(address: Address) {
        if (!supportsTokens(address.hex)) {
            throw AddressValidationError.InvalidAddress(Translator.getString(R.string.CashToken_AddressWithoutTokens))
        }
    }

    companion object {
        internal fun supportsTokens(address: String): Boolean = try {
            CashAddressConverter(MainNetBitcoinCash().addressSegwitHrp).convert(address).tokenAware
        } catch (_: AddressFormatException) {
            false // a legacy address
        }
    }
}
