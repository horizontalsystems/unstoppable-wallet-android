package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.walletkit.core.storage.AccountRecord
import io.horizontalsystems.walletkit.core.storage.AccountsStorage
import io.horizontalsystems.walletkit.core.toPrivateKeyBytes

/**
 * Reads the account record at call time; the database converters decrypt its secret columns
 * with the Keystore key. It writes nothing and keeps nothing.
 *
 * The strings the record holds are released after the call but not wiped.
 *
 * @param record the stored record of an account id, `null` when there is none.
 */
internal class KeystoreSecretSource(private val record: (String) -> AccountRecord?) : ISecretSource {

    override val requiresUserInteraction = false

    override suspend fun <T> withSecret(
        accountId: String,
        purpose: SecretPurpose,
        initiation: SecretInitiation,
        body: (AccountSecret) -> T,
    ): T = body(secret(accountId))

    private fun secret(accountId: String): AccountSecret {
        val record = record(accountId) ?: throw AccountSignerError.SecretUnavailable()

        return wordsSecret(record) ?: keySecret(record) ?: throw AccountSignerError.SecretUnavailable()
    }

    // A column the Keystore key could not decrypt is null, as is one the type does not use

    private fun wordsSecret(record: AccountRecord): AccountSecret? {
        val words = record.words?.list ?: return null
        val passphrase = record.passphrase?.value ?: ""

        return when (record.type) {
            AccountsStorage.MNEMONIC -> AccountSecret.Mnemonic(words, passphrase)
            AccountsStorage.MONERO_MNEMONIC -> AccountSecret.MoneroMnemonic(words, passphrase)
            else -> null
        }
    }

    private fun keySecret(record: AccountRecord): AccountSecret? {
        val key = record.key?.value ?: return null

        return when (record.type) {
            AccountsStorage.PRIVATE_KEY -> AccountSecret.EvmPrivateKey(privateKeyBytes(key))
            AccountsStorage.TRON_PRIVATE_KEY -> AccountSecret.TronPrivateKey(privateKeyBytes(key))
            AccountsStorage.SECRET_KEY -> AccountSecret.StellarSecretKey(key)
            AccountsStorage.HD_EXTENDED_LEY -> AccountSecret.HdExtendedKey(key).takeIf { isPrivateExtendedKey(key) }
            else -> null
        }
    }

    private fun privateKeyBytes(decimal: String): ByteArray = try {
        decimal.toBigInteger().toPrivateKeyBytes()
    } catch (e: IllegalArgumentException) {
        // not a number, or one that is no 32-byte key
        throw AccountSignerError.SecretUnavailable().apply { initCause(e) }
    }

    private fun isPrivateExtendedKey(serialized: String): Boolean =
        runCatching { !HDExtendedKey.version(serialized).isPublic }.getOrDefault(false)
}
