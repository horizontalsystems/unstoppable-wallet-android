package io.horizontalsystems.walletkit.core.signing

enum class SigningCurve(val id: String) {
    Secp256k1("secp256k1"),
    Ed25519("ed25519"),
}

/**
 * Names a key of an account without containing it. [encoded] is the lookup key of the stored
 * public keys, so the ids of the curves, sources and seed kinds are a persisted format.
 */
data class KeyRef(val curve: SigningCurve, val source: Source) {

    sealed class Source {
        /** A path from the BIP39 seed; [HARDENED_BIT] is set in the hardened elements. */
        data class Derived(val path: List<Int>, val seed: SeedKind = SeedKind.AccountDefault) : Source()

        /** The key a private-key account stores: an EVM or Tron private key, a Stellar secret seed, an imported xprv itself. */
        data object AccountKey : Source()

        /** A child of an imported xprv, by its path from that key. */
        data class ExtendedKeyChild(val path: List<Int>) : Source()
    }

    enum class SeedKind(val id: String) {
        /**
         * The seed of the words and the passphrase as they are stored, as
         * `AccountType.Mnemonic.seed` makes it. It differs from the standard one for an
         * account whose words or passphrase are not in the NFKD form.
         */
        AccountDefault("accountDefault"),

        /** Always the standard BIP39 seed, of the NFKD form of the words and the passphrase. */
        Bip39Standard("bip39Standard"),
    }

    /** Canonical JSON with sorted keys and unsigned path elements. */
    val encoded: String
        get() {
            val source = when (source) {
                is Source.Derived -> """{"derived":{"path":${source.path.encodedPath()},"seed":"${source.seed.id}"}}"""
                Source.AccountKey -> """{"accountKey":{}}"""
                is Source.ExtendedKeyChild -> """{"extendedKeyChild":{"path":${source.path.encodedPath()}}}"""
            }
            return """{"curve":"${curve.id}","source":$source}"""
        }

    companion object {
        /** Marks a hardened element of a path. */
        const val HARDENED_BIT: Int = 0x80000000.toInt()

        /** A BIP32 (secp256k1) or SLIP-10 (ed25519) key of a mnemonic account. */
        fun derived(curve: SigningCurve, path: List<Int>, seed: SeedKind = SeedKind.AccountDefault) =
            KeyRef(curve, Source.Derived(path, seed))

        fun hardened(index: Int): Int = index or HARDENED_BIT

        private fun List<Int>.encodedPath() = joinToString(",", "[", "]") { it.toUInt().toString() }
    }
}

/**
 * Whether [publicKey] has the form the public keys of this curve are stored in. A secp256k1
 * value that is not a point of the curve has no address.
 */
fun KeyRef.isValid(publicKey: ByteArray): Boolean = when (curve) {
    SigningCurve.Secp256k1 -> Secp256k1.isValidPublicKey(publicKey)
    SigningCurve.Ed25519 -> publicKey.size == ED25519_PUBLIC_KEY_SIZE
}

private const val ED25519_PUBLIC_KEY_SIZE = 32

enum class SignatureScheme(val curve: SigningCurve) {
    /** secp256k1: a 32-byte digest in, 65 bytes `r | s | recovery id` out, with a low `s` and a recovery id of 0 or 1. */
    EcdsaRecoverable(SigningCurve.Secp256k1),

    /** secp256k1: a 32-byte digest in, 64 bytes `r | s` with a low `s` out. */
    EcdsaCompact(SigningCurve.Secp256k1),

    /** BIP340 with the BIP86 tweak: a 32-byte sighash in, 64 bytes out. */
    SchnorrTaprootKeyPath(SigningCurve.Secp256k1),

    /** Pure EdDSA: the message in, 64 bytes out. */
    Ed25519(SigningCurve.Ed25519),
}

/**
 * @param expectedPublicKey the public key the caller built the payload for (compressed
 * secp256k1 or ed25519). When set, the signer refuses to sign with a key that does not match
 * it. The signer always checks a key whose public key [AccountPublicKeyManager] stores, so
 * this is for the keys it does not, such as the Bitcoin children of a stored account key.
 */
class SigningRequest(
    val key: KeyRef,
    val scheme: SignatureScheme,
    val payload: ByteArray,
    val expectedPublicKey: ByteArray? = null,
)

data class PublicKeyRequest(val key: KeyRef, val kind: Kind) {
    enum class Kind(val id: String) {
        /** 33 bytes compressed for secp256k1, 32 bytes for ed25519. */
        PublicKey("publicKey"),

        /** secp256k1 only: the serialized extended public key (BIP32, 82 bytes with the checksum). */
        ExtendedPublicKey("extendedPublicKey"),
    }
}

/** What the user is approving. A secret source that prompts can show it; the Keystore one ignores it. */
data class SigningContext(val accountId: String, val blockchainUid: String?, val purpose: Purpose) {
    enum class Purpose { Transaction, Message, TypedData, WalletConnect }
}

/** @param requiresUserInteraction callers show progress and must expect cancellation. */
data class SignerCapabilities(val requiresUserInteraction: Boolean)

/** Who started a read of a secret. */
enum class SecretInitiation {
    /** Part of something the user started. */
    User,

    /** No user action triggered it. Parked when the secret source needs the user ([PendingSecretRequestStore]). */
    Background,
}

sealed class AccountSignerError : Exception() {
    /** The account has no such key. */
    data class UnsupportedKey(val key: KeyRef) : AccountSignerError()

    /** The scheme does not fit the curve of the key. */
    data class UnsupportedScheme(val scheme: SignatureScheme) : AccountSignerError()

    /** The scheme signs a 32-byte digest and the payload is not one. */
    data class InvalidPayload(val scheme: SignatureScheme) : AccountSignerError()

    /** The key differs from the stored public key or from [SigningRequest.expectedPublicKey]. */
    class PublicKeyMismatch : AccountSignerError()

    /** The context names an account other than the signer's. */
    class AccountMismatch : AccountSignerError()

    /** The account's record is missing, or the Keystore key cannot decrypt it now. */
    class SecretUnavailable : AccountSignerError()

    /** The stored secret is not a valid private key. */
    class InvalidSecret : AccountSignerError()

    /** Reserved: the secret source is not reachable. */
    class SourceUnavailable : AccountSignerError()

    /** Reserved: the user dismissed the prompt of the secret source. A cancelled coroutine is honoured too. */
    class UserCancelled : AccountSignerError()

    /** A background read was parked, because the secret source needs the user. */
    class InteractionRequired : AccountSignerError()
}
