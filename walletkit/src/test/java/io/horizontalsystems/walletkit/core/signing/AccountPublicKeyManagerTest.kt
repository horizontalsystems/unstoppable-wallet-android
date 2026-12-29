package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion
import io.horizontalsystems.hdwalletkit.HDWallet
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.signing.SigningFixture.hex
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest

class AccountPublicKeyManagerTest {
    private val account = SigningFixture.account(SigningFixture.mnemonic)
    private val seed = Mnemonic().toSeed(SigningFixture.words, "")

    @Test
    fun backfillStoresTheKeysTheAppDerivesToday() {
        val dao = FakeAccountPublicKeysDao(mutableSetOf(account.id))
        val manager = SigningFixture.publicKeyManager(dao)

        manager.backfillIfNeeded(listOf(account))

        // EVM and Tron keys, the fingerprint, and ten accounts of each Bitcoin-family coin and
        // purpose: 40 for Bitcoin, 40 for Litecoin, 10 for Dash, 10 for eCash and 10 for Bitcoin
        // Cash under its own coin type, the ones under Bitcoin's being Bitcoin's own
        assertEquals(113, dao.rows.size)

        assertArrayEquals(HDWallet(seed, 60, HDWallet.Purpose.BIP44).privateKey(0, 0, true).pubKey, manager.publicKey(account, CoreKeyRefs.evm(60)))
        assertArrayEquals(HDWallet(seed, 195, HDWallet.Purpose.BIP44).privateKey(0, 0, true).pubKey, manager.publicKey(account, CoreKeyRefs.tron))

        for ((purpose, coinType, index) in listOf(Triple(HDWallet.Purpose.BIP84, 0, 0), Triple(HDWallet.Purpose.BIP44, 145, 9), Triple(HDWallet.Purpose.BIP86, 2, 3))) {
            val key = KeyRef.derived(SigningCurve.Secp256k1, CoreKeyRefs.bitcoinAccountPath(purpose, coinType, index))
            val expected = HDExtendedKey(HDWallet(seed, coinType, purpose).privateKey(index), HDExtendedKeyVersion.xprv)

            assertEquals(expected.serializePublic(), manager.extendedPublicKey(account, key)?.serializePublic())
        }
    }

    @Test
    fun fingerprintIsTheHashABackupTakesItsIdFrom() {
        val dao = FakeAccountPublicKeysDao(mutableSetOf(account.id, "passphrase"))
        val manager = SigningFixture.publicKeyManager(dao)
        val withPassphrase = SigningFixture.account(AccountType.Mnemonic(SigningFixture.words, "TREZOR"), "passphrase")

        manager.backfillIfNeeded(listOf(account, withPassphrase))

        fun sha512(text: String) = MessageDigest.getInstance("SHA-512").digest(text.toByteArray()).hex()
        val phrase = SigningFixture.words.joinToString(" ")

        assertEquals(sha512(phrase), manager.fingerprint(account)?.hex())
        assertEquals(sha512("$phrase@TREZOR"), manager.fingerprint(withPassphrase)?.hex())
    }

    @Test
    fun secondBackfillWritesNothing() {
        val dao = FakeAccountPublicKeysDao(mutableSetOf(account.id))
        val manager = SigningFixture.publicKeyManager(dao)

        manager.backfillIfNeeded(listOf(account))
        manager.backfillIfNeeded(listOf(account))

        assertEquals(1, dao.insertCount)
    }

    @Test
    fun startBackfillSweepsOrphansFirst() = runBlocking {
        val dao = FakeAccountPublicKeysDao(mutableSetOf("gone"))
        val manager = SigningFixture.publicKeyManager(dao)
        manager.backfillIfNeeded(listOf(SigningFixture.account(SigningFixture.mnemonic, "gone")))
        dao.existingAccounts.remove("gone")
        dao.existingAccounts.add(account.id)

        manager.startBackfill(listOf(account)).join()

        assertTrue(dao.rows.isNotEmpty())
        assertTrue(dao.rows.all { it.accountId == account.id })
    }

    @Test
    fun nothingIsStoredForAnAccountWithoutSecretOrWithoutRecord() {
        val dao = FakeAccountPublicKeysDao(mutableSetOf("watch"))
        val manager = SigningFixture.publicKeyManager(dao)

        manager.backfillIfNeeded(listOf(SigningFixture.account(AccountType.EvmAddress("0x00"), "watch"), account))

        assertTrue(dao.rows.isEmpty())
        assertNull(manager.publicKey(account, CoreKeyRefs.evm(60)))
    }

    @Test
    fun unusableSecretStoresOnlyTheFingerprintAndLogsNoKeyOrId() {
        val invalid = SigningFixture.account(AccountType.EvmPrivateKey(BigInteger.ZERO), "invalid-account-id")
        val dao = FakeAccountPublicKeysDao(mutableSetOf(invalid.id))
        val lines = mutableListOf<String>()

        SigningFixture.publicKeyManager(dao, log = { lines.add(it) }).backfillIfNeeded(listOf(invalid))

        assertEquals(listOf("fingerprint"), dao.rows.map { it.kind })
        assertEquals(1, lines.size)
        assertTrue(lines.single().endsWith("InvalidSecret"))
        assertTrue(invalid.id !in lines.single())
    }

    // An invalid key saved by an earlier version keeps neither the fingerprint nor the other accounts out.
    @Test
    fun invalidKeyDoesNotStopTheBackfill() {
        val invalid = SigningFixture.account(AccountType.TronPrivateKey(BigInteger.ZERO), "invalid")
        val valid = SigningFixture.account(AccountType.EvmPrivateKey(BigInteger.ONE), "valid")
        val dao = FakeAccountPublicKeysDao(mutableSetOf(invalid.id, valid.id))
        val manager = SigningFixture.publicKeyManager(dao)

        manager.backfillIfNeeded(listOf(invalid, valid))

        assertTrue(manager.fingerprint(invalid) != null)
        assertNull(manager.publicKey(invalid, CoreKeyRefs.secp256k1AccountKey))
        assertTrue(manager.publicKey(valid, CoreKeyRefs.secp256k1AccountKey) != null)
    }

    // The checksum of an xprv says nothing about its key: 0 and the numbers from the curve order up are no keys.
    @Test
    fun invalidExtendedKeyDoesNotStopTheBackfill() {
        val order = "fffffffffffffffffffffffffffffffebaaedce6af48a03bbfd25e8cd0364141".hex()
        val invalid = listOf(ByteArray(32), order, ByteArray(32) { 0xFF.toByte() }).flatMap { privateKey ->
            listOf(0, 3).map { depth ->
                SigningFixture.account(AccountType.HdExtendedKey(xprv(privateKey, depth)), "invalid-${privateKey.hex().take(4)}-$depth")
            }
        }
        val valid = SigningFixture.account(AccountType.EvmPrivateKey(BigInteger.ONE), "valid")
        val dao = FakeAccountPublicKeysDao((invalid + valid).map { it.id }.toMutableSet())
        val manager = SigningFixture.publicKeyManager(dao)

        manager.backfillIfNeeded(invalid + valid)

        for (account in invalid) {
            assertEquals(listOf("fingerprint"), dao.records(account.id).map { it.kind })
        }
        assertTrue(manager.publicKey(valid, CoreKeyRefs.secp256k1AccountKey) != null)
    }

    /** An `xprv` as a user enters it, with a chain code of ones. */
    private fun xprv(privateKey: ByteArray, depth: Int): String {
        val payload = "0488ade4".hex() + depth.toByte() + ByteArray(8) + ByteArray(32) { 1 } + 0.toByte() + privateKey
        val sha256 = MessageDigest.getInstance("SHA-256")
        val checksum = sha256.digest(sha256.digest(payload)).copyOf(4)

        return Base58.encode(payload + checksum)
    }

    @Test
    fun removeAndClear() {
        val other = SigningFixture.account(SigningFixture.mnemonic, "other")
        val dao = FakeAccountPublicKeysDao(mutableSetOf(account.id, other.id))
        val manager = SigningFixture.publicKeyManager(dao)
        manager.backfillIfNeeded(listOf(account, other))

        manager.remove(account.id)
        assertTrue(dao.rows.all { it.accountId == other.id })

        manager.clear()
        assertTrue(dao.rows.isEmpty())
    }

    @Test
    fun coreKeyRefsOfTheOtherAccountTypes() {
        val types = SigningFixture.blockchainTypes
        val accountKey = PublicKeyRequest(CoreKeyRefs.secp256k1AccountKey, PublicKeyRequest.Kind.PublicKey)

        assertEquals(listOf(accountKey), CoreKeyRefs.publicKeyRequests(AccountType.EvmPrivateKey(BigInteger.ONE), types))
        assertEquals(listOf(accountKey), CoreKeyRefs.publicKeyRequests(AccountType.TronPrivateKey(BigInteger.ONE), types))
        assertTrue(CoreKeyRefs.publicKeyRequests(AccountType.EvmPrivateKey(BigInteger.ONE), listOf(BlockchainType.Tron)).isEmpty())
        assertTrue(CoreKeyRefs.publicKeyRequests(AccountType.EvmAddress("0x00"), types).isEmpty())

        // a zprv root opens BIP84 of Bitcoin and Litecoin
        val master = AccountType.HdExtendedKey(HDExtendedKey(seed, HDWallet.Purpose.BIP84).serializePrivate())
        val masterRequests = CoreKeyRefs.publicKeyRequests(master, types)
        assertEquals(20, masterRequests.size)
        assertTrue(masterRequests.all { it.kind == PublicKeyRequest.Kind.ExtendedPublicKey && it.key.source is KeyRef.Source.ExtendedKeyChild })

        val accountXprv = HDExtendedKey(HDWallet(seed, 0, HDWallet.Purpose.BIP84).privateKey(0), HDExtendedKeyVersion.zprv)
        assertEquals(
            listOf(PublicKeyRequest(CoreKeyRefs.secp256k1AccountKey, PublicKeyRequest.Kind.ExtendedPublicKey)),
            CoreKeyRefs.publicKeyRequests(AccountType.HdExtendedKey(accountXprv.serializePrivate()), types),
        )
        assertTrue(CoreKeyRefs.publicKeyRequests(AccountType.HdExtendedKey(accountXprv.serializePublic()), types).isEmpty())
    }
}
