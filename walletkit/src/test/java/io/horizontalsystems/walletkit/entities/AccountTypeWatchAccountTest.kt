package io.horizontalsystems.walletkit.entities

import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.marketkit.models.TokenType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * Every signing gate in the app keys off [AccountType.isWatchAccountType], so what it answers
 * for each account type is the one thing worth pinning down: a type wrongly reported as
 * watch-only loses features, and one wrongly reported as signing offers actions it cannot do.
 */
class AccountTypeWatchAccountTest {

    // A viewing key is valid in all lower or all upper case; the account's id derives from the
    // stored text, so both must store the same.
    @Test
    fun aZcashViewingKeyIsStoredInOneCase() {
        val lower = "uview1qqqqqqqqqqqqqqqqexample"

        assertEquals(lower, AccountType.ZcashViewingKey.normalized(lower.uppercase()))
        assertEquals(lower, AccountType.ZcashViewingKey.normalized(lower))
        assertEquals(
            AccountType.ZcashViewingKey(AccountType.ZcashViewingKey.normalized(lower.uppercase()), 1),
            AccountType.ZcashViewingKey(AccountType.ZcashViewingKey.normalized(lower), 1),
        )
    }

    @Test
    fun addressOnlyTypesAreWatchAccounts() {
        val addressOnly = listOf(
            AccountType.EvmAddress("0x0"),
            AccountType.SolanaAddress("solana"),
            AccountType.TronAddress("tron"),
            AccountType.TonAddress("ton"),
            AccountType.StellarAddress("stellar"),
            AccountType.XrpAddress("xrp"),
            AccountType.ThorchainAddress("thor1"),
            AccountType.MayachainAddress("maya1"),
            AccountType.BitcoinAddress("bc1", BlockchainType.Bitcoin, TokenType.Native),
            AccountType.MoneroWatchAccount("monero", "viewKey", 0),
            AccountType.ZcashViewingKey("uview1", 0),
        )

        addressOnly.forEach {
            assertTrue(it.javaClass.simpleName, it.isWatchAccountType)
        }
    }

    @Test
    fun typesHoldingKeyMaterialAreNotWatchAccounts() {
        val signing = listOf(
            AccountType.Mnemonic(List(12) { "word" }, ""),
            AccountType.MoneroMnemonic(List(25) { "word" }, ""),
            AccountType.EvmPrivateKey(BigInteger.ONE),
            AccountType.TronPrivateKey(BigInteger.ONE),
            AccountType.StellarSecretKey("secret"),
        )

        signing.forEach {
            assertFalse(it.javaClass.simpleName, it.isWatchAccountType)
        }
    }

    /** A passkey signs through the credential, so it keeps every signing entry point. */
    @Test
    fun passkeyIsNotAWatchAccount() {
        assertFalse(AccountType.Passkey("credential").isWatchAccountType)
    }

    /** The one type that is watch-only or not depending on its value rather than its class. */
    @Test
    fun extendedKeyIsAWatchAccountOnlyWhenPublic() {
        assertFalse("xprv", AccountType.HdExtendedKey(XPRV).isWatchAccountType)
        assertTrue("xpub", AccountType.HdExtendedKey(XPUB).isWatchAccountType)
    }

    /** Storage and local backup both keep the key in this form, so it must round-trip. */
    @Test
    fun zcashViewingKeyRoundTripsThroughSerialization() {
        val key = AccountType.ZcashViewingKey("uview1abc", 2_500_000)
        assertEquals(key, AccountType.ZcashViewingKey.fromSerialized(key.serialized))
    }

    /** A tampered or unreadable height in storage or a backup must not send the wallet into the future. */
    @Test
    fun zcashViewingKeyRejectsUnusableBirthdayHeights() {
        listOf("uview1|-1", "uview1|4294967296", "uview1|abc").forEach {
            assertEquals(it, 0L, AccountType.ZcashViewingKey.fromSerialized(it).birthdayHeight)
        }
        assertEquals(4_294_967_295L, AccountType.ZcashViewingKey.fromSerialized("uview1|4294967295").birthdayHeight)
    }

    companion object {
        // BIP-32 test vector 1, master key (depth 0; HDExtendedKey rejects any depth but 0 and 3)
        private const val XPRV =
            "xprv9s21ZrQH143K3QTDL4LXw2F7HEK3wJUD2nW2nRk4stbPy6cq3jPPqjiChkVvvNKmPGJxWUtg6LnF5kejMRNNU3TGtRBeJgk33yuGBxrMPHi"
        private const val XPUB =
            "xpub661MyMwAqRbcFtXgS5sYJABqqG9YLmC4Q1Rdap9gSE8NqtwybGhePY2gZ29ESFjqJoCu1Rupje8YtGqsefD265TMg7usUDFdp6W1EGMcet8"
    }
}
