package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.nearkit.transaction.MessagePayload
import io.horizontalsystems.nearkit.transaction.Signer
import io.horizontalsystems.walletkit.chain.near.NearChainPlugin
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigInteger

/**
 * The kit's `Signer` with a seed is the reference: signing through the adapter has to return
 * the same bytes.
 *
 * The account's own signer cannot be built here, so [SeedAccountSigner] stands for it.
 * [keysOfTheKitAreTheOnesTheAccountSignerIsPinnedTo] ties the two together: `SigningKeyTest` of
 * `walletkit` pins the account's signer to the same keys.
 */
@Suppress("DEPRECATION")
class NearSignerAdapterTest {
    private val words = List(11) { "abandon" } + "about"
    // the seeds the app handed to the kit: the second is not the standard BIP39 one, its
    // passphrase is not normalized
    private val seed = AccountType.Mnemonic(words, "").seed
    private val passphraseSeed = AccountType.Mnemonic(words, "p\u00E1ss").seed

    private open class SeedAccountSigner(seed: ByteArray) : IAccountSigner {
        private val privateKey = Ed25519PrivateKeyParameters(Signer.privateKey(seed), 0)
        val requests = mutableListOf<SigningRequest>()
        val contexts = mutableListOf<SigningContext>()

        val publicKey: ByteArray = privateKey.generatePublicKey().encoded

        override val capabilities = SignerCapabilities(requiresUserInteraction = false)

        override suspend fun publicKeys(
            requests: List<PublicKeyRequest>,
            context: SigningContext,
            initiation: SecretInitiation,
        ): List<ByteArray> = error("Not asked for in a signing")

        override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> {
            this.requests.addAll(requests)
            contexts.add(context)
            return requests.map {
                Ed25519Signer().run {
                    init(true, privateKey)
                    update(it.payload, 0, it.payload.size)
                    generateSignature()
                }
            }
        }
    }

    private inner class FailingAccountSigner(private val failure: Throwable) : SeedAccountSigner(seed) {
        override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> = throw failure
    }

    private fun adapter(signer: SeedAccountSigner, purpose: SigningContext.Purpose = SigningContext.Purpose.Transaction) =
        NearSignerAdapter(SigningKey(signer, NearKeyRefs.key, signer.publicKey, "account", "near-protocol"), purpose)

    private fun payload(message: String) = MessagePayload(message, ByteArray(32) { 7 }, "app.near")

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun keyIsDeclaredForAMnemonicAccountOnly() {
        val path = listOf(44, 397, 0).map { it or Int.MIN_VALUE }
        val plugin = NearChainPlugin()
        fun requests(type: AccountType) =
            plugin.publicKeyRequests(Account("account", "Test", type, AccountOrigin.Restored, 0, isBackedUp = true))

        assertEquals(KeyRef.derived(SigningCurve.Ed25519, path), NearKeyRefs.key)
        assertEquals(
            listOf(PublicKeyRequest(NearKeyRefs.key, PublicKeyRequest.Kind.PublicKey)),
            requests(AccountType.Mnemonic(words, "")),
        )
        for (other in listOf(AccountType.NearAddress("alice.near"), AccountType.EvmPrivateKey(BigInteger.ONE))) {
            assertNull(other.nearSigningKey())
            assertTrue(requests(other).isEmpty())
        }
    }

    @Test
    fun adapterAsksForOneEd25519SignatureOfTheHashAsGiven() = runBlocking {
        val signer = SeedAccountSigner(seed)
        val adapter = adapter(signer, SigningContext.Purpose.Message)
        val hash = payload("message").hash()

        val signature = adapter.sign(hash)

        val request = signer.requests.single()
        assertEquals(NearKeyRefs.key, request.key)
        assertEquals(SignatureScheme.Ed25519, request.scheme)
        assertArrayEquals(hash, request.payload)
        assertArrayEquals(signer.publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "near-protocol", SigningContext.Purpose.Message), signer.contexts.single())
        assertArrayEquals(signer.publicKey, adapter.publicKey)
        assertArrayEquals(Signer.getInstance(seed).sign(payload("message")), signature)
    }

    @Test
    fun addressIsTheOneTheKitDerivesFromTheSeed() {
        for (seed in listOf(seed, passphraseSeed)) {
            assertEquals(Signer.publicKey(seed).implicitAccountId, Signer.address(adapter(SeedAccountSigner(seed)).publicKey))
        }
    }

    // SigningKeyTest of walletkit holds the same two values for the signer of an account.
    @Test
    fun keysOfTheKitAreTheOnesTheAccountSignerIsPinnedTo() {
        assertEquals("5510e2b44cae6eb807e3e0e45d579dda058c274abcba15e5cb84636f5d1ee412", Signer.publicKey(seed).data.hex())
        assertEquals("9aa7f8356a9bf77f0b7ecddd596f1aec9cf1ba69d105f35fd3a5e162fa9b946e", Signer.publicKey(passphraseSeed).data.hex())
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

        val thrown = assertThrows(NearSignerAdapter.SigningError::class.java) {
            runBlocking { adapter(FailingAccountSigner(failure)).sign(ByteArray(32)) }
        }

        assertNull(thrown.cause)
    }
}
