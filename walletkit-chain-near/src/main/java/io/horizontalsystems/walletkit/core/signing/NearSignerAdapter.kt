package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.nearkit.transaction.ISigner
import kotlinx.coroutines.CancellationException

/**
 * Signs what the NEAR kit hashes with the key of an account. One message is one call to the
 * account's signer. [purpose] is what the user is asked to approve.
 *
 * Every failure of the signer leaves as a cancellation, an [AccountSignerError] or a
 * [SigningError]: a send has to tell it from a failed broadcast, after which the transaction
 * may be on chain.
 */
class NearSignerAdapter(
    private val signingKey: SigningKey,
    private val purpose: SigningContext.Purpose,
) : ISigner {
    override val publicKey: ByteArray
        get() = signingKey.publicKey

    override suspend fun sign(message: ByteArray): ByteArray =
        runCatching { signingKey.sign(message, SignatureScheme.Ed25519, purpose) }.getOrElse { error ->
            throw when (error) {
                is CancellationException, is AccountSignerError, is Error -> error
                else -> SigningError()
            }
        }

    /** Has no cause on purpose: the text of a database error can carry the account id. */
    class SigningError : Exception("The account's signer failed")
}
