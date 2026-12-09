package io.horizontalsystems.walletkit.modules.enteraddress

import kotlinx.serialization.Serializable

/** Whose address a recipient is, when the app knows it: a contact's or another wallet of the user. */
@Serializable
data class AddressOwner(val name: String, val type: Type) {
    enum class Type { Contact, Wallet }
}

/**
 * The owner of [address] among the saved [contacts] and the user's other [wallets]. A contact
 * wins over a wallet with the same address: its name is the one the user gave that address.
 *
 * [ignoreCase] is for chains whose addresses read the same in either case. Elsewhere a letter
 * in another case makes another address, which must not get this owner's name. The exception
 * there is an address written in one case throughout, as Bech32 and CashAddr are: those are
 * valid in all lower case and in all upper case, and both spell the same address.
 */
internal fun addressOwner(
    address: String,
    contacts: List<SContact>,
    wallets: List<SContact>,
    ignoreCase: Boolean,
): AddressOwner? {
    val anyCase = ignoreCase || address.isSingleCase()

    fun List<SContact>.nameOf() = firstOrNull {
        it.address == address || (anyCase && it.address.equals(address, ignoreCase = true))
    }?.name

    return contacts.nameOf()?.let { AddressOwner(it, AddressOwner.Type.Contact) }
        ?: wallets.nameOf()?.let { AddressOwner(it, AddressOwner.Type.Wallet) }
}

private fun String.isSingleCase() = none { it.isUpperCase() } || none { it.isLowerCase() }
