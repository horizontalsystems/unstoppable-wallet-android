package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.ethereumkit.core.signer.ISigner

/** Signs the digests of the Ethereum kit with the key of an account. One digest is one call to the account's signer. */
class EvmSignerAdapter(
    private val signingKey: SigningKey,
    private val purpose: SigningContext.Purpose,
) : ISigner {
    override val publicKey: ByteArray
        get() = signingKey.publicKey

    override suspend fun sign(digest: ByteArray): ByteArray =
        signingKey.sign(digest, SignatureScheme.EcdsaRecoverable, purpose)
}
