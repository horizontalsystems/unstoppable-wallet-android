package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.marketkit.models.BlockchainType
import io.horizontalsystems.walletkit.core.storage.AccountPublicKeyRecord
import io.horizontalsystems.walletkit.core.storage.AccountPublicKeysDao
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType

/** Hands out a fixed secret and counts the reads. */
internal class InMemorySecretSource(
    private val secret: AccountSecret,
    override val requiresUserInteraction: Boolean = false,
) : ISecretSource {
    var readCount = 0
        private set

    override suspend fun <T> withSecret(
        accountId: String,
        purpose: SecretPurpose,
        initiation: SecretInitiation,
        body: (AccountSecret) -> T,
    ): T {
        readCount += 1
        return body(secret)
    }
}

/** The table in memory. [existingAccounts] stands for the account records. */
internal class FakeAccountPublicKeysDao(val existingAccounts: MutableSet<String> = mutableSetOf()) : AccountPublicKeysDao {
    val rows = mutableListOf<AccountPublicKeyRecord>()
    var insertCount = 0

    override fun value(accountId: String, keyRef: String, kind: String) =
        rows.firstOrNull { it.accountId == accountId && it.keyRef == keyRef && it.kind == kind }?.value

    override fun records(accountId: String) = rows.filter { it.accountId == accountId }

    override fun insert(records: List<AccountPublicKeyRecord>) {
        insertCount += 1
        records.forEach { record ->
            rows.removeAll { it.accountId == record.accountId && it.keyRef == record.keyRef && it.kind == record.kind }
            rows.add(record)
        }
    }

    override fun accountCount(accountId: String) = if (accountId in existingAccounts) 1 else 0

    override fun delete(accountId: String) {
        rows.removeAll { it.accountId == accountId }
    }

    override fun deleteOrphans() {
        rows.removeAll { it.accountId !in existingAccounts }
    }

    override fun clear() = rows.clear()
}

internal object SigningFixture {
    val words = List(11) { "abandon" } + "about"
    val mnemonic = AccountType.Mnemonic(words, "")

    val blockchainTypes = listOf(
        BlockchainType.Ethereum,
        BlockchainType.Tron,
        BlockchainType.Bitcoin,
        BlockchainType.BitcoinCash,
        BlockchainType.ECash,
        BlockchainType.Litecoin,
        BlockchainType.Dash,
    )

    fun account(type: AccountType, id: String = "account") =
        Account(id, "Test", type, AccountOrigin.Restored, 0, isBackedUp = true)

    fun publicKeyManager(
        dao: FakeAccountPublicKeysDao,
        log: (String) -> Unit = {},
        requests: (Account) -> List<PublicKeyRequest> = { CoreKeyRefs.publicKeyRequests(it.type, blockchainTypes) },
    ) = AccountPublicKeyManager(dao, runInTransaction = { it() }, publicKeyRequests = requests, log = log)

    fun String.hex(): ByteArray = chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    fun ByteArray.hex(): String = joinToString("") { "%02x".format(it) }
}
