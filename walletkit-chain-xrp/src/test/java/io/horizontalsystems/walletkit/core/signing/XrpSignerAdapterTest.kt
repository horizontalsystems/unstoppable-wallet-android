package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.chain.xrp.XrpChainPlugin
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.xrpkit.XrpKit
import io.horizontalsystems.xrpkit.transaction.Signer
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
class XrpSignerAdapterTest {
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
        XrpSignerAdapter(SigningKey(signer, XrpKeyRefs.key, signer.publicKey, "account", "xrp"))

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun keyIsDeclaredForAMnemonicAccountOnly() {
        val path = listOf(KeyRef.hardened(44), KeyRef.hardened(144), KeyRef.hardened(0), 0, 0)
        assertEquals(KeyRef.derived(SigningCurve.Secp256k1, path), XrpKeyRefs.key)

        val plugin = XrpChainPlugin()
        fun requests(type: AccountType) =
            plugin.publicKeyRequests(Account("account", "Test", type, AccountOrigin.Restored, 0, isBackedUp = true))

        assertEquals(
            listOf(PublicKeyRequest(XrpKeyRefs.key, PublicKeyRequest.Kind.PublicKey)),
            requests(AccountType.Mnemonic(words, "")),
        )
        val others = listOf(AccountType.XrpAddress("rHb9CJAWyB4rj91VRWn96DkukG4bwdtyTh"), AccountType.EvmPrivateKey(BigInteger.ONE))
        for (other in others) {
            assertNull(other.xrpSigningKey())
            assertTrue(requests(other).isEmpty())
        }
    }

    @Test
    fun adapterAsksForOneCompactSignatureOfTheDigestAsGiven() = runBlocking {
        val signer = SeedAccountSigner(seed)
        val adapter = adapter(signer)
        val digest = sha256(byteArrayOf(1))

        val signature = adapter.sign(digest)

        val request = signer.requests.single()
        assertEquals(XrpKeyRefs.key, request.key)
        assertEquals(SignatureScheme.EcdsaCompact, request.scheme)
        assertArrayEquals(digest, request.payload)
        assertArrayEquals(signer.publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "xrp", SigningContext.Purpose.Transaction), signer.contexts.single())
        assertArrayEquals(signer.publicKey, adapter.publicKey)
        assertArrayEquals(kitSigner(seed).sign(digest), signature)
    }

    @Test
    fun addressIsTheOneTheKitDerivesFromTheSeed() {
        for (seed in listOf(seed, passphraseSeed)) {
            assertEquals(XrpKit.getAddress(seed), Signer.address(adapter(SeedAccountSigner(seed)).publicKey))
        }
        // the first XRP address of the words, as other wallets derive it
        assertEquals("rHsMGQEkVNJmpGWs8XUBoTBiAAbwxZN5v3", Signer.address(adapter(SeedAccountSigner(seed)).publicKey))
    }

    // SigningKeyTest of walletkit holds the same two values for the signer of an account.
    @Test
    fun keysAndSignaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo() = runBlocking {
        suspend fun keyAndSignatures(seed: ByteArray): String {
            val signer = kitSigner(seed)
            val signatures = (0 until 16).map { signer.sign(sha256(byteArrayOf(it.toByte()))) }
            return sha256(signatures.fold(signer.publicKey, ByteArray::plus)).hex()
        }

        assertEquals("ac4504c059a0154c9ebe8c0a492e64c96924745e3e9bd57195d815372ec92d34", keyAndSignatures(seed))
        assertEquals("f5d16fd2e42acc9dd547fb7693661e7d5e37e2234bc2ee2ab3d02558b2de080c", keyAndSignatures(passphraseSeed))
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

        val thrown = assertThrows(XrpSignerAdapter.SigningError::class.java) {
            runBlocking { adapter(FailingAccountSigner(failure)).sign(ByteArray(32)) }
        }

        assertNull(thrown.cause)
    }

    private companion object {
        fun kitSigner(seed: ByteArray) = Signer(Signer.privateKey(seed))
    }
}
