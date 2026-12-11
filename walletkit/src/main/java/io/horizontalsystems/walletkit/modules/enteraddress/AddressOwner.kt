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
 * Letter case is ignored on every blockchain, as it is where contacts are looked up by
 * address (`ContactsRepository.getContactsFiltered`), so an address is named the same way
 * here and in the transactions list.
 */
internal fun addressOwner(
    address: String,
    contacts: List<SContact>,
    wallets: List<SContact>,
): AddressOwner? {
    fun List<SContact>.nameOf() = firstOrNull { it.address.equals(address, ignoreCase = true) }?.name

    return contacts.nameOf()?.let { AddressOwner(it, AddressOwner.Type.Contact) }
        ?: wallets.nameOf()?.let { AddressOwner(it, AddressOwner.Type.Wallet) }
}
