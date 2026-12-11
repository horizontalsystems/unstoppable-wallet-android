package io.horizontalsystems.walletkit.modules.enteraddress

import org.junit.Assert.assertEquals
import org.junit.Test

class RecentSuggestionTest {

    private val contacts = listOf(SContact("Ermat", "0xAAA"), SContact("Shared", "0xCCC"))
    private val wallets = listOf(SContact("Wallet 1", "0xBBB"), SContact("Wallet 2", "0xCCC"))

    @Test
    fun orderIsKeptAndEachAddressGetsItsOwner() {
        assertEquals(
            listOf(
                RecentSuggestion("0xBBB", AddressOwner("Wallet 1", AddressOwner.Type.Wallet)),
                RecentSuggestion("0xDDD", null),
                RecentSuggestion("0xAAA", AddressOwner("Ermat", AddressOwner.Type.Contact)),
            ),
            recentSuggestions(listOf("0xBBB", "0xDDD", "0xAAA"), contacts, wallets, ignoreCase = false)
        )
    }

    @Test
    fun addressOfBothAContactAndAWalletIsShownAsTheContact() {
        assertEquals(
            listOf(RecentSuggestion("0xCCC", AddressOwner("Shared", AddressOwner.Type.Contact))),
            recentSuggestions(listOf("0xCCC"), contacts, wallets, ignoreCase = false)
        )
    }

    @Test
    fun addressOfADeletedContactFallsBackToItsWalletThenToNoOwner() {
        assertEquals(
            listOf(RecentSuggestion("0xCCC", AddressOwner("Wallet 2", AddressOwner.Type.Wallet))),
            recentSuggestions(listOf("0xCCC"), listOf(), wallets, ignoreCase = false)
        )
        assertEquals(
            listOf(RecentSuggestion("0xCCC", null)),
            recentSuggestions(listOf("0xCCC"), listOf(), listOf(), ignoreCase = false)
        )
    }
}
