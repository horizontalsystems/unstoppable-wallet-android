package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.AccountType

object TonKeyRefs {
    private const val PURPOSE = 44
    private const val COIN_TYPE = 607

    /** m/44'/607'/0', a SLIP-10 ed25519 key. */
    val key = KeyRef.derived(SigningCurve.Ed25519, listOf(PURPOSE, COIN_TYPE, 0).map { KeyRef.hardened(it) })
}

/** The key the account signs with on TON, `null` for an account that has none. */
fun AccountType.tonSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> TonKeyRefs.key
    else -> null
}
