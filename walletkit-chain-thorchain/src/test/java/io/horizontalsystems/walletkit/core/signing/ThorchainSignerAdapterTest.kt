package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.thorchainkit.ThorchainKit
import io.horizontalsystems.thorchainkit.network.Network
import io.horizontalsystems.thorchainkit.transaction.Signer
import io.horizontalsystems.walletkit.chain.thorchain.MayachainChainPlugin
import io.horizontalsystems.walletkit.chain.thorchain.ThorchainChainPlugin
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger
import java.security.MessageDigest

/**
 * The kit's `Signer` with the key of a seed is the reference: signing through the adapter has to
 * return the same bytes.
 *
 * The account's own signer cannot be built here, so [SeedAccountSigner] stands for it and signs
 * as the kit does. [keysAndSignaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo] ties the two
 * together: `SigningKeyTest` of `walletkit` pins the account's signer to the same values.
 */
class ThorchainSignerAdapterTest {
    private val words = List(11) { "abandon" } + "about"
    // the seeds the app handed to the kit: the second is not the standard BIP39 one, its
    // passphrase is not normalized
    private val seed = AccountType.Mnemonic(words, "").seed
    private val passphraseSeed = AccountType.Mnemonic(words, "p\u00E1ss").seed

    /** Holds a key as the signer of an account does, and records what it is asked to sign. */
    private open class SeedAccountSigner(seed: ByteArray) : IAccountSigner {
        private val kitSigner = kitSigner(seed)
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

    private inner class FailingAccountSigner(private val failure: Throwable) : SeedAccountSigner(seed) {
        override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> = throw failure
    }

    private fun adapter(signer: SeedAccountSigner) =
        ThorchainSignerAdapter(SigningKey(signer, ThorchainKeyRefs.key, signer.publicKey, "account", "thorchain"))

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun keyIsDeclaredForAMnemonicAccountOnly() {
        val path = listOf(KeyRef.hardened(44), KeyRef.hardened(931), KeyRef.hardened(0), 0, 0)
        assertEquals(KeyRef.derived(SigningCurve.Secp256k1, path), ThorchainKeyRefs.key)

        for (plugin in listOf(ThorchainChainPlugin(), MayachainChainPlugin())) {
            fun requests(type: AccountType) =
                plugin.publicKeyRequests(Account("account", "Test", type, AccountOrigin.Restored, 0, isBackedUp = true))

            assertEquals(
                listOf(PublicKeyRequest(ThorchainKeyRefs.key, PublicKeyRequest.Kind.PublicKey)),
                requests(AccountType.Mnemonic(words, "")),
            )
            val others = listOf(
                AccountType.ThorchainAddress("thor1gm00vwsfcp48enm4uv9e5dhm37jtd0ye27wrx0"),
                AccountType.MayachainAddress("maya1le9eykyndunax8k24w8fykd8ndx35w2h2fxreh"),
                AccountType.EvmPrivateKey(BigInteger.ONE),
                // its key is known to everyone
                AccountType.Mnemonic(emptyList(), ""),
            )
            for (other in others) {
                assertNull(other.thorchainSigningKey())
                assertTrue(requests(other).isEmpty())
            }
        }
    }

    @Test
    fun adapterAsksForOneCompactSignatureOfTheDigestAsGiven() = runBlocking {
        val signer = SeedAccountSigner(seed)
        val adapter = adapter(signer)
        val digest = sha256(byteArrayOf(1))

        val signature = adapter.sign(digest)

        val request = signer.requests.single()
        assertEquals(ThorchainKeyRefs.key, request.key)
        assertEquals(SignatureScheme.EcdsaCompact, request.scheme)
        assertArrayEquals(digest, request.payload)
        assertArrayEquals(signer.publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "thorchain", SigningContext.Purpose.Transaction), signer.contexts.single())
        assertArrayEquals(signer.publicKey, adapter.publicKey)
        assertArrayEquals(kitSigner(seed).sign(digest), signature)
    }

    @Test
    fun addressesAreTheOnesTheKitDerivesFromTheSeed() {
        for (seed in listOf(seed, passphraseSeed)) {
            val publicKey = adapter(SeedAccountSigner(seed)).publicKey
            for (network in listOf(Network.Mainnet, Network.MayaMainnet)) {
                assertEquals(ThorchainKit.getAddress(seed, network), Signer.address(publicKey, network))
            }
        }
    }

    // SigningKeyTest of walletkit holds the same two values for the signer of an account.
    @Test
    fun keysAndSignaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo() = runBlocking {
        suspend fun keyAndSignatures(seed: ByteArray): String {
            val signer = kitSigner(seed)
            val signatures = (0 until 16).map { signer.sign(sha256(byteArrayOf(it.toByte()))) }
            return sha256(signatures.fold(signer.publicKey, ByteArray::plus)).hex()
        }

        assertEquals("010029cadde916a1163d74365c68610a031f2b4701eb314daf77f9ba6d2baa18", keyAndSignatures(seed))
        assertEquals("28dc973bb7e74748b258db64bc0c4a3c0fb1ca4f9874d7dfc79f4f69f0adc6bf", keyAndSignatures(passphraseSeed))
    }

    @Test
    fun cancellationAndSignerErrorsAreRethrownAsTheyAre() {
        for (failure in listOf(CancellationException(), AccountSignerError.UserCancelled(), AccountSignerError.PublicKeyMismatch())) {
            val thrown = assertThrows(failure.javaClass) {
                runBlocking { adapter(FailingAccountSigner(failure)).sign(ByteArray(32)) }
            }
            assertSame(failure, thrown)
        }
    }

    @Test
    fun anyOtherFailureOfTheSignerBecomesASigningErrorWithoutItsText() {
        val failure = IllegalStateException("account id in a database error")

        val thrown = assertThrows(ThorchainSignerAdapter.SigningError::class.java) {
            runBlocking { adapter(FailingAccountSigner(failure)).sign(ByteArray(32)) }
        }

        assertNull(thrown.cause)
    }

    private companion object {
        fun kitSigner(seed: ByteArray) = Signer(Signer.privateKey(seed, Network.Mainnet))
    }
}
