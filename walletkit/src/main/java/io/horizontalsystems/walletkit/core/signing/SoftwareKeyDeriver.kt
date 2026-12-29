package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.bitcoincore.crypto.schnorr.Schnorr
import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.Curve
import io.horizontalsystems.hdwalletkit.ECKey
import io.horizontalsystems.hdwalletkit.HDDerivationException
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.hdwalletkit.HDExtendedKeyVersion
import io.horizontalsystems.hdwalletkit.HDKey
import io.horizontalsystems.hdwalletkit.HDKeyDerivation
import io.horizontalsystems.hdwalletkit.Mnemonic
import io.horizontalsystems.walletkit.core.signing.Secp256k1.toFixedBytes
import io.horizontalsystems.walletkit.entities.normalizeNFKD
import org.bouncycastle.crypto.params.Ed25519PrivateKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.math.BigInteger

/**
 * Everything the software signer does with secret bytes: seed, child keys, public keys and
 * signatures. It lives inside one `withSecret` call and must not be kept. The seed of each
 * kind and every key are derived once.
 *
 * Nothing here is wiped. The seed, the derived keys and the copies the libraries make of them
 * are byte arrays, strings and `BigInteger`s, whose memory is only released when this object
 * goes away.
 */
internal class SoftwareKeyDeriver(private val secret: AccountSecret) {

    private val seeds = mutableMapOf<KeyRef.SeedKind, ByteArray>()
    private val hdKeys = mutableMapOf<HDNode, HDKey>()

    /** An extended public key needs the chain code, which only the HD keys carry. */
    fun publicKey(request: PublicKeyRequest): ByteArray = when (request.kind) {
        PublicKeyRequest.Kind.PublicKey -> publicKey(request.key.curve, privateKey(request.key))
        PublicKeyRequest.Kind.ExtendedPublicKey -> {
            val hdKey = hdKey(request.key)?.takeIf { request.key.curve == SigningCurve.Secp256k1 }
                ?: throw AccountSignerError.UnsupportedKey(request.key)
            Base58.decode(hdKey.serializePublic(extendedPublicKeyVersion(secret).value))
        }
    }

    /**
     * Every request is checked before the first signature is made. [storedPublicKeys] holds
     * the public keys the app shows addresses from; a key that differs from its entry is
     * refused.
     */
    fun sign(requests: List<SigningRequest>, storedPublicKeys: Map<KeyRef, ByteArray?>): List<ByteArray> {
        requests.forEach { validate(it, storedPublicKeys[it.key]) }

        return requests.map { sign(it) }
    }

    private fun validate(request: SigningRequest, storedPublicKey: ByteArray?) {
        val scheme = request.scheme

        val unfit = when {
            request.key.curve != scheme.curve -> AccountSignerError.UnsupportedScheme(scheme)
            scheme != SignatureScheme.Ed25519 && request.payload.size != DIGEST_SIZE -> AccountSignerError.InvalidPayload(scheme)
            else -> null
        }
        if (unfit != null) throw unfit

        val publicKey = publicKey(request.key.curve, privateKey(request.key))

        if (listOfNotNull(storedPublicKey, request.expectedPublicKey).any { !it.contentEquals(publicKey) }) {
            throw AccountSignerError.PublicKeyMismatch()
        }
    }

    private fun sign(request: SigningRequest): ByteArray {
        val payload = request.payload
        val privateKey = privateKey(request.key)

        return when (request.scheme) {
            SignatureScheme.EcdsaRecoverable -> Secp256k1.signRecoverable(payload, privateKey)
            SignatureScheme.EcdsaCompact -> Secp256k1.signCompact(payload, privateKey)
            SignatureScheme.SchnorrTaprootKeyPath -> {
                val outputKey = ECKey(BigInteger(1, privateKey), true).tweakedOutputKey
                // the auxiliary randomness is zero, as in the Bitcoin kit
                Schnorr.sign(payload, outputKey.privKey.toFixedBytes(), ByteArray(DIGEST_SIZE))
            }
            SignatureScheme.Ed25519 -> Ed25519Signer().run {
                init(true, Ed25519PrivateKeyParameters(privateKey, 0))
                update(payload, 0, payload.size)
                generateSignature()
            }
        }
    }

    private fun privateKey(key: KeyRef): ByteArray {
        val privateKey = hdKey(key)?.privKey?.toFixedBytes() ?: accountKey(key)

        // An account saved by an earlier version may hold an invalid key
        if (key.curve == SigningCurve.Secp256k1 && !Secp256k1.isValidPrivateKey(privateKey)) {
            throw AccountSignerError.InvalidSecret()
        }

        return privateKey
    }

    private fun accountKey(key: KeyRef): ByteArray {
        val data = when {
            key.source != KeyRef.Source.AccountKey -> null
            key.curve == SigningCurve.Secp256k1 && secret is AccountSecret.EvmPrivateKey -> secret.data
            key.curve == SigningCurve.Secp256k1 && secret is AccountSecret.TronPrivateKey -> secret.data
            key.curve == SigningCurve.Ed25519 && secret is AccountSecret.StellarSecretKey ->
                StellarSecretSeed.decode(secret.secretSeed) ?: throw AccountSignerError.InvalidSecret()
            else -> null
        }

        return data ?: throw AccountSignerError.UnsupportedKey(key)
    }

    /** `null` when the key is not one of an HD tree. */
    private fun hdKey(key: KeyRef): HDKey? {
        val source = key.source
        val isSecp256k1 = key.curve == SigningCurve.Secp256k1

        return when {
            source is KeyRef.Source.Derived && secret is AccountSecret.Mnemonic -> {
                // SLIP-10 has no non-hardened ed25519 keys
                if (!isSecp256k1 && source.path.any { it and KeyRef.HARDENED_BIT == 0 }) {
                    throw AccountSignerError.UnsupportedKey(key)
                }
                // one seed for both kinds when the stored form is the standard one
                val seedKind = if (secret.isBip39Compliant) KeyRef.SeedKind.Bip39Standard else source.seed
                hdKey(HDNode(HDRoot.Seed(seedKind, key.curve), source.path))
            }
            source is KeyRef.Source.ExtendedKeyChild && secret is AccountSecret.HdExtendedKey && isSecp256k1 ->
                hdKey(HDNode(HDRoot.ExtendedKey, source.path))
            source == KeyRef.Source.AccountKey && secret is AccountSecret.HdExtendedKey && isSecp256k1 ->
                hdKey(HDNode(HDRoot.ExtendedKey, emptyList()))
            else -> null
        }
    }

    private fun hdKey(node: HDNode): HDKey = hdKeys.getOrPut(node) {
        val index = node.path.lastOrNull() ?: return@getOrPut rootKey(node.root)
        val parent = hdKey(HDNode(node.root, node.path.dropLast(1)))
        val hardened = index and KeyRef.HARDENED_BIT != 0

        try {
            HDKeyDerivation.deriveChildKey(parent, index and KeyRef.HARDENED_BIT.inv(), hardened, node.root.curve)
        } catch (e: HDDerivationException) {
            // BIP32 leaves a path without a key with a probability below 2^-127
            throw AccountSignerError.UnsupportedKey(KeyRef(node.root.signingCurve, KeyRef.Source.ExtendedKeyChild(node.path)))
                .apply { initCause(e) }
        }
    }

    private fun rootKey(root: HDRoot): HDKey = when (root) {
        is HDRoot.Seed -> HDKeyDerivation.createRootKey(seed(root.kind), root.curve)
        HDRoot.ExtendedKey -> {
            val serialized = (secret as? AccountSecret.HdExtendedKey)?.keySerialized
                ?: throw AccountSignerError.SecretUnavailable()

            // The checksum of an xprv does not cover the validity of its key
            val key = try {
                HDExtendedKey(serialized).key
            } catch (e: HDExtendedKey.ParsingError) {
                throw AccountSignerError.InvalidSecret().apply { initCause(e) }
            } catch (e: IllegalArgumentException) {
                throw AccountSignerError.InvalidSecret().apply { initCause(e) }
            }

            if (!key.hasPrivKey() || !Secp256k1.isValidPrivateKey(key.privKey.toFixedBytes())) {
                throw AccountSignerError.InvalidSecret()
            }
            key
        }
    }

    private fun seed(kind: KeyRef.SeedKind): ByteArray = seeds.getOrPut(kind) {
        val mnemonic = secret as? AccountSecret.Mnemonic ?: throw AccountSignerError.SecretUnavailable()

        val (words, passphrase) = when (kind) {
            KeyRef.SeedKind.AccountDefault -> mnemonic.words to mnemonic.passphrase
            KeyRef.SeedKind.Bip39Standard -> mnemonic.words.map { it.normalizeNFKD() } to mnemonic.passphrase.normalizeNFKD()
        }

        try {
            Mnemonic().toSeed(words, passphrase)
        } catch (e: Mnemonic.MnemonicException) {
            throw AccountSignerError.InvalidSecret().apply { initCause(e) }
        }
    }

    private sealed class HDRoot {
        data class Seed(val kind: KeyRef.SeedKind, val signingCurve: SigningCurve) : HDRoot()
        data object ExtendedKey : HDRoot()

        val curve: Curve
            get() = when (this) {
                is Seed -> if (signingCurve == SigningCurve.Ed25519) Curve.Ed25519 else Curve.Secp256K1
                ExtendedKey -> Curve.Secp256K1
            }
    }

    private val HDRoot.signingCurve: SigningCurve
        get() = (this as? HDRoot.Seed)?.signingCurve ?: SigningCurve.Secp256k1

    private data class HDNode(val root: HDRoot, val path: List<Int>)

    private companion object {
        const val DIGEST_SIZE = 32
    }
}

private fun publicKey(curve: SigningCurve, privateKey: ByteArray): ByteArray = when (curve) {
    SigningCurve.Secp256k1 -> Secp256k1.publicKey(privateKey)
    SigningCurve.Ed25519 -> Ed25519PrivateKeyParameters(privateKey, 0).generatePublicKey().encoded
}

/** Whether the standard BIP39 seed is the one the account derives its keys from. */
private val AccountSecret.Mnemonic.isBip39Compliant: Boolean
    get() = words.all { it == it.normalizeNFKD() } && passphrase == passphrase.normalizeNFKD()

/** The generic `xpub` for a mnemonic account, and the one of the imported key for an extended key account. */
private fun extendedPublicKeyVersion(secret: AccountSecret): HDExtendedKeyVersion = when (secret) {
    is AccountSecret.HdExtendedKey -> HDExtendedKey.version(secret.keySerialized).pubKey
    else -> HDExtendedKeyVersion.xpub
}
