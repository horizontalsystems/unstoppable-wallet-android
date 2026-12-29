package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.Account

sealed class SecretExportReason {
    data object RevealToUser : SecretExportReason()
    data object Backup : SecretExportReason()

    /** A kit whose native wallet takes the seed itself. */
    data class NativeWalletBootstrap(val blockchainUid: String) : SecretExportReason()

    /** Reserved: a kit that takes the seed for one spend. */
    data class TransientSpend(val blockchainUid: String) : SecretExportReason()
}

/**
 * The raw secret of an account, for the flows that cannot do without it: showing it, backing
 * it up and the kits that sign inside a native wallet. Everything else signs through
 * [IAccountSigner].
 */
interface IAccountSecretExporter {
    fun canExport(account: Account): Boolean

    /**
     * [body] is the only place where the secret exists; what it returns must not outlive the
     * screen or the call that needs it. Returning or capturing the secret itself is not
     * prevented by the compiler: not doing so is a convention for the callers and their
     * reviewers. A parked [SecretInitiation.Background] read throws
     * [AccountSignerError.InteractionRequired], and [body] runs later, inside the next read
     * the user starts for the account.
     */
    suspend fun <T> withSecret(
        account: Account,
        reason: SecretExportReason,
        initiation: SecretInitiation = SecretInitiation.User,
        body: (AccountSecret) -> T,
    ): T
}

internal class KeystoreSecretExporter(private val secretReader: SecretReader) : IAccountSecretExporter {

    override fun canExport(account: Account) = account.hasSecret

    override suspend fun <T> withSecret(
        account: Account,
        reason: SecretExportReason,
        initiation: SecretInitiation,
        body: (AccountSecret) -> T,
    ): T {
        if (!account.hasSecret) throw AccountSignerError.SecretUnavailable()

        return secretReader.withSecret(account.id, SecretPurpose.Export(reason), initiation, body = body)
    }
}
