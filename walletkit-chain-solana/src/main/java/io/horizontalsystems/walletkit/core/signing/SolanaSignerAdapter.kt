package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.solanakit.ISigner

/**
 * Signs what the Solana kit serializes with the key of an account. One message is one call to
 * the account's signer. [purpose] is what the user is asked to approve.
 */
class SolanaSignerAdapter(
    private val signingKey: SigningKey,
    private val purpose: SigningContext.Purpose,
) : ISigner {
    override val publicKey: ByteArray
        get() = signingKey.publicKey

    override suspend fun sign(message: ByteArray): ByteArray =
        signingKey.sign(message, SignatureScheme.Ed25519, purpose)
}
