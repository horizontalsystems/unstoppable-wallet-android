package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.ethereumkit.core.signer.ExternalSigner
import io.horizontalsystems.ethereumkit.core.signer.Signer
import io.horizontalsystems.ethereumkit.crypto.CryptoUtils
import io.horizontalsystems.ethereumkit.crypto.InternalBouncyCastleProvider
import io.horizontalsystems.ethereumkit.models.Address
import io.horizontalsystems.ethereumkit.models.Chain
import io.horizontalsystems.ethereumkit.models.GasPrice
import io.horizontalsystems.hdwalletkit.Mnemonic
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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
class EvmSignerAdapterTest {
    companion object {
        init {
            Security.addProvider(InternalBouncyCastleProvider.getInstance())
        }
    }

    private val words = List(11) { "abandon" } + "about"
    private val mnemonicKey = Signer.privateKey(Mnemonic().toSeed(words, ""), Chain.Ethereum)
    private val rawKey = BigInteger("4646464646464646464646464646464646464646464646464646464646464646", 16)
    private val keys = listOf(mnemonicKey, rawKey)

    private val to = Address("0x3535353535353535353535353535353535353535")
    private val input = ByteArray(36) { it.toByte() }

    private val typedData = """
        {
            "types": {
                "EIP712Domain": [
                    {"name": "name", "type": "string"}, {"name": "version", "type": "string"},
                    {"name": "chainId", "type": "uint256"}, {"name": "verifyingContract", "type": "address"}
                ],
                "Person": [{"name": "name", "type": "string"}, {"name": "wallet", "type": "address"}],
                "Mail": [{"name": "from", "type": "Person"}, {"name": "to", "type": "Person"}, {"name": "contents", "type": "string"}]
            },
            "primaryType": "Mail",
            "domain": {"name": "Ether Mail", "version": "1", "chainId": 1, "verifyingContract": "0xCcCCccccCCCCcCCCCCCcCcCccCcCCCcCcccccccC"},
            "message": {
                "from": {"name": "Cow", "wallet": "0xCD2a3d9F938E13CD947Ec05AbC7FE734Df8DD826"},
                "to": {"name": "Bob", "wallet": "0xbBbBBBBbbBBBbbbBbbBbbbbBBbBbbbbBbBbbBBbB"},
                "contents": "Hello, Bob!"
            }
        }
    """.trimIndent()

    /** Holds a key as the signer of an account does, and records what it is asked to sign. */
    private class KeyAccountSigner(private val privateKey: BigInteger) : IAccountSigner {
        val requests = mutableListOf<SigningRequest>()
        val contexts = mutableListOf<SigningContext>()

        val publicKey: ByteArray = CryptoUtils.ecKeyFromPrivate(privateKey).publicKeyPoint.getEncoded(true)

        override val capabilities = SignerCapabilities(requiresUserInteraction = false)

        override suspend fun publicKeys(
            requests: List<PublicKeyRequest>,
            context: SigningContext,
            initiation: SecretInitiation,
        ): List<ByteArray> = error("Not asked for in a signing")

        override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> {
            this.requests.addAll(requests)
            contexts.add(context)
            return requests.map { CryptoUtils.ellipticSign(it.payload, privateKey) }
        }
    }

    private fun signingKey(signer: KeyAccountSigner, publicKey: ByteArray = signer.publicKey) =
        SigningKey(signer, CoreKeyRefs.evm(Chain.Ethereum.coinType), publicKey, "account", "ethereum")

    private fun externalSigner(privateKey: BigInteger, purpose: SigningContext.Purpose = SigningContext.Purpose.Transaction) =
        ExternalSigner(Chain.Ethereum, EvmSignerAdapter(signingKey(KeyAccountSigner(privateKey)), purpose))

    private fun sha256(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)

    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    @Test
    fun adapterAsksForOneRecoverableSignatureOfItsKey() = runBlocking {
        val signer = KeyAccountSigner(rawKey)
        val adapter = EvmSignerAdapter(signingKey(signer), SigningContext.Purpose.TypedData)
        val digest = sha256(byteArrayOf(1))

        val signature = adapter.sign(digest)

        val request = signer.requests.single()
        assertEquals(CoreKeyRefs.evm(Chain.Ethereum.coinType), request.key)
        assertEquals(SignatureScheme.EcdsaRecoverable, request.scheme)
        assertArrayEquals(digest, request.payload)
        assertArrayEquals(signer.publicKey, request.expectedPublicKey)
        assertEquals(SigningContext("account", "ethereum", SigningContext.Purpose.TypedData), signer.contexts.single())
        assertArrayEquals(signer.publicKey, adapter.publicKey)
        assertArrayEquals(CryptoUtils.ellipticSign(digest, rawKey), signature)
    }

    @Test
    fun transactionsMatchTheKeySigner() = runBlocking {
        val gasPrices = listOf(GasPrice.Legacy(20_000_000_000), GasPrice.Eip1559(30_000_000_000, 1_500_000_000))

        for (key in keys) {
            for (gasPrice in gasPrices) {
                val expected = Signer.getInstance(key, Chain.Ethereum)
                    .signedTransaction(to, BigInteger.TEN.pow(18), input, gasPrice, 21_000, 9)
                val actual = externalSigner(key).signedTransaction(to, BigInteger.TEN.pow(18), input, gasPrice, 21_000, 9)

                assertArrayEquals(expected, actual)
            }
        }
    }

    @Test
    fun messagesAndTypedDataMatchTheKeySigner() = runBlocking {
        val message = "Hello, dApp".toByteArray()

        for (key in keys) {
            val reference = Signer.getInstance(key, Chain.Ethereum)

            assertArrayEquals(reference.signByteArray(message), externalSigner(key, SigningContext.Purpose.Message).signed(message))
            assertArrayEquals(
                reference.signTypedData(typedData),
                externalSigner(key, SigningContext.Purpose.TypedData).sign(eip712TypedData = typedData),
            )
        }
    }

    @Test
    fun addressIsTheOneOfTheKey() {
        for (key in keys) {
            assertEquals(Signer.address(key), externalSigner(key).address)
            assertEquals(Signer.address(key), Signer.address(KeyAccountSigner(key).publicKey))
        }
    }

    @Test
    fun signatureOfAnotherKeyIsRefused() {
        val other = KeyAccountSigner(mnemonicKey)
        // the signing key names the public key of the raw key, and the signer behind it holds another
        val adapter = EvmSignerAdapter(signingKey(other, KeyAccountSigner(rawKey).publicKey), SigningContext.Purpose.Message)

        assertThrows(ExternalSigner.SignError.InvalidSignature::class.java) {
            runBlocking { ExternalSigner(Chain.Ethereum, adapter).signed("message".toByteArray()) }
        }
    }

    // SigningKeyTest of walletkit holds the same two values for the signer of an account.
    @Test
    fun signaturesOfTheKitAreTheOnesTheAccountSignerIsPinnedTo() {
        fun signatures(key: BigInteger) =
            sha256((0 until 16).map { CryptoUtils.ellipticSign(sha256(byteArrayOf(it.toByte())), key) }.reduce(ByteArray::plus)).hex()

        assertEquals("ba80b60ab3004256ca029b0df7569c0bc15d690cafb51a36d0caae420969513a", signatures(mnemonicKey))
        assertEquals("cc724b492a4c8be497090f64b44b263b4c240f6390bae7c43ab4102f5bf0a3f1", signatures(rawKey))
    }
}
