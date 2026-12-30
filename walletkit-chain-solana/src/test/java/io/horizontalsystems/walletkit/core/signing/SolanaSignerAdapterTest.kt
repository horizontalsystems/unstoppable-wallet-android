package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.solanakit.Signer
import io.horizontalsystems.solanakit.SolanaKit
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import java.security.MessageDigest

/**
 * The kit's `Signer` with a seed is the reference: signing through the adapter has to return
 * the same bytes.
 *
 * The account's own signer cannot be built here, so [SeedAccountSigner] stands for it and signs
 * as the kit does. [keysAndSignaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo] ties the two
 * together: `SigningKeyTest` of `walletkit` pins the account's signer to the same values.
 */
@Suppress("DEPRECATION")
class SolanaSignerAdapterTest {
    private val words = List(11) { "abandon" } + "about"
    // the seeds the app handed to the kit: the second is not the standard BIP39 one, its
    // passphrase is not normalized
    private val seed = AccountType.Mnemonic(words, "").seed
    private val passphraseSeed = AccountType.Mnemonic(words, "p\u00E1ss").seed

    /** Holds a key as the signer of an account does, and records what it is asked to sign. */
    private class SeedAccountSigner(seed: ByteArray) : IAccountSigner {
        private val kitSigner = Signer.getInstance(seed)
        val requests = mutableListOf<SigningRequest>()
        val contexts = mutableListOf<SigningContext>()

        val publicKey: ByteArray = kitSigner.publicKey

        override val capabilities = SignerCapabilities(requiresUserInteraction = false)

        override suspend fun publicKeys(
            requests: List<PublicKeyRequest>,
            context: SigningContext,
            initiation: SecretInitiation,
        ): List<ByteArray> = error("Not asked for in a signing")

        override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> {
            this.requests.addAll(requests)
            contexts.add(context)
            return requests.map { kitSigner.sign(it.payload) }
        }
    }

    private fun adapter(signer: SeedAccountSigner, publicKey: ByteArray = signer.publicKey, purpose: SigningContext.Purpose) =
        SolanaSignerAdapter(SigningKey(signer, SolanaKeyRefs.key, publicKey, "account", "solana"), purpose)

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun keyIsTheFirstHardenedSolanaAddress() {
        val path = listOf(44, 501, 0, 0).map { it or Int.MIN_VALUE }

        assertEquals(KeyRef.derived(SigningCurve.Ed25519, path), SolanaKeyRefs.key)
        assertEquals(SolanaKeyRefs.key, AccountType.Mnemonic(words, "").solanaSigningKey())
        assertNull(AccountType.SolanaAddress("address").solanaSigningKey())
        assertNull(AccountType.EvmPrivateKey(java.math.BigInteger.ONE).solanaSigningKey())
    }

    @Test
    fun adapterAsksForOneEd25519SignatureOfTheBytesAsGiven() = runBlocking {
        val signer = SeedAccountSigner(seed)
        val adapter = adapter(signer, purpose = SigningContext.Purpose.Message)
        // longer than a digest: the bytes are signed as they are, not hashed first
        val message = ByteArray(200) { it.toByte() }

        val signature = adapter.sign(message)

        val request = signer.requests.single()
        assertEquals(SolanaKeyRefs.key, request.key)
        assertEquals(SignatureScheme.Ed25519, request.scheme)
        assertArrayEquals(message, request.payload)
        assertArrayEquals(signer.publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "solana", SigningContext.Purpose.Message), signer.contexts.single())
        assertArrayEquals(signer.publicKey, adapter.publicKey)
        assertArrayEquals(Signer.getInstance(seed).sign(message), signature)
    }

    @Test
    fun addressIsTheOneTheKitDerivesFromTheSeed() {
        for (seed in listOf(seed, passphraseSeed)) {
            assertEquals(Signer.address(seed), Signer.addressFromPublicKey(SeedAccountSigner(seed).publicKey))
        }
    }

    @Test
    fun kitAcceptsAMessageSignedThroughTheAdapter() = runBlocking {
        val signer = SeedAccountSigner(seed)
        val message = "message".toByteArray()

        val signature = SolanaKit.signMessage(message, adapter(signer, purpose = SigningContext.Purpose.Message))

        assertArrayEquals(Signer.getInstance(seed).sign(message), signature)
    }

    @Test
    fun kitRefusesASignatureOfAnotherKey() {
        val other = SeedAccountSigner(passphraseSeed)
        // the adapter names the key of the account, the signer behind it holds another one
        val adapter = adapter(other, publicKey = SeedAccountSigner(seed).publicKey, purpose = SigningContext.Purpose.Message)

        assertThrows(SolanaKit.SignError.InvalidSignature::class.java) {
            runBlocking { SolanaKit.signMessage("message".toByteArray(), adapter) }
        }
    }

    // SigningKeyTest of walletkit holds the same two values for the signer of an account.
    @Test
    fun keysAndSignaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo() = runBlocking {
        suspend fun keyAndSignatures(seed: ByteArray): String {
            val signer = Signer.getInstance(seed)
            val signatures = (0 until 16).map { signer.sign(ByteArray(it * 7 + 1) { _ -> it.toByte() }) }
            return sha256(signatures.fold(signer.publicKey, ByteArray::plus)).hex()
        }

        assertEquals("83015a7ccf6602fb66e9575dc84a58976419b430f5db5693855c101181d98ce3", keyAndSignatures(seed))
        assertEquals("f7139a2b3d4bda8de2b3d1498eafb7c265448fc51b60067ff92e2dc1ef6051de", keyAndSignatures(passphraseSeed))
    }
}
