package io.horizontalsystems.walletkit.modules.enteraddress

/** An address the wallet sent to lately, with the contact or other wallet it belongs to, if any. */
data class RecentSuggestion(
    val address: String,
    val owner: AddressOwner?,
)

/**
 * [addresses] in their order, each with its owner as [addressOwner] finds it, so a row is named
 * the same way as the recipient it fills in.
 */
internal fun recentSuggestions(
    addresses: List<String>,
    contacts: List<SContact>,
    wallets: List<SContact>,
    ignoreCase: Boolean,
): List<RecentSuggestion> = addresses.map {
    RecentSuggestion(it, addressOwner(it, contacts, wallets, ignoreCase))
}
