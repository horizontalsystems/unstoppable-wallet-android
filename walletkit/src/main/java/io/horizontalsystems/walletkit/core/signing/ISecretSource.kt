package io.horizontalsystems.walletkit.core.signing

/** Why a secret is read. */
internal sealed class SecretPurpose {
    data class Sign(val context: SigningContext) : SecretPurpose()
    data class PublicKeys(val requests: List<PublicKeyRequest>) : SecretPurpose()
    data class Export(val reason: SecretExportReason) : SecretPurpose()
}

/**
 * Reads the secret of an account for the time of one call. Callers go through [SecretReader],
 * which applies the rule for background reads.
 */
internal interface ISecretSource {
    /** Whether a read needs an action of the user. */
    val requiresUserInteraction: Boolean

    /**
     * Throws [AccountSignerError.SecretUnavailable] when the secret cannot be read. [body] is
     * not a suspend function, so the secret cannot outlive a suspension.
     */
    suspend fun <T> withSecret(
        accountId: String,
        purpose: SecretPurpose,
        initiation: SecretInitiation,
        body: (AccountSecret) -> T,
    ): T
}
