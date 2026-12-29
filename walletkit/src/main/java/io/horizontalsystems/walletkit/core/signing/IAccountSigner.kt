package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.Account

/** Signs with the keys of one account. No secret crosses this interface. */
interface IAccountSigner {
    val capabilities: SignerCapabilities

    /**
     * The public keys in request order. For a new or restored account and for keys
     * [AccountPublicKeyManager] does not hold yet, not for every send. A parked
     * [SecretInitiation.Background] request throws [AccountSignerError.InteractionRequired];
     * the keys are stored in [AccountPublicKeyManager] once it is served.
     */
    suspend fun publicKeys(
        requests: List<PublicKeyRequest>,
        context: SigningContext,
        initiation: SecretInitiation = SecretInitiation.User,
    ): List<ByteArray>

    /**
     * The signatures in request order. One call reads the secret once and derives the seed
     * once, so a transaction with several inputs is one call. Always part of something the
     * user started.
     */
    suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray>
}

interface ISignerProvider {
    /** `null` for a watch account and for a passkey account: neither stores a secret. */
    fun signer(account: Account): IAccountSigner?
}
