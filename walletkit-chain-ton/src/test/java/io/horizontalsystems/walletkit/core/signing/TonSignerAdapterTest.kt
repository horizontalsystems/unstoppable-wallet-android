package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.Curve
import io.horizontalsystems.hdwalletkit.HDWallet
import io.horizontalsystems.tonkit.core.TonWallet
import io.horizontalsystems.walletkit.chain.ton.TonChainPlugin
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

/** The reference is the private key the app derived from the seed itself and handed to the kit. */
class TonSignerAdapterTest {
    private val words = List(11) { "abandon" } + "about"
    private val mnemonic = AccountType.Mnemonic(words, "")

    // its seed is not the standard BIP39 one: the passphrase is not normalized
    private val nonStandardMnemonic = AccountType.Mnemonic(words, "p\u00E1ss")

    private val hash = ByteArray(32) { it.toByte() }
    private val publicKey = ByteArray(32) { 1 }

    private fun privateKey(type: AccountType.Mnemonic): BigInteger =
        HDWallet(type.seed, 607, HDWallet.Purpose.BIP44, Curve.Ed25519).privateKey(0).privKey

    private fun ByteArray.padded() = ByteArray(32 - size) + this

    private fun privateKeyBytes(type: AccountType.Mnemonic) =
        privateKey(type).toByteArray().takeLast(32).toByteArray().padded()

    private fun kitWallet(type: AccountType.Mnemonic) = TonWallet.Seed(privateKeyBytes(type))

    private fun kitSignature(type: AccountType.Mnemonic): ByteArray = Ed25519Signer().run {
        init(true, Ed25519PrivateKeyParameters(privateKeyBytes(type), 0))
        update(hash, 0, hash.size)
        generateSignature()
    }

    private fun adapter(type: AccountType) = TonSignerAdapter(
        SigningEnvironment(type).signingKey(TonKeyRefs.key, "the-open-network"),
        SigningContext.Purpose.Transaction,
    )

    private fun address(type: AccountType) = TonWallet.PublicKey(adapter(type).publicKey).address

    @Test
    fun keyIsDeclaredForAMnemonicAccountOnly() {
        val plugin = TonChainPlugin()
        fun requests(type: AccountType) = plugin.publicKeyRequests(SigningEnvironment(type).account)

        assertEquals(KeyRef.derived(SigningCurve.Ed25519, listOf(44, 607, 0).map { it or Int.MIN_VALUE }), TonKeyRefs.key)
        assertEquals(listOf(PublicKeyRequest(TonKeyRefs.key, PublicKeyRequest.Kind.PublicKey)), requests(mnemonic))
        for (other in listOf(AccountType.TonAddress("ton"), AccountType.EvmPrivateKey(BigInteger.ONE))) {
            assertNull(other.tonSigningKey())
            assertTrue(requests(other).isEmpty())
        }
    }

    // The iOS app holds the same address for these words.
    @Test
    fun addressOfTheTestWords() {
        assertEquals("UQAzWZa6nM5mJev91wGc7VCSfBoIsYRqKJpV78N8Add9-RKY", address(mnemonic).toUserFriendly(false))
    }

    @Test
    fun addressAndSignaturesAreTheOnesOfThePrivateKeyTheKitWasGiven() = runBlocking {
        for (type in listOf(mnemonic, nonStandardMnemonic)) {
            assertEquals(kitWallet(type).address, address(type))
            assertArrayEquals(kitSignature(type), adapter(type).sign(hash))
        }
    }

    // About one key in 500 is a number of 31 bytes or fewer. The app handed it to the kit without
    // its leading zeros, and the kit refused it, so that the account had no TON wallet.
    @Test
    fun keyWithLeadingZerosHasAWallet() = runBlocking {
        val type = AccountType.Mnemonic(words, "812")
        assertEquals(31, privateKey(type).toByteArray().size)

        assertEquals(kitWallet(type).address, address(type))
        assertArrayEquals(kitSignature(type), adapter(type).sign(hash))
    }

    @Test
    fun adapterAsksForOneEd25519SignatureOfTheHashAsGiven() = runBlocking {
        val signer = RecordingAccountSigner()

        val signature = TonSignerAdapter(SigningKey(signer, TonKeyRefs.key, publicKey, "account", "the-open-network"), SigningContext.Purpose.Message).sign(hash)

        val request = signer.requests.single()
        assertEquals(TonKeyRefs.key, request.key)
        assertEquals(SignatureScheme.Ed25519, request.scheme)
        assertArrayEquals(hash, request.payload)
        assertArrayEquals(publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "the-open-network", SigningContext.Purpose.Message), signer.contexts.single())
        assertEquals(64, signature.size)
    }

    @Test
    fun cancellationAndSignerErrorsAreRethrownAsTheyAre() {
        for (failure in listOf(CancellationException(), AccountSignerError.UserCancelled(), AccountSignerError.PublicKeyMismatch())) {
            val thrown = assertThrows(failure.javaClass) { runBlocking { failingAdapter(failure).sign(hash) } }
            assertSame(failure, thrown)
        }
    }

    @Test
    fun anyOtherFailureOfTheSignerBecomesASigningErrorWithoutItsText() {
        val failure = IllegalStateException("account id in a database error")

        val thrown = assertThrows(TonSignerAdapter.SigningError::class.java) { runBlocking { failingAdapter(failure).sign(hash) } }

        assertNull(thrown.cause)
    }

    private fun failingAdapter(failure: Throwable) = TonSignerAdapter(
        SigningKey(FailingAccountSigner(failure), TonKeyRefs.key, publicKey, "account", "the-open-network"),
        SigningContext.Purpose.Transaction,
    )
}
