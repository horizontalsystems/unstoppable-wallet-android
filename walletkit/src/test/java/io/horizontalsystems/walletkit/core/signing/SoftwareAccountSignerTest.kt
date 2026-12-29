package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.Curve
import io.horizontalsystems.hdwalletkit.ECKey
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDWallet
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.walletkit.core.signing.SigningFixture.hex
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.runBlocking
import org.bouncycastle.crypto.digests.KeccakDigest
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest

class SoftwareAccountSignerTest {
    private val accountId = "account"
    private val context = SigningContext(accountId, null, SigningContext.Purpose.Transaction)
    private val digest = sha256("digest".toByteArray())
    private val evm = CoreKeyRefs.evm(60)

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    private fun signer(
        type: AccountType,
        storedPublicKey: (KeyRef) -> ByteArray? = { null },
    ): Pair<IAccountSigner, InMemorySecretSource> {
        val source = InMemorySecretSource(AccountSecret.from(type)!!)
        val reader = SecretReader(source, PendingSecretRequestStore())
        return SoftwareAccountSigner(accountId, reader, { _, key -> storedPublicKey(key) }, { _, _, _ -> }) to source
    }

    private fun publicKey(type: AccountType, key: KeyRef, kind: PublicKeyRequest.Kind = PublicKeyRequest.Kind.PublicKey) =
        runBlocking { signer(type).first.publicKeys(listOf(PublicKeyRequest(key, kind)), context).single() }

    private fun sign(
        type: AccountType,
        key: KeyRef,
        scheme: SignatureScheme,
        payload: ByteArray = digest,
        expectedPublicKey: ByteArray? = null,
        storedPublicKey: (KeyRef) -> ByteArray? = { null },
    ) = runBlocking {
        signer(type, storedPublicKey).first.sign(listOf(SigningRequest(key, scheme, payload, expectedPublicKey)), context).single()
    }

    private fun evmPrivateKey(hex: String) = AccountType.EvmPrivateKey(BigInteger(hex, 16))

    // Vector: the well-known m/44'/60'/0'/0/0 address of the "abandon ... about" words.
    @Test
    fun evmAddressVector() {
        val uncompressed = ECKey.ecParams.curve.decodePoint(publicKey(SigningFixture.mnemonic, evm)).getEncoded(false)
        val hash = ByteArray(32)
        KeccakDigest(256).apply { update(uncompressed, 1, 64) }.doFinal(hash, 0)

        assertEquals("9858effd232b4033e47d90003d41ec34ecaeda94", hash.copyOfRange(12, 32).hex())
    }

    // Vector: BIP86, account 0 and the internal key of its first address.
    @Test
    fun taprootVector() {
        val accountPath = CoreKeyRefs.bitcoinAccountPath(HDWallet.Purpose.BIP86, 0, 0)
        val extended = publicKey(
            SigningFixture.mnemonic,
            KeyRef.derived(SigningCurve.Secp256k1, accountPath),
            PublicKeyRequest.Kind.ExtendedPublicKey,
        )
        val internalKey = publicKey(SigningFixture.mnemonic, KeyRef.derived(SigningCurve.Secp256k1, accountPath + listOf(0, 0)))

        assertEquals(
            "xpub6BgBgsespWvERF3LHQu6CnqdvfEvtMcQjYrcRzx53QJjSxarj2afYWcLteoGVky7D3UKDP9QyrLprQ3VCECoY49yfdDEHGCtMMj92pReUsQ",
            Base58.encode(extended),
        )
        assertEquals("cc8a4bc64d897bddc5fbc2f670f7a8ba0b386779106cf1223c6fc5d7cd6fc115", internalKey.drop(1).toByteArray().hex())
    }

    @Test
    fun extendedKeyAccounts() {
        val seed = Mnemonic().toSeed(SigningFixture.words, "")
        val wallet = HDWallet(seed, 0, HDWallet.Purpose.BIP84)
        val expected = wallet.privateKey(0, 5, 1).pubKey
        val accountKey = wallet.privateKey(0)

        val master = AccountType.HdExtendedKey(HDExtendedKey(seed, HDWallet.Purpose.BIP84).serializePrivate())
        val masterPath = CoreKeyRefs.bitcoinAccountPath(HDWallet.Purpose.BIP84, 0, 0) + listOf(1, 5)
        assertArrayEquals(expected, publicKey(master, KeyRef(SigningCurve.Secp256k1, KeyRef.Source.ExtendedKeyChild(masterPath))))

        val zprv = io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion.zprv
        val account = AccountType.HdExtendedKey(HDExtendedKey(accountKey, zprv).serializePrivate())
        assertArrayEquals(expected, publicKey(account, KeyRef(SigningCurve.Secp256k1, KeyRef.Source.ExtendedKeyChild(listOf(1, 5)))))

        val extended = publicKey(account, CoreKeyRefs.secp256k1AccountKey, PublicKeyRequest.Kind.ExtendedPublicKey)
        assertEquals(HDExtendedKey(accountKey, zprv).serializePublic(), Base58.encode(extended))
    }

    // Vector: SEP-5 test 1, the words and the secret seed of their first account.
    @Test
    fun stellarVector() {
        val words = "illness spike retreat truth genius clock brain pass fit cave bargain toe".split(" ")
        val path = listOf(44, 148, 0).map { KeyRef.hardened(it) }

        val derived = publicKey(AccountType.Mnemonic(words, ""), KeyRef.derived(SigningCurve.Ed25519, path, KeyRef.SeedKind.Bip39Standard))
        assertArrayEquals(derived, publicKey(AccountType.Mnemonic(words, ""), KeyRef.derived(SigningCurve.Ed25519, path)))
        val imported = publicKey(
            AccountType.StellarSecretKey("SBGWSG6BTNCKCOB3DIFBGCVMUPQFYPA2G4O34RMTB343OYPXU5DJDVMN"),
            KeyRef(SigningCurve.Ed25519, KeyRef.Source.AccountKey),
        )

        assertArrayEquals(imported, derived)
    }

    @Test
    fun seedKindOfNonStandardMnemonic() {
        val type = SigningFixture.nonStandardMnemonic
        val asStored = Mnemonic().toSeed(type.words, type.passphrase)
        val standard = Mnemonic().toSeed(type.words, "pa\u0301ss")
        assertTrue(!asStored.contentEquals(standard))

        val path = listOf(44, 148, 0).map { KeyRef.hardened(it) }
        for ((kind, seed) in listOf(KeyRef.SeedKind.AccountDefault to asStored, KeyRef.SeedKind.Bip39Standard to standard)) {
            val privateKey = HDWallet(seed, 148, HDWallet.Purpose.BIP44, Curve.Ed25519).privateKey(0).privKeyBytes
            val expected = Ed25519PrivateKeyParameters(privateKey.takeLast(32).toByteArray(), 0).generatePublicKey().encoded

            assertArrayEquals(expected, publicKey(type, KeyRef.derived(SigningCurve.Ed25519, path, kind)))
        }

        // the keys the app derives today are those of the seed as it is stored
        assertArrayEquals(HDWallet(asStored, 60, HDWallet.Purpose.BIP44).privateKey(0, 0, true).pubKey, publicKey(type, evm))
    }

    @Test
    fun rawKeyAccounts() {
        val key = BigInteger(1, ByteArray(32) { it.toByte() })
        val expected = ECKey(key, true).pubKey

        for (type in listOf(AccountType.EvmPrivateKey(key), AccountType.TronPrivateKey(key))) {
            assertArrayEquals(expected, publicKey(type, CoreKeyRefs.secp256k1AccountKey))

            val signature = sign(type, CoreKeyRefs.secp256k1AccountKey, SignatureScheme.EcdsaRecoverable)
            val recovered = Secp256k1.recoverPublicKey(signature, digest)
            assertArrayEquals(ECKey.ecParams.curve.decodePoint(expected).getEncoded(false), recovered)
        }
    }

    @Test
    fun stellarSecretSeedWithWrongChecksumIsRefused() {
        assertNull(StellarSecretSeed.decode("SBGWSG6BTNCKCOB3DIFBGCVMUPQFYPA2G4O34RMTB343OYPXU5DJDVMM"))
        assertNull(StellarSecretSeed.decode("GBGWSG6BTNCKCOB3DIFBGCVMUPQFYPA2G4O34RMTB343OYPXU5DJDVMN"))
        assertNull(StellarSecretSeed.decode("short"))
    }

    // Vector: RFC 6979 on secp256k1, private key 1 and the SHA-256 of "Satoshi Nakamoto".
    @Test
    fun ecdsaVector() {
        val type = evmPrivateKey("01")
        val expected = "934b1ea10a4b3c1757e2b0c017d0b6143ce3c9a7e6a4a49860d7a6ab210ee3d8" +
            "2442ce9d2b916064108014783e923ec36b49743e2ffa1c4496f01a512aafd9e5"
        val payload = sha256("Satoshi Nakamoto".toByteArray())

        assertEquals(expected, sign(type, CoreKeyRefs.secp256k1AccountKey, SignatureScheme.EcdsaCompact, payload).hex())
        assertEquals(
            expected,
            sign(type, CoreKeyRefs.secp256k1AccountKey, SignatureScheme.EcdsaRecoverable, payload).copyOfRange(0, 64).hex(),
        )
    }

    // Vector: the EIP-155 example, whose v of 37 on chain 1 is recovery id 0.
    @Test
    fun eip155Vector() {
        val type = evmPrivateKey("4646464646464646464646464646464646464646464646464646464646464646")
        val payload = "daf5a779ae972f972197303d7b574746c7ef83eadac0f2791ad23db92e4c8e53".hex()
        val signature = sign(type, CoreKeyRefs.secp256k1AccountKey, SignatureScheme.EcdsaRecoverable, payload)

        assertEquals(
            BigInteger("18515461264373351373200002665853028612451056578545711640558177340181847433846"),
            BigInteger(1, signature.copyOfRange(0, 32)),
        )
        assertEquals(
            BigInteger("46948507304638947509940763649030358759909902576025900602547168820602576006531"),
            BigInteger(1, signature.copyOfRange(32, 64)),
        )
        assertEquals(0, signature[64].toInt())
    }

    @Test
    fun recoverableSignatureForm() {
        val publicKey = ECKey.ecParams.curve.decodePoint(publicKey(SigningFixture.mnemonic, evm)).getEncoded(false)
        val recoveryIds = mutableSetOf<Int>()

        for (i in 0 until 32) {
            val payload = sha256(byteArrayOf(i.toByte()))
            val signature = sign(SigningFixture.mnemonic, evm, SignatureScheme.EcdsaRecoverable, payload)

            assertEquals(65, signature.size)
            assertTrue(BigInteger(1, signature.copyOfRange(32, 64)) <= ECKey.HALF_CURVE_ORDER)
            assertArrayEquals(publicKey, Secp256k1.recoverPublicKey(signature, payload))
            recoveryIds.add(signature[64].toInt())
        }

        assertEquals(setOf(0, 1), recoveryIds)
    }

    // Vector: BIP341 wallet test vectors, the first key path spending input (no script tree).
    @Test
    fun taprootSignatureVector() {
        val type = evmPrivateKey("6b973d88838f27366ed61c9ad6367663045cb456e28335c109e30717ae0c6baa")
        val sigHash = "2514a6272f85cfa0f45eb907fcb0d121b808ed37c6ea160a5a9046ed5526d555".hex()

        assertEquals(
            "ed7c1647cb97379e76892be0cacff57ec4a7102aa24296ca39af7541246d8ff1" +
                "4d38958d4cc1e2e478e4d4a764bbfd835b16d4e314b72937b29833060b87276c",
            sign(type, CoreKeyRefs.secp256k1AccountKey, SignatureScheme.SchnorrTaprootKeyPath, sigHash).hex(),
        )
    }

    @Test
    fun ed25519SignatureVerifies() {
        val message = "a message of any length".toByteArray()
        val key = KeyRef.derived(SigningCurve.Ed25519, listOf(44, 501, 0, 0).map { KeyRef.hardened(it) })
        val signature = sign(SigningFixture.mnemonic, key, SignatureScheme.Ed25519, message)

        val verifier = Ed25519Signer().apply {
            init(false, Ed25519PublicKeyParameters(publicKey(SigningFixture.mnemonic, key), 0))
            update(message, 0, message.size)
        }
        assertTrue(verifier.verifySignature(signature))
    }

    @Test
    fun batchReadsTheSecretOnce() = runBlocking {
        val (signer, source) = signer(SigningFixture.mnemonic)
        val accountPath = CoreKeyRefs.bitcoinAccountPath(HDWallet.Purpose.BIP84, 0, 0)
        val requests = (0 until 5).map {
            SigningRequest(KeyRef.derived(SigningCurve.Secp256k1, accountPath + listOf(0, it)), SignatureScheme.EcdsaCompact, digest)
        }

        val signatures = signer.sign(requests, context)

        assertEquals(1, source.readCount)
        assertEquals(5, signatures.map { it.hex() }.toSet().size)
        requests.zip(signatures).forEach { (request, signature) ->
            assertArrayEquals(signature, sign(SigningFixture.mnemonic, request.key, SignatureScheme.EcdsaCompact))
        }
    }

    @Test
    fun unsupportedKeys() {
        val notHardened = KeyRef.derived(SigningCurve.Ed25519, listOf(KeyRef.hardened(44), 0))
        val cases = listOf(
            SigningFixture.mnemonic to CoreKeyRefs.secp256k1AccountKey,
            SigningFixture.mnemonic to notHardened,
            AccountType.MoneroMnemonic(SigningFixture.words, "") to evm,
            evmPrivateKey("01") to evm,
            evmPrivateKey("01") to KeyRef(SigningCurve.Ed25519, KeyRef.Source.AccountKey),
        )

        for ((type, key) in cases) {
            val error = assertThrows(AccountSignerError.UnsupportedKey::class.java) { publicKey(type, key) }
            assertEquals(key, error.key)
        }
    }

    @Test
    fun keyThatDiffersFromTheStoredOrExpectedOneIsRefused() {
        val publicKey = publicKey(SigningFixture.mnemonic, evm)
        val other = publicKey(SigningFixture.mnemonic, CoreKeyRefs.tron)

        sign(SigningFixture.mnemonic, evm, SignatureScheme.EcdsaRecoverable, expectedPublicKey = publicKey, storedPublicKey = { publicKey })

        assertThrows(AccountSignerError.PublicKeyMismatch::class.java) {
            sign(SigningFixture.mnemonic, evm, SignatureScheme.EcdsaRecoverable, storedPublicKey = { other })
        }
        assertThrows(AccountSignerError.PublicKeyMismatch::class.java) {
            sign(SigningFixture.mnemonic, evm, SignatureScheme.EcdsaRecoverable, expectedPublicKey = other)
        }
    }

    @Test
    fun oneBadRequestStopsTheWholeBatch() {
        val (signer, _) = signer(SigningFixture.mnemonic)
        val requests = listOf(
            SigningRequest(evm, SignatureScheme.EcdsaCompact, digest),
            SigningRequest(evm, SignatureScheme.EcdsaCompact, byteArrayOf(1)),
        )

        assertThrows(AccountSignerError.InvalidPayload::class.java) { runBlocking { signer.sign(requests, context) } }
    }

    @Test
    fun invalidRequests() {
        val (signer, source) = signer(SigningFixture.mnemonic)
        val otherContext = SigningContext("other", null, SigningContext.Purpose.Message)

        assertThrows(AccountSignerError.AccountMismatch::class.java) {
            runBlocking { signer.sign(listOf(SigningRequest(evm, SignatureScheme.EcdsaCompact, digest)), otherContext) }
        }
        assertEquals(0, source.readCount)

        val unsupported = assertThrows(AccountSignerError.UnsupportedScheme::class.java) {
            sign(SigningFixture.mnemonic, evm, SignatureScheme.Ed25519)
        }
        assertEquals(SignatureScheme.Ed25519, unsupported.scheme)

        assertThrows(AccountSignerError.InvalidPayload::class.java) {
            sign(SigningFixture.mnemonic, evm, SignatureScheme.EcdsaCompact, byteArrayOf(1))
        }
        assertThrows(AccountSignerError.InvalidSecret::class.java) {
            sign(evmPrivateKey("00"), CoreKeyRefs.secp256k1AccountKey, SignatureScheme.EcdsaCompact)
        }
    }

    @Test
    fun keyRefEncoding() {
        assertEquals(
            """{"curve":"secp256k1","source":{"derived":{"path":[2147483692,2147483708,2147483648,0,0],"seed":"accountDefault"}}}""",
            evm.encoded,
        )
        assertEquals("""{"curve":"secp256k1","source":{"accountKey":{}}}""", CoreKeyRefs.secp256k1AccountKey.encoded)
        assertEquals(
            """{"curve":"ed25519","source":{"derived":{"path":[2147483692],"seed":"bip39Standard"}}}""",
            KeyRef.derived(SigningCurve.Ed25519, listOf(KeyRef.hardened(44)), KeyRef.SeedKind.Bip39Standard).encoded,
        )
        assertEquals(
            """{"curve":"secp256k1","source":{"extendedKeyChild":{"path":[1,5]}}}""",
            KeyRef(SigningCurve.Secp256k1, KeyRef.Source.ExtendedKeyChild(listOf(1, 5))).encoded,
        )
    }

    @Test
    fun secretIsNotPrinted() {
        val secret = AccountSecret.from(SigningFixture.mnemonic)!!
        assertEquals("AccountSecret(redacted)", "$secret")
    }
}
