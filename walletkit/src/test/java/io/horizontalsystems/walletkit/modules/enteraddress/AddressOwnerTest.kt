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
            addressOwner("0xAAA", contacts, wallets, ignoreCase = false)
        )
    }

    @Test
    fun otherWalletAddressIsOwnedByTheWallet() {
        assertEquals(
            AddressOwner("Wallet 1", AddressOwner.Type.Wallet),
            addressOwner("0xBBB", contacts, wallets, ignoreCase = false)
        )
    }

    @Test
    fun contactWinsOverWalletWithTheSameAddress() {
        assertEquals(
            AddressOwner("Shared", AddressOwner.Type.Contact),
            addressOwner("0xCCC", contacts, wallets, ignoreCase = false)
        )
    }

    @Test
    fun addressInAnotherCaseIsMatchedWhereCaseIsIgnored() {
        assertEquals(
            AddressOwner("Wallet 1", AddressOwner.Type.Wallet),
            addressOwner("0xbbb", contacts, wallets, ignoreCase = true)
        )
    }

    @Test
    fun unknownAddressHasNoOwner() {
        assertNull(addressOwner("0xDDD", contacts, wallets, ignoreCase = false))
    }

    @Test
    fun addressInAnotherCaseHasNoOwnerWhereCaseMatters() {
        val base58 = listOf(SContact("Savings", "EZvYgMsBRpNLv1pM6Seu8JmFXkqzsN9ft6jTyVY72Hxo"))

        assertNull(
            addressOwner("EZvYgMsBRpNLv1pM6Seu8JmFXkqzsN9ft6jTyVY72HxO", listOf(), base58, ignoreCase = false)
        )
        assertNull(addressOwner("0xbbB", contacts, wallets, ignoreCase = false))
    }

    @Test
    fun singleCaseAddressIsMatchedInEitherCase() {
        val lower = "bc1qw508d6qejxtdg4y5r3zarvary0c5xw7kv8f3t4"
        val bech32 = listOf(SContact("Cold", lower))
        val owner = AddressOwner("Cold", AddressOwner.Type.Contact)

        assertEquals(owner, addressOwner(lower.uppercase(), bech32, listOf(), ignoreCase = false))
        assertEquals(owner, addressOwner(lower, bech32, listOf(), ignoreCase = false))
        assertEquals(
            owner,
            addressOwner(lower, listOf(SContact("Cold", lower.uppercase())), listOf(), ignoreCase = false)
        )
    }
}
