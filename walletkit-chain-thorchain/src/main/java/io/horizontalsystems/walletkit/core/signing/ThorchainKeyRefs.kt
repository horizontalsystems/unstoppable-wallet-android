package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.AccountType

object ThorchainKeyRefs {
    private const val PURPOSE = 44
    private const val COIN_TYPE = 931

    /** m/44'/931'/0'/0/0, one key for THORChain and Maya: their addresses differ only by the prefix. */
    val key = KeyRef.derived(
        SigningCurve.Secp256k1,
        listOf(KeyRef.hardened(PURPOSE), KeyRef.hardened(COIN_TYPE), KeyRef.hardened(0), 0, 0),
    )
}

/**
 * The key the account signs with on THORChain and Maya, `null` for an account that has none. A
 * phrase with no words is one: its seed, and so its key, is known to everyone.
 */
fun AccountType.thorchainSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> ThorchainKeyRefs.key.takeIf { words.isNotEmpty() }
    else -> null
}
