package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.xrpkit.transaction.ISigner
import kotlinx.coroutines.CancellationException

/**
 * Signs the transaction digests of the XRP kit with the key of an account. One transaction is
 * one call to the account's signer.
 *
 * Every failure of the signer leaves as a cancellation, an [AccountSignerError] or a
 * [SigningError].
 */
class XrpSignerAdapter(private val signingKey: SigningKey) : ISigner {
    override val publicKey: ByteArray
        get() = signingKey.publicKey

    override suspend fun sign(digest: ByteArray): ByteArray =
        runCatching {
            signingKey.sign(digest, SignatureScheme.EcdsaCompact, SigningContext.Purpose.Transaction)
        }.getOrElse { error ->
            throw when (error) {
                is CancellationException, is AccountSignerError, is Error -> error
                else -> SigningError()
            }
        }

    /** Has no cause on purpose: the text of a database error can carry the account id. */
    class SigningError : Exception("The account's signer failed")
}
