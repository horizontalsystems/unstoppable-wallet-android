package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.core.signing.SigningFixture.hex
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest

class SigningKeyTest {
    private val rawKey = BigInteger("4646464646464646464646464646464646464646464646464646464646464646", 16)
    private val evmKeyAccount = SigningFixture.account(AccountType.EvmPrivateKey(rawKey))
    private val tronKeyAccount = SigningFixture.account(AccountType.TronPrivateKey(rawKey))
    private val mnemonicAccount = SigningFixture.account(SigningFixture.mnemonic)
    private val evm = CoreKeyRefs.evm(60)

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    /** The signing keys of the app over a secret source in memory in place of the Keystore one. */
    private class Fixture(account: Account, existingAccounts: Set<String> = setOf(account.id)) {
        val dao = FakeAccountPublicKeysDao(existingAccounts.toMutableSet())
        val logs = mutableListOf<String>()
        val publicKeyManager = SigningFixture.publicKeyManager(dao, log = { logs.add(it) })
        val source = AccountSecret.from(account.type)?.let { InMemorySecretSource(it) }
        val signingKeys = AccountSigningKeys(
            signerProvider = object : ISignerProvider {
                override fun signer(account: Account): IAccountSigner? = source?.let {
                    SoftwareAccountSigner(account.id, SecretReader(it, PendingSecretRequestStore()), publicKeyManager::storedPublicKey) { _, _, _ -> }
                }
            },
            publicKeyManager = publicKeyManager,
        )
    }

    private fun signatures(account: Account, key: KeyRef): String = runBlocking {
        val signingKey = Fixture(account).signingKeys.signingKey(account, key, "chain")
        val signatures = (0 until 16).map {
            signingKey.sign(sha256(byteArrayOf(it.toByte())), SignatureScheme.EcdsaRecoverable, SigningContext.Purpose.Transaction)
        }
        sha256(signatures.reduce(ByteArray::plus)).hex()
    }

    // The values are the ones EvmSignerAdapterTest and TronSignerAdapterTest hold for the
    // private-key signers of the kits: the account's signer returns the bytes the kits made.
    @Test
    fun signaturesAreTheOnesTheKitsMadeWithThePrivateKey() {
        val rawKeySignatures = "cc724b492a4c8be497090f64b44b263b4c240f6390bae7c43ab4102f5bf0a3f1"

        assertEquals("ba80b60ab3004256ca029b0df7569c0bc15d690cafb51a36d0caae420969513a", signatures(mnemonicAccount, evm))
        assertEquals("8d777701c9261b667e5ed4d6c5d61d829b58f6482c2d80cfd1d128203bc0d8fb", signatures(mnemonicAccount, CoreKeyRefs.tron))
        assertEquals(rawKeySignatures, signatures(evmKeyAccount, CoreKeyRefs.secp256k1AccountKey))
        assertEquals(rawKeySignatures, signatures(tronKeyAccount, CoreKeyRefs.secp256k1AccountKey))
    }

    // The values are the ones SolanaSignerAdapterTest holds for the kit's signer of the seed
    // the app handed to it: the same address, and the bytes the kit made.
    @Test
    fun ed25519KeyAndSignaturesAreTheOnesTheSolanaKitMadeWithTheSeed() {
        val solana = KeyRef.derived(SigningCurve.Ed25519, listOf(44, 501, 0, 0).map { KeyRef.hardened(it) })

        fun keyAndSignatures(type: AccountType): String = runBlocking {
            val account = SigningFixture.account(type)
            val signingKey = Fixture(account).signingKeys.signingKey(account, solana, "solana")
            val signatures = (0 until 16).map {
                signingKey.sign(ByteArray(it * 7 + 1) { _ -> it.toByte() }, SignatureScheme.Ed25519, SigningContext.Purpose.Transaction)
            }
            sha256(signatures.fold(signingKey.publicKey, ByteArray::plus)).hex()
        }

        assertEquals("83015a7ccf6602fb66e9575dc84a58976419b430f5db5693855c101181d98ce3", keyAndSignatures(SigningFixture.mnemonic))
        assertEquals("f7139a2b3d4bda8de2b3d1498eafb7c265448fc51b60067ff92e2dc1ef6051de", keyAndSignatures(SigningFixture.nonStandardMnemonic))
    }

    // The values are the ones NearSignerAdapterTest holds for the keys the NEAR kit derives from
    // the seed. The first is the implicit account of the words in the vectors of near-api-js.
    @Test
    fun nearKeyIsTheOneTheNearKitDerivesFromTheSeed() {
        val near = KeyRef.derived(SigningCurve.Ed25519, listOf(44, 397, 0).map { KeyRef.hardened(it) })

        fun publicKey(type: AccountType): String {
            val account = SigningFixture.account(type)
            return Fixture(account).signingKeys.signingKey(account, near, "near-protocol").publicKey.hex()
        }

        assertEquals("5510e2b44cae6eb807e3e0e45d579dda058c274abcba15e5cb84636f5d1ee412", publicKey(SigningFixture.mnemonic))
        assertEquals("9aa7f8356a9bf77f0b7ecddd596f1aec9cf1ba69d105f35fd3a5e162fa9b946e", publicKey(SigningFixture.nonStandardMnemonic))
    }

    // The values are the ones XrpSignerAdapterTest and ThorchainSignerAdapterTest hold for the
    // signers of the kits with the key of the seed: the same address, and the bytes the kits made.
    @Test
    fun compactSignaturesAreTheOnesTheXrpAndThorchainKitsMadeWithTheSeed() {
        fun keyAndSignatures(type: AccountType, coinType: Int): String = runBlocking {
            val path = listOf(KeyRef.hardened(44), KeyRef.hardened(coinType), KeyRef.hardened(0), 0, 0)
            val account = SigningFixture.account(type)
            val signingKey = Fixture(account).signingKeys.signingKey(account, KeyRef.derived(SigningCurve.Secp256k1, path), "chain")
            val signatures = (0 until 16).map {
                signingKey.sign(sha256(byteArrayOf(it.toByte())), SignatureScheme.EcdsaCompact, SigningContext.Purpose.Transaction)
            }
            sha256(signatures.fold(signingKey.publicKey, ByteArray::plus)).hex()
        }

        assertEquals("ac4504c059a0154c9ebe8c0a492e64c96924745e3e9bd57195d815372ec92d34", keyAndSignatures(SigningFixture.mnemonic, coinType = 144))
        assertEquals("f5d16fd2e42acc9dd547fb7693661e7d5e37e2234bc2ee2ab3d02558b2de080c", keyAndSignatures(SigningFixture.nonStandardMnemonic, coinType = 144))
        assertEquals("010029cadde916a1163d74365c68610a031f2b4701eb314daf77f9ba6d2baa18", keyAndSignatures(SigningFixture.mnemonic, coinType = 931))
        assertEquals("28dc973bb7e74748b258db64bc0c4a3c0fb1ca4f9874d7dfc79f4f69f0adc6bf", keyAndSignatures(SigningFixture.nonStandardMnemonic, coinType = 931))
    }

    @Test
    fun storedPublicKeyIsUsedWithoutReadingTheSecret() {
        val fixture = Fixture(mnemonicAccount)
        fixture.publicKeyManager.backfillIfNeeded(listOf(mnemonicAccount))
        val inserts = fixture.dao.insertCount

        val signingKey = fixture.signingKeys.signingKey(mnemonicAccount, evm, "ethereum")

        assertArrayEquals(fixture.publicKeyManager.publicKey(mnemonicAccount, evm), signingKey.publicKey)
        assertEquals(inserts, fixture.dao.insertCount)
        assertEquals(0, fixture.source!!.readCount)
    }

    @Test
    fun missingPublicKeyIsDerivedAndStored() {
        val fixture = Fixture(mnemonicAccount)
        assertNull(fixture.publicKeyManager.publicKey(mnemonicAccount, evm))

        val signingKey = fixture.signingKeys.signingKey(mnemonicAccount, evm, "ethereum")

        // the well-known m/44'/60'/0'/0/0 key of the "abandon ... about" words
        assertEquals("0237b0bb7a8288d38ed49a524b5dc98cff3eb5ca824c9f9dc0dfdb3d9cd600f299", signingKey.publicKey.hex())
        assertArrayEquals(signingKey.publicKey, fixture.publicKeyManager.publicKey(mnemonicAccount, evm))
    }

    @Test
    fun storedValueThatIsNoKeyIsReplaced() {
        val fixture = Fixture(mnemonicAccount)
        val request = PublicKeyRequest(evm, PublicKeyRequest.Kind.PublicKey)
        val expected = Fixture(mnemonicAccount).signingKeys.signingKey(mnemonicAccount, evm, "ethereum").publicKey

        for (invalid in listOf(ByteArray(33), ByteArray(32) { 2 }, byteArrayOf(4) + expected.copyOfRange(1, 33))) {
            fixture.publicKeyManager.store(mnemonicAccount.id, listOf(request), listOf(invalid))

            assertArrayEquals(expected, fixture.signingKeys.signingKey(mnemonicAccount, evm, "ethereum").publicKey)
            assertArrayEquals(expected, fixture.publicKeyManager.publicKey(mnemonicAccount, evm))
        }
    }

    @Test
    fun publicKeyOfAnAccountThatIsNotStoredYetIsStillGiven() {
        val fixture = Fixture(mnemonicAccount, existingAccounts = emptySet())

        val signingKey = fixture.signingKeys.signingKey(mnemonicAccount, evm, "ethereum")

        assertTrue(evm.isValid(signingKey.publicKey))
        assertNull(fixture.publicKeyManager.publicKey(mnemonicAccount, evm))
    }

    // A stored key that is valid is not compared with the secret, so the address is the one of
    // the stored key. What keeps it from signing is the signer.
    @Test
    fun storedKeyOfAnotherAccountCannotSign() {
        val fixture = Fixture(mnemonicAccount)
        val request = PublicKeyRequest(evm, PublicKeyRequest.Kind.PublicKey)
        val foreign = Fixture(evmKeyAccount).signingKeys
            .signingKey(evmKeyAccount, CoreKeyRefs.secp256k1AccountKey, "ethereum").publicKey
        fixture.publicKeyManager.store(mnemonicAccount.id, listOf(request), listOf(foreign))

        val signingKey = fixture.signingKeys.signingKey(mnemonicAccount, evm, "ethereum")

        assertArrayEquals(foreign, signingKey.publicKey)
        assertThrows(AccountSignerError.PublicKeyMismatch::class.java) {
            runBlocking { signingKey.sign(sha256(byteArrayOf(1)), SignatureScheme.EcdsaRecoverable, SigningContext.Purpose.Transaction) }
        }
    }

    @Test
    fun signingKeyThatNamesAnotherPublicKeyCannotSign() {
        val fixture = Fixture(mnemonicAccount)
        val signer = fixture.signingKeys.signingKey(mnemonicAccount, evm, "ethereum")
        val foreign = Fixture(evmKeyAccount).signingKeys
            .signingKey(evmKeyAccount, CoreKeyRefs.secp256k1AccountKey, "ethereum").publicKey
        // the stored key is the right one, and the caller built its payload for another
        val source = InMemorySecretSource(AccountSecret.from(mnemonicAccount.type)!!)
        val accountSigner = SoftwareAccountSigner(
            mnemonicAccount.id, SecretReader(source, PendingSecretRequestStore()), fixture.publicKeyManager::storedPublicKey,
        ) { _, _, _ -> }
        val signingKey = SigningKey(accountSigner, evm, foreign, mnemonicAccount.id, "ethereum")

        assertTrue(evm.isValid(signer.publicKey))
        assertThrows(AccountSignerError.PublicKeyMismatch::class.java) {
            runBlocking { signingKey.sign(sha256(byteArrayOf(1)), SignatureScheme.EcdsaRecoverable, SigningContext.Purpose.Message) }
        }
    }

    @Test
    fun accountWithoutSecretHasNoSigningKey() {
        val watch = SigningFixture.account(AccountType.EvmAddress("0x9858EfFD232B4033E47d90003D41EC34EcaEda94"))

        assertThrows(AccountSigningKeys.KeyError.NoSigner::class.java) {
            Fixture(watch).signingKeys.signingKey(watch, evm, "ethereum")
        }
    }

    @Test
    fun keyOfTheChainByAccountType() {
        assertEquals(evm, SigningFixture.mnemonic.evmSigningKey(60))
        assertEquals(CoreKeyRefs.secp256k1AccountKey, evmKeyAccount.type.evmSigningKey(60))
        assertNull(tronKeyAccount.type.evmSigningKey(60))
        assertNull(AccountType.EvmAddress("0x9858EfFD232B4033E47d90003D41EC34EcaEda94").evmSigningKey(60))

        assertEquals(CoreKeyRefs.tron, SigningFixture.mnemonic.tronSigningKey())
        assertEquals(CoreKeyRefs.secp256k1AccountKey, tronKeyAccount.type.tronSigningKey())
        assertNull(evmKeyAccount.type.tronSigningKey())
        assertNull(AccountType.TronAddress("TLa2f6VPqDgRE67v1736s7bJ8Ray5wYjU7").tronSigningKey())
    }

    @Test
    fun publicKeyValidity() {
        val key = "0237b0bb7a8288d38ed49a524b5dc98cff3eb5ca824c9f9dc0dfdb3d9cd600f299".let { SigningFixture.run { it.hex() } }
        val ed25519 = KeyRef(SigningCurve.Ed25519, KeyRef.Source.AccountKey)

        assertTrue(evm.isValid(key))
        assertFalse(evm.isValid(key.copyOfRange(0, 32)))
        assertFalse(evm.isValid(byteArrayOf(4) + key.copyOfRange(1, 33)))
        assertFalse(evm.isValid(ByteArray(33)))
        // x = 5 is the x coordinate of no point of the curve
        assertFalse(evm.isValid(byteArrayOf(2) + ByteArray(31) + byteArrayOf(5)))
        assertTrue(ed25519.isValid(ByteArray(32)))
        assertFalse(ed25519.isValid(key))
    }
}
