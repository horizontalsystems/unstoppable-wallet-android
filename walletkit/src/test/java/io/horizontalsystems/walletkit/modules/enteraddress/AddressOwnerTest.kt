package io.horizontalsystems.walletkit.modules.enteraddress

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AddressOwnerTest {

    private val contacts = listOf(SContact("Ermat", "0xAAA"), SContact("Shared", "0xCCC"))
    private val wallets = listOf(SContact("Wallet 1", "0xBBB"), SContact("Wallet 2", "0xCCC"))

    @Test
    fun contactAddressIsOwnedByTheContact() {
        assertEquals(
            AddressOwner("Ermat", AddressOwner.Type.Contact),
            addressOwner("0xAAA", contacts, wallets)
        )
    }

    @Test
    fun otherWalletAddressIsOwnedByTheWallet() {
        assertEquals(
            AddressOwner("Wallet 1", AddressOwner.Type.Wallet),
            addressOwner("0xBBB", contacts, wallets)
        )
    }

    @Test
    fun contactWinsOverWalletWithTheSameAddress() {
        assertEquals(
            AddressOwner("Shared", AddressOwner.Type.Contact),
            addressOwner("0xCCC", contacts, wallets)
        )
    }

    @Test
    fun addressInAnotherCaseHasTheSameOwner() {
        val base58 = listOf(SContact("Savings", "EZvYgMsBRpNLv1pM6Seu8JmFXkqzsN9ft6jTyVY72Hxo"))
        val bech32 = listOf(SContact("Cold", "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"))

        assertEquals(
            AddressOwner("Wallet 1", AddressOwner.Type.Wallet),
            addressOwner("0xbbb", contacts, wallets)
        )
        assertEquals(
            AddressOwner("Savings", AddressOwner.Type.Wallet),
            addressOwner("EZvYgMsBRpNLv1pM6Seu8JmFXkqzsN9ft6jTyVY72HxO", listOf(), base58)
        )
        assertEquals(
            AddressOwner("Cold", AddressOwner.Type.Contact),
            addressOwner("BC1QW508D6QEJXTDG4Y5R3ZARVARY0C5XW7KV8F3T4", bech32, listOf())
        )
    }

    @Test
    fun unknownAddressHasNoOwner() {
        assertNull(addressOwner("0xDDD", contacts, wallets))
    }
}
