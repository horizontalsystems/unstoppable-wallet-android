package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.stellarkit.ISigner
import kotlinx.coroutines.CancellationException

/**
 * Signs what the Stellar kit hashes with the key of an account. One transaction is one call to
 * the account's signer. [purpose] is what the user is asked to approve.
 */
class StellarSignerAdapter(
    private val signingKey: SigningKey,
    private val purpose: SigningContext.Purpose,
) : ISigner {
    override val publicKey: ByteArray
        get() = signingKey.publicKey

    override suspend fun sign(hash: ByteArray): ByteArray =
        runCatching { signingKey.sign(hash, SignatureScheme.Ed25519, purpose) }.getOrElse { error ->
            throw when (error) {
                is CancellationException, is AccountSignerError, is Error -> error
                else -> SigningError()
            }
        }

    /** Has no cause on purpose: the text of a database error can carry the account id. */
    class SigningError : Exception("The account's signer failed")
}
