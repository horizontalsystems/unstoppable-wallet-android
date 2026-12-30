package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.AccountType

object SolanaKeyRefs {
    private const val PURPOSE = 44
    private const val COIN_TYPE = 501

    /** m/44'/501'/0'/0', the SLIP-10 ed25519 key the Solana kit derives an address from. */
    val key = KeyRef.derived(SigningCurve.Ed25519, listOf(PURPOSE, COIN_TYPE, 0, 0).map { KeyRef.hardened(it) })
}

/** The key the account signs with on Solana, `null` for an account that has none. */
fun AccountType.solanaSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> SolanaKeyRefs.key
    else -> null
}
