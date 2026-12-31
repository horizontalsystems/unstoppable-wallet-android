package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.core.storage.AccountPublicKeyRecord
import io.horizontalsystems.walletkit.core.storage.AccountPublicKeysDao
import io.horizontalsystems.walletkit.core.storage.AccountRecord
import io.horizontalsystems.walletkit.core.storage.SecretList
import io.horizontalsystems.walletkit.core.storage.SecretString
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType

/** The app's own signer and stored public keys for one account, over its record in memory. */
internal class SigningEnvironment(type: AccountType) {
    val account = Account("account", "Test", type, AccountOrigin.Restored, 0, isBackedUp = true)

    private val publicKeyManager = AccountPublicKeyManager(
        InMemoryPublicKeysDao(),
        runInTransaction = { it() },
        publicKeyRequests = { emptyList() },
        log = {},
    )

    private val signingKeys = AccountSigningKeys(
        Signing({ record(type) }, publicKeyManager).signerProvider,
        publicKeyManager,
    )

    fun signingKey(key: KeyRef, blockchainUid: String): SigningKey = signingKeys.signingKey(account, key, blockchainUid)

    private fun record(type: AccountType) = AccountRecord(
        id = account.id,
        name = account.name,
        type = if (type is AccountType.Mnemonic) "mnemonic" else "secret_key",
        origin = account.origin.value,
        isBackedUp = true,
        isFileBackedUp = false,
        words = (type as? AccountType.Mnemonic)?.let { SecretList(it.words) },
        passphrase = (type as? AccountType.Mnemonic)?.let { SecretString(it.passphrase) },
        key = (type as? AccountType.StellarSecretKey)?.let { SecretString(it.key) },
        level = 0,
    )

    private class InMemoryPublicKeysDao : AccountPublicKeysDao {
        private val rows = mutableMapOf<Triple<String, String, String>, AccountPublicKeyRecord>()

        override fun value(accountId: String, keyRef: String, kind: String) = rows[Triple(accountId, keyRef, kind)]?.value
        override fun records(accountId: String) = rows.values.filter { it.accountId == accountId }
        override fun insert(records: List<AccountPublicKeyRecord>) =
            records.forEach { rows[Triple(it.accountId, it.keyRef, it.kind)] = it }
        override fun accountCount(accountId: String) = 1
        override fun delete(accountId: String) = rows.clear()
        override fun deleteOrphans() = Unit
        override fun clear() = rows.clear()
    }
}

/** Fails each signature with [failure]. */
internal class FailingAccountSigner(private val failure: Throwable) : IAccountSigner {
    override val capabilities = SignerCapabilities(requiresUserInteraction = false)

    override suspend fun publicKeys(
        requests: List<PublicKeyRequest>,
        context: SigningContext,
        initiation: SecretInitiation,
    ): List<ByteArray> = error("Not asked for in a signing")

    override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> = throw failure
}

/** Records what it is asked to sign. */
internal class RecordingAccountSigner : IAccountSigner {
    val requests = mutableListOf<SigningRequest>()
    val contexts = mutableListOf<SigningContext>()

    override val capabilities = SignerCapabilities(requiresUserInteraction = false)

    override suspend fun publicKeys(
        requests: List<PublicKeyRequest>,
        context: SigningContext,
        initiation: SecretInitiation,
    ): List<ByteArray> = error("Not asked for in a signing")

    override suspend fun sign(requests: List<SigningRequest>, context: SigningContext): List<ByteArray> {
        this.requests.addAll(requests)
        contexts.add(context)
        return requests.map { ByteArray(64) }
    }
}
