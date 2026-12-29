package io.horizontalsystems.walletkit.core.storage

import io.horizontalsystems.walletkit.core.IAccountsStorage
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountOrigin
import io.horizontalsystems.walletkit.entities.AccountType
import io.horizontalsystems.walletkit.entities.ActiveAccount

class AccountsStorage(appDatabase: AppDatabase) : IAccountsStorage {

    private val dao: AccountsDao by lazy {
        appDatabase.accountsDao()
    }

    companion object {
        // account type codes stored in db
        internal const val MNEMONIC = "mnemonic"
        internal const val PRIVATE_KEY = "private_key"
        internal const val TRON_PRIVATE_KEY = "tron_private_key"
        internal const val SECRET_KEY = "secret_key"
        private const val ADDRESS = "address"
        private const val SOLANA_ADDRESS = "solana_address"
        private const val TRON_ADDRESS = "tron_address"
        private const val TON_ADDRESS = "ton_address"
        private const val STELLAR_ADDRESS = "stellar_address"
        private const val XRP_ADDRESS = "xrp_address"
        private const val NEAR_ADDRESS = "near_address"
        private const val THORCHAIN_ADDRESS = "thorchain_address"
        private const val MAYACHAIN_ADDRESS = "mayachain_address"
        private const val BITCOIN_ADDRESS = "bitcoin_address"
        internal const val HD_EXTENDED_LEY = "hd_extended_key"
        private const val MONERO_WATCH_ACCOUNT = "monero_watch_account"
        private const val ZCASH_VIEWING_KEY = "zcash_viewing_key"
        internal const val MONERO_MNEMONIC = "monero_mnemonic"
        private const val PASSKEY = "passkey"
    }

    override fun getActiveAccountId(level: Int): String? {
        return dao.getActiveAccount(level)?.accountId
    }

    override fun setActiveAccountId(level: Int, id: String?) {
        if (id == null) {
            dao.deleteActiveAccount(level)
        } else {
            dao.insertActiveAccount(ActiveAccount(level, id))
        }
    }

    override val isAccountsEmpty: Boolean
        get() = dao.getTotalCount() == 0

    override fun allAccounts(accountsMinLevel: Int): List<Account> {
        return dao.getAll(accountsMinLevel)
                .mapNotNull { record: AccountRecord ->
                    try {
                        val accountType = when (record.type) {
                            MNEMONIC -> AccountType.Mnemonic(record.words!!.list, record.passphrase?.value ?: "")
                            PRIVATE_KEY -> AccountType.EvmPrivateKey(record.key!!.value.toBigInteger())
                            TRON_PRIVATE_KEY -> AccountType.TronPrivateKey(record.key!!.value.toBigInteger())
                            SECRET_KEY -> AccountType.StellarSecretKey(record.key!!.value)
                            ADDRESS -> AccountType.EvmAddress(record.key!!.value)
                            SOLANA_ADDRESS -> AccountType.SolanaAddress(record.key!!.value)
                            TRON_ADDRESS -> AccountType.TronAddress(record.key!!.value)
                            TON_ADDRESS -> AccountType.TonAddress(record.key!!.value)
                            STELLAR_ADDRESS -> AccountType.StellarAddress(record.key!!.value)
                            XRP_ADDRESS -> AccountType.XrpAddress(record.key!!.value)
                            NEAR_ADDRESS -> AccountType.NearAddress(record.key!!.value)
                            THORCHAIN_ADDRESS -> AccountType.ThorchainAddress(record.key!!.value)
                            MAYACHAIN_ADDRESS -> AccountType.MayachainAddress(record.key!!.value)
                            BITCOIN_ADDRESS -> AccountType.BitcoinAddress.fromSerialized(record.key!!.value)
                            HD_EXTENDED_LEY -> AccountType.HdExtendedKey(record.key!!.value)
                            MONERO_WATCH_ACCOUNT -> AccountType.MoneroWatchAccount.fromSerialized(record.key!!.value)
                            ZCASH_VIEWING_KEY -> AccountType.ZcashViewingKey.fromSerialized(record.key!!.value)
                            MONERO_MNEMONIC -> AccountType.MoneroMnemonic(record.words!!.list, record.passphrase?.value ?: "")
                            PASSKEY -> AccountType.Passkey(record.key!!.value)
                            else -> null
                        }
                        Account(
                            record.id,
                            record.name,
                            accountType!!,
                            AccountOrigin.valueOf(record.origin),
                            record.level,
                            record.isBackedUp,
                            record.isFileBackedUp
                        )
                    } catch (ex: Exception) {
                        null
                    }
                }
    }

    override fun getDeletedAccountIds(): List<String> {
        return dao.getDeletedIds()
    }

    override fun clearDeleted() {
        return dao.clearDeleted()
    }

    override fun save(account: Account) {
        dao.insert(getAccountRecord(account))
    }

    override fun update(account: Account) {
        dao.update(getAccountRecord(account))
    }

    override fun updateLevels(accountIds: List<String>, level: Int) {
        dao.updateLevels(accountIds, level)
    }

    override fun updateMaxLevel(level: Int) {
        dao.updateMaxLevel(level)
    }

    override fun delete(id: String) {
        dao.delete(id)
    }

    override fun clear() {
        dao.deleteAll()
    }

    private fun getAccountRecord(account: Account): AccountRecord {
        var words: SecretList? = null
        var passphrase: SecretString? = null
        var key: SecretString? = null
        val accountType: String

        when (account.type) {
            is AccountType.Mnemonic -> {
                words = SecretList(account.type.words)
                passphrase = SecretString(account.type.passphrase)
                accountType = MNEMONIC
            }
            is AccountType.EvmPrivateKey -> {
                key = SecretString(account.type.key.toString())
                accountType = PRIVATE_KEY
            }
            is AccountType.TronPrivateKey -> {
                key = SecretString(account.type.key.toString())
                accountType = TRON_PRIVATE_KEY
            }
            is AccountType.StellarSecretKey -> {
                key = SecretString(account.type.key)
                accountType = SECRET_KEY
            }
            is AccountType.EvmAddress -> {
                key = SecretString(account.type.address)
                accountType = ADDRESS
            }
            is AccountType.SolanaAddress -> {
                key = SecretString(account.type.address)
                accountType = SOLANA_ADDRESS
            }
            is AccountType.TronAddress -> {
                key = SecretString(account.type.address)
                accountType = TRON_ADDRESS
            }
            is AccountType.TonAddress -> {
                key = SecretString(account.type.address)
                accountType = TON_ADDRESS
            }
            is AccountType.StellarAddress -> {
                key = SecretString(account.type.address)
                accountType = STELLAR_ADDRESS
            }
            is AccountType.XrpAddress -> {
                key = SecretString(account.type.address)
                accountType = XRP_ADDRESS
            }
            is AccountType.NearAddress -> {
                key = SecretString(account.type.address)
                accountType = NEAR_ADDRESS
            }
            is AccountType.ThorchainAddress -> {
                key = SecretString(account.type.address)
                accountType = THORCHAIN_ADDRESS
            }
            is AccountType.MayachainAddress -> {
                key = SecretString(account.type.address)
                accountType = MAYACHAIN_ADDRESS
            }
            is AccountType.BitcoinAddress -> {
                key = SecretString(account.type.serialized)
                accountType = BITCOIN_ADDRESS
            }
            is AccountType.HdExtendedKey -> {
                key = SecretString(account.type.keySerialized)
                accountType = HD_EXTENDED_LEY
            }
            is AccountType.MoneroWatchAccount -> {
                key = SecretString(account.type.serialized)
                accountType = MONERO_WATCH_ACCOUNT
            }
            is AccountType.ZcashViewingKey -> {
                key = SecretString(account.type.serialized)
                accountType = ZCASH_VIEWING_KEY
            }
            is AccountType.MoneroMnemonic -> {
                words = SecretList(account.type.words)
                passphrase = SecretString(account.type.passphrase)
                accountType = MONERO_MNEMONIC
            }
            is AccountType.Passkey -> {
                key = SecretString(account.type.credentialId)
                accountType = PASSKEY
            }
        }

        return AccountRecord(
            id = account.id,
            name = account.name,
            type = accountType,
            origin = account.origin.value,
            isBackedUp = account.isBackedUp,
            isFileBackedUp = account.isFileBackedUp,
            words = words,
            passphrase = passphrase,
            key = key,
            level = account.level
        )
    }

}
