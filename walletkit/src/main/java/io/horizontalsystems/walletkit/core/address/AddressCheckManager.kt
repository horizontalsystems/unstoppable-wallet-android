package io.horizontalsystems.walletkit.core.address

import io.horizontalsystems.marketkit.models.Token
import io.horizontalsystems.walletkit.core.managers.SpamManager
import io.horizontalsystems.walletkit.entities.Address

class AddressCheckManager(
    spamManager: SpamManager,
) {
    private val checkers: Map<AddressCheckType, AddressChecker> = mapOf(
        AddressCheckType.Phishing to PhishingAddressChecker(spamManager),
    )

    /** The checks that can run for [token]; empty on a blockchain no check supports. */
    fun availableCheckTypes(token: Token): List<AddressCheckType> {
        return checkers.mapNotNull { (type, checker) -> if (checker.supports(token)) type else null }
    }

    suspend fun isClear(type: AddressCheckType, address: Address, token: Token): Boolean {
        return checkers[type]?.isClear(address, token) ?: true
    }
}
