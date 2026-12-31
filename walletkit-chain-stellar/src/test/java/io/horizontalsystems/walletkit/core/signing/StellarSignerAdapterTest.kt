package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.stellarkit.StellarKit
import io.horizontalsystems.walletkit.chain.stellar.StellarChainPlugin
import io.horizontalsystems.walletkit.entities.AccountType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.stellar.sdk.Account
import org.stellar.sdk.AssetTypeNative
import org.stellar.sdk.KeyPair
import org.stellar.sdk.Network
import org.stellar.sdk.Transaction
import org.stellar.sdk.TransactionBuilder
import org.stellar.sdk.operations.PaymentOperation
import java.math.BigDecimal
import java.math.BigInteger

/** The reference is the key pair the Stellar SDK makes of the seed or the secret key the app handed to the kit. */
class StellarSignerAdapterTest {
    private val words = List(11) { "abandon" } + "about"
    private val mnemonic = AccountType.Mnemonic(words, "")

    // SEP-5 test 1: the words, and the secret key and the account id of their first account
    private val sep5Mnemonic = AccountType.Mnemonic("illness spike retreat truth genius clock brain pass fit cave bargain toe".split(" "), "")
    private val sep5SecretKey = AccountType.StellarSecretKey("SBGWSG6BTNCKCOB3DIFBGCVMUPQFYPA2G4O34RMTB343OYPXU5DJDVMN")
    private val sep5AccountId = "GDRXE2BQUC3AZNPVFSCEZ76NJ3WWL25FYFK6RGZGIEKWE4SOOHSUJUJ6"

    // its seed is not the standard BIP39 one: the passphrase is not normalized
    private val nonStandardMnemonic = AccountType.Mnemonic(words, "p\u00E1ss")

    private val hash = ByteArray(32) { it.toByte() }
    private val publicKey = ByteArray(32) { 1 }

    private fun kitKeyPair(type: AccountType): KeyPair = when (type) {
        is AccountType.Mnemonic -> KeyPair.fromBip39Seed(type.seed, 0)
        is AccountType.StellarSecretKey -> KeyPair.fromSecretSeed(type.key)
        else -> error("No key")
    }

    private fun adapter(type: AccountType) = StellarSignerAdapter(
        SigningEnvironment(type).signingKey(type.stellarSigningKey()!!, "stellar"),
        SigningContext.Purpose.Transaction,
    )

    private fun accountId(type: AccountType) = StellarKit.accountId(adapter(type).publicKey)

    private fun transaction(accountId: String): Transaction =
        TransactionBuilder(Account(accountId, 7), Network.PUBLIC)
            .addOperation(
                PaymentOperation.builder().destination(sep5AccountId).asset(AssetTypeNative()).amount(BigDecimal.ONE).build()
            )
            .setTimeout(0)
            .setBaseFee(Transaction.MIN_BASE_FEE)
            .build()

    @Test
    fun keyIsDeclaredForTheAccountsThatSign() {
        val plugin = StellarChainPlugin()
        fun requests(type: AccountType) = plugin.publicKeyRequests(SigningEnvironment(type).account)
        fun request(key: KeyRef) = listOf(PublicKeyRequest(key, PublicKeyRequest.Kind.PublicKey))

        assertEquals(KeyRef.derived(SigningCurve.Ed25519, listOf(44, 148, 0).map { it or Int.MIN_VALUE }), StellarKeyRefs.mnemonicKey)
        assertEquals(request(StellarKeyRefs.mnemonicKey), requests(mnemonic))
        assertEquals(request(KeyRef(SigningCurve.Ed25519, KeyRef.Source.AccountKey)), requests(sep5SecretKey))
        for (other in listOf(AccountType.StellarAddress(sep5AccountId), AccountType.EvmPrivateKey(BigInteger.ONE))) {
            assertNull(other.stellarSigningKey())
            assertTrue(requests(other).isEmpty())
        }
    }

    @Test
    fun accountIdOfTheSep5Vector() {
        assertEquals(sep5AccountId, accountId(sep5Mnemonic))
        assertEquals(sep5AccountId, accountId(sep5SecretKey))
    }

    @Test
    fun accountIdAndSignaturesAreTheOnesOfTheKeyTheKitWasGiven() = runBlocking {
        for (type in listOf(mnemonic, nonStandardMnemonic, sep5Mnemonic, sep5SecretKey)) {
            assertEquals(kitKeyPair(type).accountId, accountId(type))
            assertArrayEquals(kitKeyPair(type).sign(hash), adapter(type).sign(hash))
        }
    }

    // An account of these words has always had the address of the seed as it is stored.
    @Test
    fun standardSeedWouldChangeTheAddressOfANonStandardAccount() {
        assertNotEquals(accountId(AccountType.Mnemonic(words, "pa\u0301ss")), accountId(nonStandardMnemonic))
    }

    @Test
    fun kitSignsAnEnvelopeAsItDidWithTheKeyPair() = runBlocking {
        for (type in listOf(mnemonic, sep5SecretKey)) {
            val unsigned = transaction(accountId(type)).toEnvelopeXdrBase64()
            val expected = transaction(accountId(type)).apply { sign(kitKeyPair(type)) }.toEnvelopeXdrBase64()

            assertEquals(expected, StellarKit.sign(unsigned, adapter(type)))
        }
    }

    @Test
    fun adapterAsksForOneEd25519SignatureOfTheHashAsGiven() = runBlocking {
        val signer = RecordingAccountSigner()

        val signature = StellarSignerAdapter(SigningKey(signer, StellarKeyRefs.mnemonicKey, publicKey, "account", "stellar"), SigningContext.Purpose.Message).sign(hash)

        val request = signer.requests.single()
        assertEquals(StellarKeyRefs.mnemonicKey, request.key)
        assertEquals(SignatureScheme.Ed25519, request.scheme)
        assertArrayEquals(hash, request.payload)
        assertArrayEquals(publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "stellar", SigningContext.Purpose.Message), signer.contexts.single())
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

        val thrown = assertThrows(StellarSignerAdapter.SigningError::class.java) { runBlocking { failingAdapter(failure).sign(hash) } }

        assertNull(thrown.cause)
    }

    private fun failingAdapter(failure: Throwable) = StellarSignerAdapter(
        SigningKey(FailingAccountSigner(failure), StellarKeyRefs.mnemonicKey, publicKey, "account", "stellar"),
        SigningContext.Purpose.Transaction,
    )
}
