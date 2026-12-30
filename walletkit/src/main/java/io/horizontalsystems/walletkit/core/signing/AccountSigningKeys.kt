package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.Account

/**
 * Gives a kit manager the public key an account signs with on its chain, and the signer that
 * holds the key. Safe to call from any thread.
 */
class AccountSigningKeys(
    private val signerProvider: ISignerProvider,
    private val publicKeyManager: AccountPublicKeyManager,
) {
    /**
     * [key] is the one the chain declares for the stored public keys, so that the signer checks
     * each signature against the stored public key.
     *
     * A public key that is not stored yet, as in an app updated from a version without the
     * table whose backfill has not reached the account, is derived and stored first.
     *
     * Throws [KeyError.NoSigner] for an account that cannot sign, and the error of the
     * derivation when the public key can neither be read nor derived.
     */
    fun signingKey(account: Account, key: KeyRef, blockchainUid: String): SigningKey {
        val signer = signerProvider.signer(account) ?: throw KeyError.NoSigner()
        return SigningKey(signer, key, publicKey(account, key), account.id, blockchainUid)
    }

    /**
     * The stored public key. One that is missing, or stored with a value that is no key of the
     * curve, is derived from the secret of the account, as when the account was saved, and
     * stored. A stored value that is a valid key is returned as it is: it is not compared with
     * the secret, and the signer refuses to sign for it when it is not the account's.
     */
    private fun publicKey(account: Account, key: KeyRef): ByteArray {
        publicKeyManager.storedPublicKey(account.id, key)?.takeIf { key.isValid(it) }?.let { return it }

        val secret = AccountSecret.from(account.type) ?: throw AccountSignerError.SecretUnavailable()
        val request = PublicKeyRequest(key, PublicKeyRequest.Kind.PublicKey)
        val publicKey = SoftwareKeyDeriver(secret).publicKey(request)
        if (!key.isValid(publicKey)) throw KeyError.InvalidPublicKey()

        publicKeyManager.store(account.id, listOf(request), listOf(publicKey))
        return publicKey
    }

    sealed class KeyError : Exception() {
        class NoSigner : KeyError()
        class InvalidPublicKey : KeyError()
        class InvalidSignatureCount : KeyError()
    }
}

/** A key of an account and the signer that holds it: what the signer adapter of a kit is made of. */
class SigningKey(
    private val signer: IAccountSigner,
    val key: KeyRef,
    publicKey: ByteArray,
    val accountId: String,
    val blockchainUid: String,
) {
    private val storedPublicKey = publicKey.copyOf()

    /** 33 bytes compressed for secp256k1, 32 bytes for ed25519. */
    val publicKey: ByteArray
        get() = storedPublicKey.copyOf()

    /** One payload is one call to the signer, which refuses a key other than [publicKey]. */
    suspend fun sign(payload: ByteArray, scheme: SignatureScheme, purpose: SigningContext.Purpose): ByteArray {
        val request = SigningRequest(key, scheme, payload, expectedPublicKey = publicKey)
        val context = SigningContext(accountId, blockchainUid, purpose)

        return signer.sign(listOf(request), context).singleOrNull() ?: throw AccountSigningKeys.KeyError.InvalidSignatureCount()
    }
}
