package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.tronkit.crypto.InternalBouncyCastleProvider
import io.horizontalsystems.tronkit.network.Network
import io.horizontalsystems.tronkit.transaction.Signer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest
import java.security.Security

/**
 * The kit's `Signer` with a private key is the reference: signing through the adapter has to
 * return the same bytes.
 *
 * The account's own signer cannot be built here, so [KeyAccountSigner] stands for it and signs
 * as the kit does. [signaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo] ties the two
 * together: `SigningKeyTest` of `walletkit` pins the account's signer to the same values.
 */
@Suppress("DEPRECATION")
class TronSignerAdapterTest {
    companion object {
        init {
            Security.addProvider(InternalBouncyCastleProvider.getInstance())
        }
    }

    private val words = List(11) { "abandon" } + "about"
    private val mnemonicKey = Signer.privateKey(Mnemonic().toSeed(words, ""), Network.Mainnet)
    private val rawKey = BigInteger("4646464646464646464646464646464646464646464646464646464646464646", 16)

    /** Holds a key as the signer of an account does, and records what it is asked to sign. */
    private class KeyAccountSigner(privateKey: BigInteger) : IAccountSigner {
        private val kitSigner = Signer(privateKey)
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

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun adapterAsksForOneRecoverableSignatureOfItsKey() = runBlocking {
        val signer = KeyAccountSigner(rawKey)
        val adapter = TronSignerAdapter(SigningKey(signer, CoreKeyRefs.tron, signer.publicKey, "account", "tron"))
        val digest = sha256(byteArrayOf(1))

        val signature = adapter.sign(digest)

        val request = signer.requests.single()
        assertEquals(CoreKeyRefs.tron, request.key)
        assertEquals(SignatureScheme.EcdsaRecoverable, request.scheme)
        assertArrayEquals(digest, request.payload)
        assertArrayEquals(signer.publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "tron", SigningContext.Purpose.Transaction), signer.contexts.single())
        assertArrayEquals(signer.publicKey, adapter.publicKey)
        assertArrayEquals(Signer(rawKey).sign(digest), signature)
    }

    @Test
    fun addressIsTheOneOfTheKey() {
        for (key in listOf(mnemonicKey, rawKey)) {
            assertEquals(Signer.address(key, Network.Mainnet), Signer.address(KeyAccountSigner(key).publicKey, Network.Mainnet))
        }
    }

    // SigningKeyTest of walletkit holds the same two values for the signer of an account.
    @Test
    fun signaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo() = runBlocking {
        suspend fun signatures(key: BigInteger): String {
            val signer = Signer(key)
            return sha256((0 until 16).map { signer.sign(sha256(byteArrayOf(it.toByte()))) }.reduce(ByteArray::plus)).hex()
        }

        assertEquals("8d777701c9261b667e5ed4d6c5d61d829b58f6482c2d80cfd1d128203bc0d8fb", signatures(mnemonicKey))
        assertEquals("cc724b492a4c8be497090f64b44b263b4c240f6390bae7c43ab4102f5bf0a3f1", signatures(rawKey))
    }
}
