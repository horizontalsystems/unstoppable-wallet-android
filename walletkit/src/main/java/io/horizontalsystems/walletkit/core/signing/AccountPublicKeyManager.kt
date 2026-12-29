package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.Base58
import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.walletkit.core.storage.AccountPublicKeyRecord
import io.horizontalsystems.walletkit.core.storage.AccountPublicKeysDao
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.modules.backuplocal.BackupLocalModule
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.security.MessageDigest

/**
 * The public keys and the fingerprint of the accounts that store a secret, so that addresses
 * need no secret read. It holds nothing for watch and passkey accounts. Safe to call from any
 * thread.
 *
 * @param runInTransaction runs its block in one database transaction.
 * @param publicKeyRequests the keys to hold for an account.
 * @param log takes a line for the app log; it never carries a key or an account id.
 */
class AccountPublicKeyManager(
    private val dao: AccountPublicKeysDao,
    private val runInTransaction: (() -> Unit) -> Unit,
    private val publicKeyRequests: (Account) -> List<PublicKeyRequest>,
    private val log: (String) -> Unit,
    private val scope: CoroutineScope = CoroutineScope(Dispatchers.IO),
) {
    private val backfillMutex = Mutex()

    /** 33 bytes compressed for secp256k1, 32 bytes for ed25519; `null` when it is not stored. */
    fun publicKey(account: Account, key: KeyRef): ByteArray? =
        runCatching { storedPublicKey(account.id, key) }.getOrNull()

    /**
     * `null` when it is not stored. Its version is the generic `xpub` for a mnemonic account,
     * and the one of the imported key for an extended key account.
     */
    fun extendedPublicKey(account: Account, key: KeyRef): HDExtendedKey? =
        runCatching {
            dao.value(account.id, key.encoded, PublicKeyRequest.Kind.ExtendedPublicKey.id)?.let { HDExtendedKey(Base58.encode(it)) }
        }.getOrNull()

    /** The SHA-512 of the account's secret, as bytes: the id of its backup is the hex of it. */
    fun fingerprint(account: Account): ByteArray? =
        runCatching { dao.value(account.id, FINGERPRINT, FINGERPRINT) }.getOrNull()

    /**
     * [backfillIfNeeded] in the background, one call after another, after deleting what a
     * failed removal left behind.
     */
    fun startBackfill(accounts: List<Account>): Job = scope.launch {
        backfillMutex.withLock {
            runCatching { dao.deleteOrphans() }.onFailure { log(logLine(null, it)) }
            backfillIfNeeded(accounts)
        }
    }

    /**
     * Derives what is not stored yet; an account that has everything costs one database read.
     * It never throws: a failure is logged, the other accounts go on, and the next call tries
     * again.
     */
    internal fun backfillIfNeeded(accounts: List<Account>) {
        for (account in accounts) {
            runCatching {
                AccountSecret.from(account.type)?.let { populate(account, it) }
            }.onFailure { log(logLine(account.id, it)) }
        }
    }

    /**
     * Stores the keys and the fingerprint that are missing. A key that cannot be derived does
     * not keep the others out; when the secret itself is not usable, only the fingerprint is
     * stored. Logs once, however many keys failed.
     */
    internal fun populate(account: Account, secret: AccountSecret) {
        if (!account.hasSecret) return

        val stored = dao.records(account.id).map { it.keyRef to it.kind }.toSet()
        val records = mutableListOf<AccountPublicKeyRecord>()

        if (FINGERPRINT to FINGERPRINT !in stored) {
            val fingerprint = MessageDigest.getInstance("SHA-512").digest(BackupLocalModule.getDataForEncryption(account.type))
            records.add(AccountPublicKeyRecord(account.id, FINGERPRINT, FINGERPRINT, fingerprint))
        }

        val deriver = SoftwareKeyDeriver(secret)
        // an account whose key does not parse has no requests, and still gets its fingerprint
        val requests = runCatching { publicKeyRequests(account) }
        var failure: Throwable? = requests.exceptionOrNull()

        for (request in requests.getOrDefault(emptyList()).filter { it.key.encoded to it.kind.id !in stored }) {
            val error = runCatching {
                records.add(AccountPublicKeyRecord(account.id, request.key.encoded, request.kind.id, deriver.publicKey(request)))
            }.exceptionOrNull()

            failure = failure ?: error
            if (error is AccountSignerError.InvalidSecret || error is AccountSignerError.SecretUnavailable) break
        }

        failure?.let { log(logLine(account.id, it)) }

        save(records, account.id)
    }

    /** `null` only when it is not stored: a failed read throws, so that a check against it cannot be skipped by one. */
    internal fun storedPublicKey(accountId: String, key: KeyRef): ByteArray? =
        dao.value(accountId, key.encoded, PublicKeyRequest.Kind.PublicKey.id)

    /** [values] in the order of [requests]. */
    internal fun store(accountId: String, requests: List<PublicKeyRequest>, values: List<ByteArray>) {
        val records = requests.zip(values) { request, value ->
            AccountPublicKeyRecord(accountId, request.key.encoded, request.kind.id, value)
        }

        save(records, accountId)
    }

    internal fun remove(accountId: String) {
        runCatching { dao.delete(accountId) }.onFailure { log(logLine(accountId, it)) }
    }

    /** A failure is logged and does not fail the wipe of the accounts: the next backfill deletes what is left. */
    internal fun clear() {
        runCatching { dao.clear() }.onFailure { log(logLine(null, it)) }
    }

    /** For an account that is no longer stored it does nothing: there is nothing to try again. */
    private fun save(records: List<AccountPublicKeyRecord>, accountId: String) {
        if (records.isEmpty()) return

        // one transaction, so that keys are never saved for an account that was just deleted
        runInTransaction {
            if (dao.accountCount(accountId) > 0) {
                dao.insert(records)
            }
        }
    }

    private companion object {
        const val FINGERPRINT = "fingerprint"
    }
}

private const val TAG_SIZE = 4

/**
 * The log is persistent and the account id names the account's wallet files, so only a one-way
 * tag of it is logged, and of an error only its type: a database error carries the arguments
 * of its statement.
 */
private fun logLine(accountId: String?, error: Throwable): String {
    val tag = accountId?.let { id ->
        MessageDigest.getInstance("SHA-256").digest(id.toByteArray()).take(TAG_SIZE).joinToString("") { "%02x".format(it) }
    } ?: "-"

    return "Public keys failed for account tag $tag: ${error::class.simpleName}"
}
