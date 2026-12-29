package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.hdwalletkit.HDExtendedKey
import io.horizontalsystems.walletkit.core.toPrivateKeyBytes
import io.horizontalsystems.walletkit.entities.Account
import io.horizontalsystems.walletkit.entities.AccountType

/**
 * The secret of an account. It exists inside a `withSecret` call or while an account is
 * created or restored: it must not be kept in a property beyond that, logged or persisted.
 */
sealed class AccountSecret {
    class Mnemonic(val words: List<String>, val passphrase: String) : AccountSecret()
    class EvmPrivateKey(val data: ByteArray) : AccountSecret()
    class TronPrivateKey(val data: ByteArray) : AccountSecret()
    class StellarSecretKey(val secretSeed: String) : AccountSecret()

    /** [keySerialized] is a private extended key (`xprv…`). */
    class HdExtendedKey(val keySerialized: String) : AccountSecret()
    class MoneroMnemonic(val words: List<String>, val passphrase: String) : AccountSecret()

    /** Printing or interpolating a secret shows nothing of it. */
    final override fun toString() = "AccountSecret(redacted)"

    companion object {
        /** `null` for the account types without a secret: watch accounts, a public extended key and a passkey account. */
        fun from(accountType: AccountType): AccountSecret? = when (accountType) {
            is AccountType.Mnemonic -> Mnemonic(accountType.words, accountType.passphrase)
            is AccountType.EvmPrivateKey -> EvmPrivateKey(accountType.key.toPrivateKeyBytes())
            is AccountType.TronPrivateKey -> TronPrivateKey(accountType.key.toPrivateKeyBytes())
            is AccountType.StellarSecretKey -> StellarSecretKey(accountType.key)
            is AccountType.HdExtendedKey ->
                HdExtendedKey(accountType.keySerialized).takeIf { isPrivateExtendedKey(accountType.keySerialized) }
            is AccountType.MoneroMnemonic -> MoneroMnemonic(accountType.words, accountType.passphrase)
            else -> null
        }
    }
}

/**
 * By the version bytes alone: the key itself is not parsed, since the checksum of an `xprv`
 * does not cover the validity of its key and parsing an invalid one throws.
 */
internal fun isPrivateExtendedKey(serialized: String): Boolean =
    runCatching { !HDExtendedKey.version(serialized).isPublic }.getOrDefault(false)

/** Whether the account stores a secret that can sign. */
val Account.hasSecret: Boolean
    get() = when (val type = type) {
        is AccountType.Passkey -> false
        // not through isWatchAccount, which parses the key
        is AccountType.HdExtendedKey -> isPrivateExtendedKey(type.keySerialized)
        else -> !isWatchAccount
    }
