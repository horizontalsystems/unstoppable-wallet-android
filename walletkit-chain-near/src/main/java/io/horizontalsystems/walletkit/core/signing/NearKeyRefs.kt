package io.horizontalsystems.walletkit.core.signing

import io.horizontalsystems.walletkit.entities.AccountType

object NearKeyRefs {
    private const val PURPOSE = 44
    private const val COIN_TYPE = 397

    /** m/44'/397'/0', the SLIP-10 ed25519 key MyNearWallet, Meteor and Trust Wallet use too. */
    val key = KeyRef.derived(SigningCurve.Ed25519, listOf(PURPOSE, COIN_TYPE, 0).map { KeyRef.hardened(it) })
}

/** The key the account signs with on NEAR, `null` for an account that has none. */
fun AccountType.nearSigningKey(): KeyRef? = when (this) {
    is AccountType.Mnemonic -> NearKeyRefs.key
    else -> null
}
