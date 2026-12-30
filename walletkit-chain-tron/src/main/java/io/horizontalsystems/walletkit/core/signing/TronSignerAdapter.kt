package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.tronkit.transaction.ISigner

/** Signs the transaction hashes of the Tron kit with the key of an account. One hash is one call to the account's signer. */
class TronSignerAdapter(private val signingKey: SigningKey) : ISigner {
    override val publicKey: ByteArray
        get() = signingKey.publicKey

    override suspend fun sign(digest: ByteArray): ByteArray =
        signingKey.sign(digest, SignatureScheme.EcdsaRecoverable, SigningContext.Purpose.Transaction)
}
