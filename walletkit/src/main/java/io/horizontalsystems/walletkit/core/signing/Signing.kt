package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.core.storage.AccountRecord

/**
 * Builds the signer provider and the secret exporter over one secret reader, so that a read
 * either of them starts serves the requests parked by the other.
 *
 * @param record the stored record of an account id, `null` when there is none.
 */
class Signing(record: (String) -> AccountRecord?, publicKeyManager: AccountPublicKeyManager) {
    private val pendingRequestStore = PendingSecretRequestStore()
    private val secretReader = SecretReader(KeystoreSecretSource(record), pendingRequestStore)

    val signerProvider: ISignerProvider = SignerProvider(secretReader, publicKeyManager)
    val secretExporter: IAccountSecretExporter = KeystoreSecretExporter(secretReader)

    /** Drops the parked requests of the account, or of all accounts when [accountId] is `null`. */
    fun removePendingRequests(accountId: String?) {
        if (accountId == null) pendingRequestStore.clear() else pendingRequestStore.remove(accountId)
    }
}
